package im.majo.mikufans.feats.export.ui

import android.app.Activity
import android.app.AlertDialog
import android.app.Application
import android.content.Context
import android.content.res.Resources
import android.net.Uri
import android.os.Handler
import android.os.PowerManager
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import im.majo.mikufans.feats.export.DirectMediaSource
import im.majo.mikufans.feats.export.ExportEngine
import im.majo.mikufans.feats.export.ExportErrorCode
import im.majo.mikufans.feats.export.ExportResult
import im.majo.mikufans.feats.export.ExportSession
import im.majo.mikufans.feats.export.ExportStateWrite
import im.majo.mikufans.feats.export.ExportTask
import im.majo.mikufans.feats.export.RemuxProgress
import im.majo.mikufans.feats.export.TransferPhase
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Runs one export job on a background thread and reports its progress.
 *
 * Direct downloads resolve and fetch their media inside the same job thread, so the
 * progress dialog covers downloading and muxing.
 * The job keeps a `PARTIAL_WAKE_LOCK` only for its own duration so locking the screen
 * does not pause the copy. No foreground service or new permission is added: when the
 * host process is killed the persisted record is left for the entry point to close as
 * interrupted.
 *
 * The dialog is bound to a page, not to the job: [attach] shows the running job again
 * after the page is resumed or rebuilt, [detach] drops only that page's dialog, and a
 * finished job ignores later attachments. The runner keeps the latest progress in
 * [ExportJobMonitor] instead of in the dialog, so leaving or rotating the page never
 * changes the task. UI work is skipped when the activity is gone; the persisted state
 * and the toast remain.
 */
internal class ExportJobRunner(
    private val context: Context,
    private val mainHandler: Handler,
    private val logger: (String, Throwable?) -> Unit,
    moduleResources: Resources?,
    /** Checked at job start so a disabled switch never creates a host-session source. */
    private val sessionSource: (() -> DirectMediaSource?)? = null,
) {
    private val cancelRequested = AtomicBoolean(false)
    private val monitor = ExportJobMonitor()
    private val notification = ExportNotification(context, moduleResources)

    /**
     * True while no dialog is bound and the job reports through its notification.
     * Every access is on the main thread.
     */
    private var backgrounded = false

    /** Identity of the running job for the notification's return link. */
    private var currentBvid = ""
    private var currentJob = 0

    /**
     * Dialogs by page. Every access runs on the main thread (`attach`, `detach`,
     * `finish` and the dialog's own cancel button), so no lock is needed.
     *
     * Entries are removed when their dialog closes, because a dialog strongly holds the
     * page context it was built with: weak keys alone would never let that page go.
     */
    private val attachments = HashMap<Activity, ProgressDialog>(2)

    @Volatile
    private var session: ExportSession? = null

    fun start(
        activity: Activity?,
        task: ExportTask,
        uri: Uri,
        requestedQualityId: Int? = null,
        onQualityUnavailable: ((Activity?) -> Unit)? = null,
    ): Boolean {
        if (!ExportJobs.begin()) {
            toast(ExportMessages.BUSY)
            return false
        }
        cancelRequested.set(false)
        backgrounded = false
        currentBvid = task.bvid
        notification.cancelProgress()
        return try {
            val runningSession = ExportEngine.createSession(context, logger, sessionSource, requestedQualityId)
            session = runningSession
            val job = monitor.begin(ExportProgressSnapshot(ExportStage.PREPARING, null, cancellable = true))
            currentJob = job
            // Per job, so a stale sample cannot change the throttle state of the next job.
            val published = AtomicReference<ExportProgressSnapshot?>()
            if (!attach(activity)) {
                // No dialog could be bound (dead page or failed dialog): the background
                // notification is then the only progress channel for this job.
                enterBackground(ExportProgressSnapshot(ExportStage.PREPARING, null, cancellable = true))
            }
            Thread({
                val wakeLock = acquireWakeLock()
                var result: ExportResult = ExportResult.Failure(
                    ExportErrorCode.TARGET_UNAVAILABLE,
                    ExportStateWrite.NOT_ATTEMPTED,
                )
                try {
                    result = runJob(task, uri, job, published)
                } catch (error: Exception) {
                    logger("video export job failed: ${error.javaClass.simpleName}", null)
                } finally {
                    releaseWakeLock(wakeLock)
                    session = null
                    val finished = result
                    mainHandler.post { finish(finished, onQualityUnavailable) }
                }
            }, "mikufans-export").start()
            true
        } catch (error: Exception) {
            // A job that never reached its thread must not leave the single slot claimed.
            logger("video export start failed: ${error.javaClass.simpleName}", null)
            abandon()
            toast(ExportMessages.START_FAILED)
            false
        }
    }

    /**
     * Binds the running job's progress dialog to [activity], or re-renders the one this
     * page already owns.
     *
     * The hook calls this when an ordinary details page is resumed or its entry is
     * installed, so leaving and returning (or rotating) shows progress again.
     *
     * @return false when no job runs, the job is already stopping, the page is gone, or
     * the dialog cannot be built. The job itself continues in every case.
     */
    fun attach(activity: Activity?): Boolean {
        if (activity == null || !isActivityAlive(activity)) return false
        // A cancel already dismissed the dialog; rebinding it would show a job that is
        // about to report its result.
        if (cancelRequested.get()) return false
        if (!monitor.isActive()) return false
        val existing = attachments[activity]
        if (existing != null) {
            val rebound = runCatching { monitor.attach(existing) }.getOrElse { error ->
                logger("video export progress rebind failed: ${error.javaClass.simpleName}", null)
                false
            }
            if (rebound) enterForeground()
            return rebound
        }
        val dialog = createProgressDialog(activity) ?: return false
        val attached = runCatching { monitor.attach(dialog) }.getOrElse { error ->
            logger("video export progress dialog failed: ${error.javaClass.simpleName}", null)
            false
        }
        if (!attached) {
            dialog.close()
            return false
        }
        attachments[activity] = dialog
        enterForeground()
        return true
    }

    /** A visible dialog replaces the background notification. */
    private fun enterForeground() {
        backgrounded = false
        notification.cancelProgress()
    }

    /** The dialog was collapsed or its page left; keep progress in the notification. */
    private fun enterBackground(snapshot: ExportProgressSnapshot?) {
        backgrounded = true
        notification.showProgress(
            snapshot ?: ExportProgressSnapshot(ExportStage.PREPARING, null, cancellable = true),
            currentBvid,
        )
    }

    /**
     * Drops [activity]'s dialog while the job keeps running.
     *
     * The host stops, destroys or rebuilds the page; cancelling here would abort the
     * export on rotation or a back navigation. A later resume attaches a new dialog.
     */
    fun detach(activity: Activity?) {
        val page = activity ?: return
        val dialog = attachments.remove(page) ?: return
        val snapshot = dialog.lastSnapshot
        monitor.detach(dialog)
        dialog.close()
        if (monitor.isActive()) enterBackground(snapshot)
    }

    private fun runJob(task: ExportTask, uri: Uri, job: Int, published: AtomicReference<ExportProgressSnapshot?>): ExportResult {
        val active = session
            ?: return ExportResult.Failure(ExportErrorCode.TARGET_UNAVAILABLE, ExportStateWrite.NOT_ATTEMPTED)
        val descriptor = if (cancelRequested.get()) {
            active.cancel()
            null
        } else {
            try {
                context.contentResolver.openFileDescriptor(uri, "rw")
            } catch (error: Exception) {
                logger("export target open failed: ${error.javaClass.simpleName}", null)
                null
            }
        }
        // A null descriptor must reach the session so export_status replaces the previous result.
        return descriptor.use { opened ->
            active.run(task, opened?.fileDescriptor) { progress ->
                publishProgress(job, published, progress)
            }
        }
    }

    private fun createProgressDialog(activity: Activity): ProgressDialog? = runCatching {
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
        lateinit var progressDialog: ProgressDialog
        val dialog = hostDialog(activity)
            .setTitle(ExportMessages.PROGRESS_TITLE)
            .setView(layout)
            .setNeutralButton(ExportMessages.BACKGROUND) { _, _ -> progressDialog.backgroundFromUser() }
            .setNegativeButton(ExportMessages.CANCEL) { _, _ -> progressDialog.cancelFromUser() }
            // Back or an outside tap collapses the dialog; only the explicit cancel
            // button may stop the job.
            .setOnCancelListener { progressDialog.backgroundFromUser() }
            .create()
        progressDialog = ProgressDialog(WeakReference(activity), dialog, bar, text)
        dialog.show()
        progressDialog
    }.getOrElse { error ->
        logger("video export progress dialog failed: ${error.javaClass.simpleName}", null)
        null
    }

    private fun requestCancel() {
        cancelRequested.set(true)
        runCatching { session?.cancel() }
        val stopping = ExportProgressSnapshot(ExportStage.TRANSFERRING, null, false, TransferPhase.CANCELLING)
        if (monitor.publish(currentJob, stopping) && backgrounded) {
            notification.showProgress(stopping, currentBvid)
        }
    }

    private fun publishProgress(job: Int, published: AtomicReference<ExportProgressSnapshot?>, progress: RemuxProgress) {
        val total = progress.totalBytes
        val percent = if (total > 0L) ((progress.bytes.coerceIn(0L, total).toDouble() / total) * 100).toInt() else null
        val snapshot = ExportProgressSnapshot(ExportStage.TRANSFERRING, percent, true, progress.phase)
        // The backend reports every sample; only a changed stage or percentage is worth posting
        // to the main thread, otherwise a long video queues tens of thousands of runnables.
        if (published.getAndSet(snapshot) == snapshot) return
        mainHandler.post {
            // The monitor drops this when its job ended or a newer job replaced it, so a
            // late sample cannot reopen a dialog or move the next job backwards. A
            // reattached dialog renders the current snapshot on attach.
            if (monitor.publish(job, snapshot) && backgrounded) {
                monitor.current()?.let { notification.showProgress(it, currentBvid) }
            }
        }
    }

    private fun finish(result: ExportResult, onQualityUnavailable: ((Activity?) -> Unit)?) {
        val visiblePage = attachments.keys.firstOrNull(::isActivityAlive)
        monitor.finish()
        attachments.clear()
        ExportJobs.end()
        val wasBackgrounded = backgrounded
        backgrounded = false
        val message = ExportMessages.resultMessage(result)
        if (result is ExportResult.Failure && result.code == ExportErrorCode.QUALITY_UNAVAILABLE) {
            onQualityUnavailable?.invoke(visiblePage)
        }
        // A backgrounded job reports through the notification; the toast is the fallback
        // when notifications are unavailable, so the result is never lost.
        if (wasBackgrounded && notification.showResult(message, currentBvid)) return
        notification.cancelProgress()
        toast(message)
    }

    /** Releases a job that never started, without reporting a result it never produced. */
    private fun abandon() {
        session = null
        monitor.finish()
        attachments.clear()
        ExportJobs.end()
        backgrounded = false
        notification.cancelProgress()
    }

    private fun removeAttachment(dialog: ProgressDialog) {
        attachments.entries.removeAll { entry -> entry.value === dialog }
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

    /**
     * The visible side of one job. Only the user's cancel action sets the cancel flag;
     * a stopped or destroyed page just closes the dialog and keeps the job running.
     */
    private inner class ProgressDialog(
        private val activityRef: WeakReference<Activity>,
        private val dialog: AlertDialog,
        private val bar: ProgressBar,
        private val text: TextView,
    ) : ExportProgressUi {
        private val closed = AtomicBoolean(false)
        private var callbacks: Application.ActivityLifecycleCallbacks? = null

        /** Latest rendered progress, so collapsing can post an accurate notification. */
        var lastSnapshot: ExportProgressSnapshot? = null
            private set

        override fun show(snapshot: ExportProgressSnapshot) {
            render(snapshot)
            observePageGone()
        }

        override fun update(snapshot: ExportProgressSnapshot) {
            render(snapshot)
        }

        private fun render(snapshot: ExportProgressSnapshot) {
            if (closed.get() || !dialog.isShowing) return
            lastSnapshot = snapshot
            runCatching {
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.isEnabled = snapshot.cancellable
            }
            val percent = snapshot.percent
            if (snapshot.stage != ExportStage.TRANSFERRING || percent == null) {
                bar.isIndeterminate = true
                text.text = if (snapshot.stage == ExportStage.TRANSFERRING) ExportMessages.progressText(null, snapshot.phase)
                    else ExportMessages.PROGRESS_WAITING
                return
            }
            bar.isIndeterminate = false
            bar.progress = percent * (PROGRESS_MAX / 100)
            text.text = ExportMessages.progressText(percent, snapshot.phase)
        }

        /** The user stopped the job; the result still arrives through [finish]. */
        fun cancelFromUser() {
            requestCancel()
            monitor.detach(this)
            close()
        }

        /** Hides the dialog while the job keeps running and reports through a notification. */
        fun backgroundFromUser() {
            if (closed.get()) return
            monitor.detach(this)
            close()
            enterBackground(lastSnapshot)
        }

        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            // Drop the page's entry before dismissing so a later attach cannot reuse a
            // closed dialog.
            removeAttachment(this)
            callbacks?.let { listener ->
                callbacks = null
                runCatching { activityRef.get()?.application?.unregisterActivityLifecycleCallbacks(listener) }
            }
            runCatching { if (dialog.isShowing) dialog.dismiss() }
        }

        /**
         * Drops the dialog when its page stops or is destroyed; never cancels the job.
         *
         * Stopping, not only destroying, is the trigger because the host tears down the
         * page's windows before `onActivityDestroyed` is dispatched: dismissing there
         * leaves the dialog window behind and makes the host log a leaked window.
         */
        private fun observePageGone() {
            if (callbacks != null) return
            val application = activityRef.get()?.application ?: return
            val listener = object : PageLifecycleCallbacks() {
                override fun onActivityStopped(activity: Activity) {
                    if (activity === activityRef.get()) detach(activity)
                }

                override fun onActivityDestroyed(activity: Activity) {
                    if (activity === activityRef.get()) detach(activity)
                }
            }
            callbacks = listener
            runCatching { application.registerActivityLifecycleCallbacks(listener) }
                .onFailure { callbacks = null }
        }
    }

    private companion object {
        const val WAKE_LOCK_TAG = "mikufans:export"
        const val WAKE_LOCK_TIMEOUT_MS = 30L * 60L * 1000L
        const val PROGRESS_MAX = 1000
    }
}
