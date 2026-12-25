package im.majo.mikufans.feats.export.ui

import android.app.Activity
import android.app.AlertDialog
import android.os.Handler
import android.widget.Toast
import im.majo.mikufans.ModuleSettings
import im.majo.mikufans.feats.RoamingEnv
import im.majo.mikufans.feats.export.AndroidCacheEntrySource
import im.majo.mikufans.feats.export.AndroidHostSessionTransport
import im.majo.mikufans.feats.export.CachedPart
import im.majo.mikufans.feats.export.DirectMediaResolver
import im.majo.mikufans.feats.export.DirectMediaSource
import im.majo.mikufans.feats.export.ExportEngine
import im.majo.mikufans.feats.export.HostSessionPlayurlSource
import im.majo.mikufans.feats.export.ExportErrorCode
import im.majo.mikufans.feats.export.ExportInterruptResult
import im.majo.mikufans.feats.export.ExportSource
import im.majo.mikufans.feats.export.ExportTask
import im.majo.mikufans.feats.export.parseCachedParts
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

/**
 * User-facing flow for both export sources.
 *
 * Every step re-reads the immutable [ExportIdentity] captured by the caller; a part
 * switch or another video in the host cannot replace the task's target. The direct
 * download validates the captured player reply before asking for a destination, so an
 * unsupported or restricted part is explained without creating a file.
 */
internal class ExportFlow(
    private val env: RoamingEnv,
    private val mainHandler: Handler,
) {
    private val saf = ExportSaf(env, mainHandler) { message, error -> env.log(message, error) }
    // Evaluated only when a direct job builds its resolver after the save is confirmed,
    // so turning the switch off after hook install never creates a session request and
    // a cache export never assembles an authorized source. The WebView itself is created
    // per task when the source obtains media, never during pre-flight.
    private val sessionSource: () -> DirectMediaSource? = {
        if (ModuleSettings.isVideoExportEnabled(env.prefs)) {
            HostSessionPlayurlSource {
                AndroidHostSessionTransport(env.hostContext, mainHandler)
            }
        } else {
            null
        }
    }
    private val runner = ExportJobRunner(
        env.hostContext,
        mainHandler,
        { message, error -> env.log(message, error) },
        moduleResources(env),
        sessionSource,
    )
    private val listingRequested = AtomicBoolean(false)

    // Main-thread state covering preparation before ExportJobs owns the slot.
    private var preparing = 0
    private var pickerOwner: WeakReference<Activity>? = null
    private var activeDialog: WeakReference<AlertDialog>? = null

    fun isBusy(): Boolean = ExportJobs.isRunning() || preparing > 0 ||
        pickerOwner?.get()?.let(::isActivityAlive) == true || activeDialog?.get()?.isShowing == true

    /** Installs the result hook used by the fallback document-picker route. */
    fun prepare(activity: Activity) {
        saf.prepare(activity)
    }

    /**
     * Shows the running job's dialog on a page that was resumed or rebuilt.
     *
     * @return false when no job is running in this process or the page cannot host it.
     */
    fun attachProgress(activity: Activity): Boolean = runner.attach(activity)

    /** Releases the page's dialog; the job keeps running and a later page can attach. */
    fun detachProgress(activity: Activity) {
        runner.detach(activity)
    }

    fun showExportMenu(activity: Activity, identity: ExportIdentity): AlertDialog? {
        if (ExportJobs.isRunning()) {
            // The original dialog may belong to a page that was rebuilt. Rebind it here
            // instead of only refusing the new trigger.
            if (runner.attach(activity)) return null
            toast(ExportMessages.BUSY)
            return null
        }
        return runCatching {
            val consumed = AtomicBoolean(false)
            var dialog: AlertDialog? = null
            val select: (() -> Unit) -> Unit = { action ->
                if (consumed.compareAndSet(false, true)) {
                    dialog?.dismiss()
                    action()
                }
            }
            val resources = moduleResources(env)
            val palette = ExportMenuPalette.resolve(activity)
            val menuView = buildExportMenuView(
                activity = activity,
                resources = resources,
                palette = palette,
                onDownload = { select { beginDirectDownload(activity, identity) } },
                onExport = { select { beginCacheExport(activity, identity) } },
                onCancel = { select {} },
            )
            hostDialog(activity)
                .setTitle(null as CharSequence?)
                .setView(menuView)
                .setCancelable(true)
                .create()
                .also { created ->
                    dialog = created
                    created.window?.setBackgroundDrawable(exportMenuBackground(activity, palette))
                    created.show()
                    activeDialog = WeakReference(created)
                }
        }.onFailure { error ->
            env.log("video export menu failed: ${error.javaClass.simpleName}", null)
        }.getOrNull()
    }

    private fun beginDirectDownload(activity: Activity, identity: ExportIdentity) {
        if (ExportJobs.isRunning()) {
            toast(ExportMessages.BUSY)
            return
        }
        val task = ExportTask(
            source = ExportSource.DIRECT,
            bvid = identity.bvid,
            aid = identity.aid,
            cid = identity.cid,
            // The observed repository exposes no part index, so the task keeps the part
            // unknown instead of claiming to be P1. The reply must still match this cid.
            page = DIRECT_PAGE_UNKNOWN,
            partTitle = identity.title,
            createdAt = System.currentTimeMillis(),
        )
        if (!task.isValid()) {
            toast(ExportMessages.TASK_INVALID)
            return
        }
        val activityRef = WeakReference(activity)
        preparing++
        Thread({
            val preparation = try {
                ExportEngine.directResolver(
                    context = env.hostContext,
                    logger = { message, error -> env.log(message, error) },
                )
                    .prepare(task)
            } catch (error: Exception) {
                env.log("video export direct check failed: ${error.javaClass.simpleName}", null)
                null
            }
            mainHandler.post {
                preparing--
                showDirectPreparation(activityRef.get(), task, identity.ownerName, preparation)
            }
        }, "mikufans-export-direct").start()
    }

    private fun showDirectPreparation(
        activity: Activity?,
        task: ExportTask,
        ownerName: String,
        preparation: DirectMediaResolver.Preparation?,
    ) {
        if (activity == null || !isActivityAlive(activity)) return
        when {
            preparation is DirectMediaResolver.Preparation.Rejected -> {
                showMessageDialog(activity, ExportMessages.errorMessage(preparation.code))
            }

            preparation is DirectMediaResolver.Preparation.Ready -> {
                confirmDirectDownload(activity, task, ownerName)
            }

            else -> showMessageDialog(activity, ExportMessages.errorMessage(ExportErrorCode.DOWNLOAD_FAILED))
        }
    }

    private fun confirmDirectDownload(activity: Activity, task: ExportTask, ownerName: String) {
        runCatching {
            hostDialog(activity)
                .setTitle(ExportMessages.DIALOG_TITLE)
                .setMessage(ExportMessages.directConfirmMessage())
                .setPositiveButton(ExportMessages.CONFIRM) { _, _ ->
                    beginTask(
                        activity,
                        task,
                        ExportMessages.suggestedFileName(task.partTitle, null, task.page, ownerName),
                    )
                }
                .setNegativeButton(ExportMessages.CANCEL, null)
                .show().also { activeDialog = WeakReference(it) }
        }.onFailure { error ->
            env.log("video export direct confirm failed: ${error.javaClass.simpleName}", null)
        }
    }

    /**
     * Closes a record left by a killed host, then asks for the output document.
     * Both sources share this so the recovery notice and the order of steps cannot
     * drift apart.
     */
    private fun beginTask(activity: Activity, task: ExportTask, suggestedName: String) {
        if (ExportJobs.isRunning()) {
            toast(ExportMessages.BUSY)
            return
        }
        val activityRef = WeakReference(activity)
        preparing++
        Thread({
            val interrupted = runCatching {
                ExportEngine.stateStore(env.hostContext).markInterrupted(System.currentTimeMillis())
            }.getOrDefault(ExportInterruptResult.FAILED)
            mainHandler.post {
                preparing--
                if (interrupted == ExportInterruptResult.MARKED || interrupted == ExportInterruptResult.CLEARED) {
                    toast(ExportMessages.LAST_UNFINISHED)
                }
                val current = activityRef.get()
                if (current == null || !isActivityAlive(current)) return@post
                requestTarget(current, task, suggestedName)
            }
        }, "mikufans-export-state").start()
    }

    private fun beginCacheExport(activity: Activity, identity: ExportIdentity) {
        if (ExportJobs.isRunning()) {
            toast(ExportMessages.BUSY)
            return
        }
        if (!listingRequested.compareAndSet(false, true)) return
        val activityRef = WeakReference(activity)
        preparing++
        Thread({
            val parts = try {
                AndroidCacheEntrySource(env.hostContext).list(identity.bvid)
                    ?.let { rows -> parseCachedParts(rows, identity.bvid) }
            } catch (error: Exception) {
                env.log("video export cache listing failed: ${error.javaClass.simpleName}", null)
                null
            } finally {
                listingRequested.set(false)
            }
            mainHandler.post {
                preparing--
                showPartPicker(activityRef.get(), identity, parts)
            }
        }, "mikufans-export-list").start()
    }

    private fun showPartPicker(activity: Activity?, identity: ExportIdentity, parts: List<CachedPart>?) {
        if (activity == null || !isActivityAlive(activity)) return
        if (parts == null) {
            showMessageDialog(activity, ExportMessages.CACHE_UNREADABLE)
            return
        }
        if (parts.isEmpty()) {
            showMessageDialog(activity, ExportMessages.CACHE_EMPTY)
            return
        }
        val labels = parts.map { ExportMessages.partLabel(it.page, it.partTitle) }.toTypedArray()
        runCatching {
            hostDialog(activity)
                .setTitle(ExportMessages.PART_PICKER_TITLE)
                .setItems(labels) { dialog, which ->
                    dialog.dismiss()
                    onPartSelected(activity, identity, parts[which])
                }
                .setNegativeButton(ExportMessages.CANCEL, null)
                .show().also { activeDialog = WeakReference(it) }
        }.onFailure { error ->
            env.log("video export part picker failed: ${error.javaClass.simpleName}", null)
        }
    }

    private fun showMessageDialog(activity: Activity, message: String) {
        runCatching {
            hostDialog(activity)
                .setTitle(ExportMessages.DIALOG_TITLE)
                .setMessage(message)
                .setPositiveButton(ExportMessages.CONFIRM, null)
                .show().also { activeDialog = WeakReference(it) }
        }.onFailure { error ->
            env.log("video export message dialog failed: ${error.javaClass.simpleName}", null)
        }
    }

    private fun onPartSelected(activity: Activity, identity: ExportIdentity, part: CachedPart) {
        if (ExportJobs.isRunning()) {
            toast(ExportMessages.BUSY)
            return
        }
        val task = ExportTask(
            source = ExportSource.CACHE,
            bvid = identity.bvid,
            aid = part.aid,
            cid = part.cid,
            page = part.page,
            partTitle = part.partTitle,
            createdAt = System.currentTimeMillis(),
        )
        if (!task.isValid()) {
            toast(ExportMessages.TASK_INVALID)
            return
        }
        beginTask(
            activity,
            task,
            ExportMessages.suggestedFileName(identity.title, part.partTitle, part.page, identity.ownerName),
        )
    }

    private fun requestTarget(activity: Activity, task: ExportTask, suggestedName: String) {
        val activityRef = WeakReference(activity)
        val requested = saf.request(activity, suggestedName) { uri, outcome ->
            if (pickerOwner === activityRef) pickerOwner = null
            when (outcome) {
                SafOutcome.ACCEPTED -> {
                    if (uri != null) {
                        runner.start(activityRef.get()?.takeIf(::isActivityAlive), task, uri)
                    }
                }

                SafOutcome.CANCELLED -> toast(ExportMessages.CANCELLED)
                SafOutcome.INVALID -> toast(ExportMessages.PICKER_INVALID)
            }
        }
        if (requested) pickerOwner = activityRef else toast(ExportMessages.PICKER_FAILED)
    }

    private fun toast(message: String) {
        mainHandler.post {
            runCatching { Toast.makeText(env.hostContext, message, Toast.LENGTH_LONG).show() }
        }
    }

    private companion object {
        /** No part index is observable for a direct download; see [ExportTask.isValid]. */
        const val DIRECT_PAGE_UNKNOWN = 0
    }
}
