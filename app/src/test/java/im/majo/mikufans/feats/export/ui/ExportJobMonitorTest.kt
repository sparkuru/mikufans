package im.majo.mikufans.feats.export.ui

import im.majo.mikufans.feats.export.TransferPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportJobMonitorTest {
    private val initial = ExportProgressSnapshot(ExportStage.PREPARING, null, cancellable = true)
    private val halfway = ExportProgressSnapshot(ExportStage.TRANSFERRING, 40, cancellable = true)

    @Test
    fun `a rebound dialog starts from the latest snapshot`() {
        val monitor = ExportJobMonitor()
        val first = FakeUi()
        val job = monitor.begin(initial)
        assertTrue(monitor.attach(first))
        monitor.publish(job, halfway)
        monitor.detach(first)

        val second = FakeUi()
        assertTrue(monitor.attach(second))

        assertEquals(listOf(halfway), second.shown)
    }

    @Test
    fun `detaching a page keeps the job and its progress`() {
        val monitor = ExportJobMonitor()
        val ui = FakeUi()
        val job = monitor.begin(initial)
        monitor.attach(ui)

        monitor.detach(ui)

        // Only the dialog went away: the job does not see a cancel and keeps its state.
        assertTrue(monitor.isActive())
        assertEquals(0, ui.closed)
        val later = halfway.copy(percent = 70)
        monitor.publish(job, later)
        assertEquals(listOf(initial), ui.shown)

        val rebound = FakeUi()
        assertTrue(monitor.attach(rebound))
        assertEquals(listOf(later), rebound.shown)
    }

    @Test
    fun `a page attached after the job ended shows nothing`() {
        val monitor = ExportJobMonitor()
        monitor.begin(initial)
        monitor.finish()

        val late = FakeUi()

        assertFalse(monitor.attach(late))
        assertTrue(late.shown.isEmpty())
        assertFalse(monitor.isActive())
    }

    @Test
    fun `finishing closes every attached dialog and ignores late progress`() {
        val monitor = ExportJobMonitor()
        val first = FakeUi()
        val second = FakeUi()
        val job = monitor.begin(initial)
        monitor.attach(first)
        monitor.attach(second)
        monitor.publish(job, halfway)
        assertEquals(2, first.shown.size)
        assertEquals(0, first.closed)

        monitor.finish()

        assertEquals(1, first.closed)
        assertEquals(1, second.closed)
        monitor.publish(job, halfway)
        assertEquals(2, first.shown.size)
    }

    @Test
    fun `finishing without an attached dialog does not throw`() {
        val monitor = ExportJobMonitor()
        monitor.begin(initial)

        monitor.finish()
        monitor.finish()

        assertFalse(monitor.isActive())
    }

    @Test
    fun `attaching without a job is refused`() {
        val monitor = ExportJobMonitor()
        val ui = FakeUi()

        assertFalse(monitor.attach(ui))
        assertTrue(ui.shown.isEmpty())
    }

    @Test
    fun `a page refused after a finish stays out of the next job`() {
        val monitor = ExportJobMonitor()
        monitor.begin(initial)
        monitor.finish()

        val stalePage = FakeUi()
        assertFalse(monitor.attach(stalePage))

        // A following job must not resurrect the dialog a destroyed page never got.
        val job = monitor.begin(initial)
        monitor.publish(job, halfway)

        assertTrue(monitor.isActive())
        assertTrue(stalePage.shown.isEmpty())
    }

    @Test
    fun `progress from an earlier job cannot reach the current one`() {
        val monitor = ExportJobMonitor()
        val first = monitor.begin(initial)
        monitor.finish()
        val second = monitor.begin(initial)
        val ui = FakeUi()
        assertTrue(monitor.attach(ui))

        monitor.publish(first, halfway)

        assertEquals(listOf(initial), ui.shown)
        assertTrue(monitor.isActive())

        monitor.publish(second, halfway)

        assertEquals(listOf(initial, halfway), ui.shown)
    }

    @Test
    fun `progress does not regress within a phase and a retry can start over`() {
        val monitor = ExportJobMonitor()
        val job = monitor.begin(initial)
        val downloading = halfway.copy(phase = TransferPhase.DOWNLOAD)
        monitor.publish(job, downloading)
        monitor.publish(job, downloading.copy(percent = 10))
        assertEquals(40, monitor.current()?.percent)
        monitor.publish(job, downloading.copy(percent = null, phase = TransferPhase.RETRYING))
        monitor.publish(job, downloading.copy(percent = 5))
        assertEquals(5, monitor.current()?.percent)
    }

    @Test
    fun `cancel state rejects queued progress while retaining the current job`() {
        val monitor = ExportJobMonitor()
        val job = monitor.begin(initial)
        val stopping = halfway.copy(percent = null, cancellable = false, phase = TransferPhase.CANCELLING)
        assertTrue(monitor.publish(job, stopping))
        assertFalse(monitor.publish(job, halfway))
        assertEquals(stopping, monitor.current())
    }

    @Test
    fun `a second job renders its own snapshots only`() {
        val monitor = ExportJobMonitor()
        val first = FakeUi()
        monitor.begin(initial)
        monitor.attach(first)
        monitor.finish()

        val second = FakeUi()
        val restarted = ExportProgressSnapshot(ExportStage.PREPARING, null, cancellable = true)
        val job = monitor.begin(restarted)
        assertTrue(monitor.attach(second))
        val early = halfway.copy(percent = 5)
        monitor.publish(job, early)

        assertEquals(listOf(restarted, early), second.shown)
        assertEquals(1, first.closed)
        assertEquals(listOf(initial), first.shown)
    }

    @Test
    fun `a dialog that fails to close does not block the others`() {
        val monitor = ExportJobMonitor()
        val failing = object : ExportProgressUi {
            override fun show(snapshot: ExportProgressSnapshot) = Unit

            override fun update(snapshot: ExportProgressSnapshot) = Unit

            override fun close() {
                throw IllegalStateException("dialog already gone")
            }
        }
        val healthy = FakeUi()
        monitor.begin(initial)
        monitor.attach(failing)
        monitor.attach(healthy)

        monitor.finish()

        assertEquals(1, healthy.closed)
    }

    @Test
    fun `attaching the same dialog twice keeps one registration`() {
        val monitor = ExportJobMonitor()
        val ui = FakeUi()
        val job = monitor.begin(initial)

        assertTrue(monitor.attach(ui))
        assertTrue(monitor.attach(ui))
        monitor.publish(job, halfway)

        // Re-binding renders again but registers once, so the update arrives once.
        assertEquals(listOf(initial, initial, halfway), ui.shown)
    }

    private class FakeUi : ExportProgressUi {
        val shown = mutableListOf<ExportProgressSnapshot>()
        var closed = 0

        override fun show(snapshot: ExportProgressSnapshot) {
            shown += snapshot
        }

        override fun update(snapshot: ExportProgressSnapshot) {
            shown += snapshot
        }

        override fun close() {
            closed++
        }
    }
}
