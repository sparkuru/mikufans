package im.majo.mikufans

import java.io.Closeable
import java.util.concurrent.CancellationException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupOperationTest {
    @Test
    fun `a cancelled operation cannot deliver after a newer operation begins`() {
        val old = BackupOperation()
        assertTrue(canDeliverBackupResult(old, old))
        old.cancel()
        val newer = BackupOperation()

        assertFalse(canDeliverBackupResult(old, old))
        assertFalse(canDeliverBackupResult(newer, old))
        assertTrue(canDeliverBackupResult(newer, newer))
    }

    @Test
    fun `cancelling closes an active stream without waiting for close to finish`() {
        val operation = BackupOperation()
        val closeStarted = CountDownLatch(1)
        val allowClose = CountDownLatch(1)
        val cancelReturned = CountDownLatch(1)
        operation.track(Closeable {
            closeStarted.countDown()
            allowClose.await(5, TimeUnit.SECONDS)
        })

        Thread {
            operation.cancel()
            cancelReturned.countDown()
        }.start()
        try {
            assertTrue(closeStarted.await(2, TimeUnit.SECONDS))
            assertTrue(cancelReturned.await(2, TimeUnit.SECONDS))
            assertTrue(operation.isCancelled())
        } finally {
            allowClose.countDown()
        }
    }

    @Test
    fun `a stream that opens after cancellation is closed without being used`() {
        val operation = BackupOperation()
        var closed = false
        operation.cancel()

        val failure = runCatching {
            Closeable { closed = true }.use { operation.track(it) }
        }.exceptionOrNull()

        assertTrue(failure is CancellationException)
        assertTrue(closed)
    }
}
