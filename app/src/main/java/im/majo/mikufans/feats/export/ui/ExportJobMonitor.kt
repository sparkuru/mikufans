package im.majo.mikufans.feats.export.ui

import im.majo.mikufans.feats.export.TransferPhase

/** Fixed stage of the running export; no host, path or media text is derived from it. */
internal enum class ExportStage {
    /** Source resolution or destination preparation; no byte progress is known yet. */
    PREPARING,

    /** Media bytes are being transferred into the chosen document. */
    TRANSFERRING,
}

/** Immutable progress a rebound dialog renders before the next update arrives. */
internal data class ExportProgressSnapshot(
    val stage: ExportStage,
    val percent: Int?,
    /** Whether the job can still be stopped by the user at this point. */
    val cancellable: Boolean,
    val phase: TransferPhase = TransferPhase.OUTPUT,
)

/** One dialog's side of [ExportJobMonitor]. The runner owns the concrete View. */
internal interface ExportProgressUi {
    /** Renders the current snapshot when the dialog is bound to the running job. */
    fun show(snapshot: ExportProgressSnapshot)

    /** Renders a newer snapshot of the same job. */
    fun update(snapshot: ExportProgressSnapshot)

    /**
     * Dismisses the dialog and releases its callbacks.
     *
     * Called when the job ends or the page stops hosting the dialog. It must never
     * cancel the job, otherwise leaving or rotating the page would abort the export.
     */
    fun close()
}

/**
 * Latest progress of the process-wide export job plus the dialogs bound to it.
 *
 * The job thread only posts updates here, so every method runs on the main thread and
 * no lock or Activity reference is needed. The last snapshot stays available while no
 * dialog is attached, which is what lets a rebuilt page show the job again; [attach]
 * refuses once [finish] ran so an ended job cannot resurrect a dialog.
 */
internal class ExportJobMonitor {
    private var snapshot: ExportProgressSnapshot? = null
    private var job = 0
    private val views = ArrayList<ExportProgressUi>(2)

    fun isActive(): Boolean = snapshot != null

    /**
     * Marks a new job as active with its initial stage.
     *
     * @return the job id its progress must carry, so an update posted by a previous job
     * cannot overwrite this one.
     */
    fun begin(initial: ExportProgressSnapshot): Int {
        job++
        snapshot = initial
        return job
    }

    /**
     * Binds [view] and renders the current snapshot.
     *
     * @return false when no job is active; the view is then not registered.
     */
    fun attach(view: ExportProgressUi): Boolean {
        val current = snapshot ?: return false
        if (views.none { registered -> registered === view }) views += view
        view.show(current)
        return true
    }

    /** Unregisters [view]; the caller closes the dialog it owns. */
    fun detach(view: ExportProgressUi) {
        views.removeAll { registered -> registered === view }
    }

    /**
     * Records and renders newer progress of [job].
     *
     * Updates from an earlier job, and any update after [finish], are ignored so a stale
     * post cannot reopen a dialog or move a newer job backwards.
     */
    fun publish(job: Int, next: ExportProgressSnapshot): Boolean {
        val previous = snapshot ?: return false
        if (job != this.job || previous.phase == TransferPhase.CANCELLING) return false
        val current = if (previous.phase == next.phase && previous.percent != null && next.percent != null) {
            next.copy(percent = maxOf(previous.percent, next.percent))
        } else {
            next
        }
        snapshot = current
        views.forEach { view -> view.update(current) }
        return true
    }

    fun current(): ExportProgressSnapshot? = snapshot

    /** Ends the job and closes every attached dialog. Safe with no attached dialog. */
    fun finish() {
        snapshot = null
        val closing = views.toList()
        views.clear()
        closing.forEach { view -> runCatching { view.close() } }
    }
}
