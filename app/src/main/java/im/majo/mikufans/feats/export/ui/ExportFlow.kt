package im.majo.mikufans.feats.export.ui

import android.app.Activity
import android.os.Handler
import android.widget.Toast
import im.majo.mikufans.feats.RoamingEnv
import im.majo.mikufans.feats.export.AndroidCacheEntrySource
import im.majo.mikufans.feats.export.CachedPart
import im.majo.mikufans.feats.export.ExportEngine
import im.majo.mikufans.feats.export.ExportInterruptResult
import im.majo.mikufans.feats.export.ExportSource
import im.majo.mikufans.feats.export.ExportTask
import im.majo.mikufans.feats.export.parseCachedParts
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

/**
 * User-facing flow for exporting an existing host cache.
 *
 * Every step re-reads the immutable [ExportIdentity] captured by the caller; a part
 * switch or another video in the host cannot replace the task's target. The direct
 * download option is present but disabled in this increment.
 */
internal class ExportFlow(
    private val env: RoamingEnv,
    private val mainHandler: Handler,
) {
    private val saf = ExportSaf(env, mainHandler) { message, error -> env.log(message, error) }
    private val runner = ExportJobRunner(env.hostContext, mainHandler) { message, error -> env.log(message, error) }
    private val listingRequested = AtomicBoolean(false)

    /** Installs the result hook used by the fallback document-picker route. */
    fun prepare(activity: Activity) {
        saf.prepare(activity)
    }

    fun showExportMenu(activity: Activity, identity: ExportIdentity) {
        if (ExportJobs.isRunning()) {
            toast(ExportMessages.BUSY)
            return
        }
        val options = arrayOf(ExportMessages.OPTION_DOWNLOAD_PART, ExportMessages.OPTION_EXPORT_CACHE)
        runCatching {
            hostDialog(activity)
                .setTitle(ExportMessages.DIALOG_TITLE)
                .setItems(options) { dialog, which ->
                    dialog.dismiss()
                    when (which) {
                        0 -> toast(ExportMessages.DIRECT_UNAVAILABLE)
                        1 -> beginCacheExport(activity, identity)
                    }
                }
                .setNegativeButton(ExportMessages.CANCEL, null)
                .show()
        }.onFailure { error ->
            env.log("video export menu failed: ${error.javaClass.simpleName}", null)
        }
    }

    private fun beginCacheExport(activity: Activity, identity: ExportIdentity) {
        if (ExportJobs.isRunning()) {
            toast(ExportMessages.BUSY)
            return
        }
        if (!listingRequested.compareAndSet(false, true)) return
        val activityRef = WeakReference(activity)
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
            mainHandler.post { showPartPicker(activityRef.get(), identity, parts) }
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
                .show()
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
                .show()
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
        val activityRef = WeakReference(activity)
        Thread({
            val interrupted = runCatching {
                ExportEngine.stateStore(env.hostContext).markInterrupted(System.currentTimeMillis())
            }.getOrDefault(ExportInterruptResult.FAILED)
            mainHandler.post {
                if (interrupted == ExportInterruptResult.MARKED || interrupted == ExportInterruptResult.CLEARED) {
                    toast(ExportMessages.LAST_UNFINISHED)
                }
                val current = activityRef.get()
                if (current == null || !isActivityAlive(current)) return@post
                requestTarget(current, identity, part, task)
            }
        }, "mikufans-export-state").start()
    }

    private fun requestTarget(activity: Activity, identity: ExportIdentity, part: CachedPart, task: ExportTask) {
        val suggestedName = ExportMessages.suggestedFileName(identity.title, part.partTitle, part.page)
        val activityRef = WeakReference(activity)
        val requested = saf.request(activity, suggestedName) { uri, outcome ->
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
        if (!requested) toast(ExportMessages.PICKER_FAILED)
    }

    private fun toast(message: String) {
        mainHandler.post {
            runCatching { Toast.makeText(env.hostContext, message, Toast.LENGTH_LONG).show() }
        }
    }
}
