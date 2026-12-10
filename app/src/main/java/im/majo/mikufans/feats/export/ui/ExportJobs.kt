package im.majo.mikufans.feats.export.ui

import java.util.concurrent.atomic.AtomicBoolean

/**
 * Process-wide claim for the single export job.
 *
 * This mirrors [im.majo.mikufans.feats.export.ExportSession]'s mutex for UI purposes:
 * a second trigger is refused before a document is created instead of failing later.
 */
internal object ExportJobs {
    private val running = AtomicBoolean(false)

    fun begin(): Boolean = running.compareAndSet(false, true)

    fun end() {
        running.set(false)
    }

    fun isRunning(): Boolean = running.get()
}
