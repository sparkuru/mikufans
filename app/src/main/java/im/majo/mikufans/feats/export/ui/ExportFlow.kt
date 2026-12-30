package im.majo.mikufans.feats.export.ui

import android.app.Activity
import android.app.AlertDialog
import android.os.Handler
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import im.majo.mikufans.ModuleSettings
import im.majo.mikufans.feats.RoamingEnv
import im.majo.mikufans.feats.export.AndroidCacheEntrySource
import im.majo.mikufans.feats.export.AndroidHostSessionTransport
import im.majo.mikufans.feats.export.CachedPart
import im.majo.mikufans.feats.export.DirectMediaSource
import im.majo.mikufans.feats.export.DashSelection
import im.majo.mikufans.feats.export.ExportEngine
import im.majo.mikufans.feats.export.HostSessionPlayurlSource
import im.majo.mikufans.feats.export.MediaCancelledException
import im.majo.mikufans.feats.export.QualityOptions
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
    // Only a user-initiated direct query or job can create a host-session source.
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
    private var qualityOwner: WeakReference<Activity>? = null
    private var qualityDialog: WeakReference<AlertDialog>? = null
    private var pendingQualityRetry: Pair<ExportTask, String>? = null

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
    fun attachProgress(activity: Activity): Boolean {
        if (runner.attach(activity)) return true
        val pending = pendingQualityRetry ?: return false
        pendingQualityRetry = null
        showQualityUnavailable(activity, pending.first, pending.second)
        return true
    }

    /** Releases the page's dialog; the job keeps running and a later page can attach. */
    fun detachProgress(activity: Activity) {
        runner.detach(activity)
        if (qualityOwner?.get() === activity) qualityDialog?.get()?.dismiss()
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
        if (!identity.currentPartVerified) {
            toast(ExportMessages.PART_IDENTITY_UNAVAILABLE)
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
        pendingQualityRetry = null
        val suggestedName = ExportMessages.suggestedFileName(task.partTitle, null, task.page, identity.ownerName)
        showQualityPicker(activity, task, suggestedName)
    }

    private fun showQualityPicker(activity: Activity, task: ExportTask, suggestedName: String) {
        runCatching {
            val padding = dp(activity, 20)
            val layout = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(padding, padding, padding, 0)
            }
            layout.addView(TextView(activity).apply {
                text = "当前分 P · ${task.partTitle}\nCID ${task.cid}"
                textSize = 16f
            })
            val status = TextView(activity).apply { text = ExportMessages.QUALITY_LOADING }
            layout.addView(status)
            val group = RadioGroup(activity).apply { orientation = RadioGroup.VERTICAL }
            val scroll = ScrollView(activity).apply {
                isFillViewport = false
                addView(group)
            }
            layout.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 240)))
            val retry = Button(activity).apply {
                text = ExportMessages.QUALITY_RETRY
                minHeight = dp(activity, 48)
                visibility = View.GONE
            }
            layout.addView(retry)
            val query = QualityQuery()
            var selectedQuality: Int? = null
            fun renderOptions(ids: List<Int>) {
                group.removeAllViews()
                selectedQuality = null
                fun addOption(label: String, quality: Int?) {
                    val button = RadioButton(activity).apply {
                        id = View.generateViewId()
                        text = label
                        minHeight = dp(activity, 48)
                        setOnClickListener { selectedQuality = quality }
                    }
                    group.addView(button, RadioGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                    if (quality == null) button.isChecked = true
                }
                addOption(ExportMessages.QUALITY_AUTO, null)
                ids.forEach { id -> addOption(DashSelection.qualityLabel(id), id) }
            }
            renderOptions(emptyList())
            val dialog = hostDialog(activity)
                .setTitle(ExportMessages.DIALOG_TITLE)
                .setView(layout)
                .setPositiveButton(ExportMessages.CONFIRM, null)
                .setNegativeButton(ExportMessages.CANCEL, null)
                .create()
            dialog.setOnDismissListener {
                query.cancel()
                if (qualityDialog?.get() === dialog) {
                    qualityDialog = null
                    qualityOwner = null
                }
            }
            dialog.show()
            activeDialog = WeakReference(dialog)
            qualityDialog = WeakReference(dialog)
            qualityOwner = WeakReference(activity)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val choice = selectedQuality
                dialog.dismiss()
                beginTask(activity, task, suggestedName, choice)
            }
            fun startQuery() {
                val token = query.begin()
                status.text = ExportMessages.QUALITY_LOADING
                retry.visibility = View.GONE
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
                Thread({
                    val result = try {
                        ExportEngine.queryQualities(
                            env.hostContext, task, sessionSource,
                            { token.get() || Thread.currentThread().isInterrupted },
                            { message, error -> env.log(message, error) },
                        )
                    } catch (cancelled: MediaCancelledException) {
                        QualityOptions.Available(emptyList(), queryFailed = true)
                    } catch (error: Exception) {
                        env.log("video export quality query failed: ${error.javaClass.simpleName}", null)
                        QualityOptions.Available(emptyList(), queryFailed = true)
                    }
                    mainHandler.post {
                        if (!query.accepts(token) || !dialog.isShowing || !isActivityAlive(activity)) return@post
                        when (result) {
                            is QualityOptions.Rejected -> {
                                dialog.dismiss()
                                showMessageDialog(activity, ExportMessages.errorMessage(result.code))
                            }
                            is QualityOptions.Available -> {
                                renderOptions(result.ids)
                                status.text = when {
                                    result.queryFailed -> ExportMessages.QUALITY_QUERY_FAILED
                                    result.ids.isEmpty() -> ExportMessages.QUALITY_EMPTY
                                    else -> ExportMessages.directConfirmMessage()
                                }
                                retry.visibility = if (result.queryFailed) View.VISIBLE else View.GONE
                                dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
                            }
                        }
                    }
                }, "mikufans-export-quality").start()
            }
            retry.setOnClickListener { startQuery() }
            startQuery()
        }.onFailure { error ->
            env.log("video export quality picker failed: ${error.javaClass.simpleName}", null)
        }
    }

    private fun showQualityUnavailable(activity: Activity, task: ExportTask, suggestedName: String) {
        if (!isActivityAlive(activity)) {
            pendingQualityRetry = task to suggestedName
            return
        }
        runCatching {
            hostDialog(activity)
                .setTitle(ExportMessages.DIALOG_TITLE)
                .setMessage(ExportMessages.errorMessage(ExportErrorCode.QUALITY_UNAVAILABLE))
                .setPositiveButton(ExportMessages.QUALITY_RESELECT) { _, _ ->
                    showQualityPicker(activity, task, suggestedName)
                }
                .setNegativeButton(ExportMessages.CANCEL, null)
                .show().also { activeDialog = WeakReference(it) }
        }.onFailure { pendingQualityRetry = task to suggestedName }
    }

    /**
     * Closes a record left by a killed host, then asks for the output document.
     * Both sources share this so the recovery notice and the order of steps cannot
     * drift apart.
     */
    private fun beginTask(activity: Activity, task: ExportTask, suggestedName: String, qualityId: Int? = null) {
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
                requestTarget(current, task, suggestedName, qualityId)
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

    private fun requestTarget(activity: Activity, task: ExportTask, suggestedName: String, qualityId: Int?) {
        val activityRef = WeakReference(activity)
        val requested = saf.request(activity, suggestedName) { uri, outcome ->
            if (pickerOwner === activityRef) pickerOwner = null
            when (outcome) {
                SafOutcome.ACCEPTED -> {
                    if (uri != null) {
                        runner.start(activityRef.get()?.takeIf(::isActivityAlive), task, uri, qualityId) { page ->
                            if (page == null) pendingQualityRetry = task to suggestedName
                            else showQualityUnavailable(page, task, suggestedName)
                        }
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
