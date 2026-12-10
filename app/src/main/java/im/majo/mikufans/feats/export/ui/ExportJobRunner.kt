package im.majo.mikufans.feats.export.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.PowerManager
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import im.majo.mikufans.feats.export.ExportEngine
import im.majo.mikufans.feats.export.ExportErrorCode
import im.majo.mikufans.feats.export.ExportResult
import im.majo.mikufans.feats.export.ExportSession
import im.majo.mikufans.feats.export.ExportStateWrite
import im.majo.mikufans.feats.export.ExportTask
import im.majo.mikufans.feats.export.RemuxProgress
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Runs one export job on a background thread and reports its progress.
 *
 * Direct downloads resolve and fetch their media inside the same job thread, so the
 * progress dialog covers downloading and muxing.
 * The job keeps a `PARTIAL_WAKE_LOCK` only for its own duration so locking the screen
 * does not pause the copy. No foreground service or new permission is added: when the
 * host process is killed the persisted record is left for the entry point to close as
 * interrupted. UI work is skipped when the activity is gone; the persisted state and
 * the toast remain.
 */
internal class ExportJobRunner(
    private val context: Context,
    private val mainHandler: Handler,
    private val logger: (String, Throwable?) -> Unit,
) {
    private val cancelRequested = AtomicBoolean(false)

    @Volatile
    private var session: ExportSession? = null

    fun start(activity: Activity?, task: ExportTask, uri: Uri): Boolean {
        if (!ExportJobs.begin()) {
            toast(ExportMessages.BUSY)
            return false
        }
        cancelRequested.set(false)
        var widgets: Widgets? = null
        return try {
            val runningSession = ExportEngine.createSession(context, logger)
            session = runningSession
            widgets = if (activity != null && isActivityAlive(activity)) {
                showProgress(activity, runningSession)
            } else {
                null
            }
            val jobWidgets = widgets
            Thread({
                val wakeLock = acquireWakeLock()
                var result: ExportResult = ExportResult.Failure(
                    ExportErrorCode.TARGET_UNAVAILABLE,
                    ExportStateWrite.NOT_ATTEMPTED,
                )
                try {
                    result = if (cancelRequested.get()) {
                        ExportResult.Cancelled(ExportStateWrite.NOT_ATTEMPTED, false, false)
                    } else {
                        runJob(task, uri, jobWidgets)
                    }
                } catch (error: Exception) {
                    logger("video export job failed: ${error.javaClass.simpleName}", null)
                } finally {
                    releaseWakeLock(wakeLock)
                    session = null
                    val finished = result
                    mainHandler.post { finish(jobWidgets, finished) }
                }
            }, "mikufans-export").start()
            true
        } catch (error: Exception) {
            // A job that never reached its thread must not leave the single slot claimed.
            logger("video export start failed: ${error.javaClass.simpleName}", null)
            session = null
            widgets?.release()
            ExportJobs.end()
            toast(ExportMessages.START_FAILED)
            false
        }
    }

    private fun runJob(task: ExportTask, uri: Uri, widgets: Widgets?): ExportResult {
        val descriptor = runCatching { context.contentResolver.openFileDescriptor(uri, "rw") }.getOrNull()
            ?: return ExportResult.Failure(ExportErrorCode.TARGET_UNAVAILABLE, ExportStateWrite.NOT_ATTEMPTED)
        return descriptor.use { opened ->
            val active = session
                ?: return ExportResult.Failure(ExportErrorCode.TARGET_UNAVAILABLE, ExportStateWrite.NOT_ATTEMPTED)
            active.run(task, opened.fileDescriptor) { progress ->
                updateProgress(widgets, progress)
            }
        }
    }

    private fun showProgress(activity: Activity, runningSession: ExportSession): Widgets? = runCatching {
        val padding = dp(activity, 24)
        val layout = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding / 2)
        }
        val text = TextView(activity).apply {
            this.text = ExportMessages.PROGRESS_WAITING
            textSize = 14f
        }
        val bar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            max = PROGRESS_MAX
        }
        layout.addView(text, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        layout.addView(
            bar,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(activity, 12)
            },
        )
        val dialog = hostDialog(activity)
            .setTitle(ExportMessages.PROGRESS_TITLE)
            .setView(layout)
            .setNegativeButton(ExportMessages.CANCEL) { current, _ ->
                requestCancel(runningSession)
                current.dismiss()
            }
            .setOnCancelListener { requestCancel(runningSession) }
            .create()
        dialog.show()
        val widgets = Widgets(dialog, bar, text, WeakReference(activity))
        widgets.observeDestroy()
        widgets
    }.getOrElse { error ->
        logger("video export progress dialog failed: ${error.javaClass.simpleName}", null)
        null
    }

    private fun requestCancel(runningSession: ExportSession) {
        cancelRequested.set(true)
        runningSession.cancel()
    }

    private fun updateProgress(widgets: Widgets?, progress: RemuxProgress) {
        if (widgets == null) return
        val total = progress.totalBytes
        if (total <= 0L) return
        val percent = ((progress.bytes.coerceIn(0L, total) * 100L) / total).toInt().coerceIn(0, 100)
        // The backend reports every sample; only a changed percentage is worth posting
        // to the main thread, otherwise a long video queues tens of thousands of runnables.
        if (!widgets.shouldPublish(percent)) return
        mainHandler.post {
            val activity = widgets.activity.get()
            if (activity == null || activity.isFinishing || activity.isDestroyed) {
                widgets.release()
                return@post
            }
            if (!widgets.dialog.isShowing) return@post
            if (cancelRequested.get()) return@post
            widgets.bar.isIndeterminate = false
            widgets.bar.progress = percent * (PROGRESS_MAX / 100)
            widgets.text.text = ExportMessages.progressText(percent)
        }
    }

    private fun finish(widgets: Widgets?, result: ExportResult) {
        ExportJobs.end()
        widgets?.release()
        toast(ExportMessages.resultMessage(result))
    }

    private fun acquireWakeLock(): PowerManager.WakeLock? = runCatching {
        val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return null
        power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
            setReferenceCounted(false)
            acquire(WAKE_LOCK_TIMEOUT_MS)
        }
    }.getOrElse { error ->
        logger("video export wake lock unavailable: ${error.javaClass.simpleName}", null)
        null
    }

    private fun releaseWakeLock(lock: PowerManager.WakeLock?) {
        if (lock == null) return
        runCatching { if (lock.isHeld) lock.release() }
    }

    private fun toast(message: String) {
        mainHandler.post {
            runCatching { Toast.makeText(context, message, Toast.LENGTH_LONG).show() }
        }
    }

    private inner class Widgets(
        val dialog: AlertDialog,
        val bar: ProgressBar,
        val text: TextView,
        val activity: WeakReference<Activity>,
    ) {
        private val lastPublishedPercent = AtomicInteger(Int.MIN_VALUE)
        private var callbacks: android.app.Application.ActivityLifecycleCallbacks? = null

        /** True when [percent] differs from the last value posted. */
        fun shouldPublish(percent: Int): Boolean =
            lastPublishedPercent.getAndSet(percent) != percent

        /** Dismisses the dialog if the host destroys the activity instead of the job. */
        fun observeDestroy() {
            val application = activity.get()?.application ?: return
            val listener = object : android.app.Application.ActivityLifecycleCallbacks {
                override fun onActivityCreated(target: Activity, savedInstanceState: android.os.Bundle?) = Unit

                override fun onActivityStarted(target: Activity) = Unit

                override fun onActivityResumed(target: Activity) = Unit

                override fun onActivityPaused(target: Activity) = Unit

                override fun onActivityStopped(target: Activity) = Unit

                override fun onActivitySaveInstanceState(target: Activity, outState: android.os.Bundle) = Unit

                override fun onActivityDestroyed(target: Activity) {
                    if (target === activity.get()) {
                        release()
                    }
                }
            }
            callbacks = listener
            application.registerActivityLifecycleCallbacks(listener)
        }

        fun release() {
            runCatching { if (dialog.isShowing) dialog.dismiss() }
            callbacks?.let { listener ->
                callbacks = null
                runCatching { activity.get()?.application?.unregisterActivityLifecycleCallbacks(listener) }
            }
        }
    }

    private companion object {
        const val WAKE_LOCK_TAG = "mikufans:export"
        const val WAKE_LOCK_TIMEOUT_MS = 30L * 60L * 1000L
        const val PROGRESS_MAX = 1000
    }
}
