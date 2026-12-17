package im.majo.mikufans

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsRecoveryTest {
    @Test
    fun `an unconfirmed marker prevents either settings store from being written`() {
        var wroteSettings = false
        val result = restoreWithPendingRecovery(
            begin = { false },
            finishImport = { error("must not finish") },
            restore = { wroteSettings = true; SettingsRestoreResult.SUCCESS },
        )
        assertEquals(SettingsRestoreResult.ROLLED_BACK, result)
        assertFalse(wroteSettings)
    }

    @Test
    fun `an unconfirmed marker completion is not reported as a successful import`() {
        val result = restoreWithPendingRecovery(
            begin = { true },
            finishImport = { false },
            restore = { SettingsRestoreResult.SUCCESS },
        )
        assertEquals(SettingsRestoreResult.UNCERTAIN, result)
    }

    @Test
    fun `a prior pending state survives a failed import but a successful import updates both stores`() {
        val disk = Disk(pending = true)
        val failed = disk.restore {
            assertTrue(disk.pending)
            SettingsRestoreResult.UNCERTAIN
        }
        assertEquals(SettingsRestoreResult.UNCERTAIN, failed)
        assertTrue(disk.pending)
        assertEquals(0, disk.finishedImports)

        val succeeded = disk.restore {
            assertTrue(disk.pending)
            disk.local["switch"] = true
            disk.remote["switch"] = true
            SettingsRestoreResult.SUCCESS
        }
        assertEquals(SettingsRestoreResult.SUCCESS, succeeded)
        assertEquals(disk.local, disk.remote)
        assertFalse(disk.pending)
        assertEquals(1, disk.finishedImports)
    }

    @Test
    fun `interruption on either side of local commit recovers the surviving local snapshot`() {
        listOf(false, true).forEach { localWasWritten ->
            val disk = Disk()
            disk.restore {
                assertTrue(disk.pending)
                disk.remote["switch"] = false
                if (localWasWritten) {
                    disk.local["switch"] = true
                    disk.durableLocal["switch"] = true
                }
                error("simulate interrupted process")
            }
            assertTrue(disk.pending)

            // A new process loads disk, not the previous process's in-memory preference map.
            disk.local.clear()
            disk.local.putAll(disk.durableLocal)
            val reopened = Coordinator(disk)
            assertTrue(reopened.sync())
            assertEquals(localWasWritten, disk.remote["switch"])
            assertEquals("keep", disk.remote["other"])
            assertFalse(disk.pending)
            assertTrue(disk.review)
        }
    }

    @Test
    fun `unavailable or failed remote commits keep the marker until a later retry`() {
        val disk = Disk(pending = true)
        val reopened = Coordinator(disk)
        assertFalse(reopened.sync(available = false))
        assertTrue(disk.pending)
        assertFalse(disk.review)

        disk.local["switch"] = true
        assertFalse(reopened.sync(commit = false))
        assertTrue(disk.pending)
        assertFalse(disk.review)
        assertEquals(false, disk.remote["switch"])

        assertTrue(reopened.sync())
        assertEquals(true, disk.remote["switch"])
        assertFalse(disk.pending)
        assertTrue(disk.review)
    }

    @Test
    fun `unconfirmed local changes cannot be synchronized or clear recovery`() {
        val disk = Disk(pending = true)
        disk.local["switch"] = true
        val reopened = Coordinator(disk)

        assertFalse(reopened.sync(localCommit = false))
        assertEquals(false, disk.durableLocal["switch"])
        assertEquals(false, disk.remote["switch"])
        assertTrue(disk.pending)
        assertFalse(disk.review)

        assertTrue(reopened.sync())
        assertEquals(true, disk.durableLocal["switch"])
        assertEquals(true, disk.remote["switch"])
        assertFalse(disk.pending)
        assertTrue(disk.review)
    }

    @Test
    fun `local persistence exception prevents remote sync and retains recovery`() {
        var remoteWrites = 0
        var pending = true
        val synced = ModuleRemotePreferences.syncSnapshotCoordinated(
            readLocal = { mapOf("switch" to true) },
            confirmLocal = { error("local persistence failed") },
            writeRemote = { remoteWrites++; true },
            isPending = { pending },
            finishRecovery = { pending = false; true },
        )
        assertFalse(synced)
        assertEquals(0, remoteWrites)
        assertTrue(pending)
    }

    @Test
    fun `ordinary snapshot sync does not require a local recovery commit`() {
        var remote: Map<String, Boolean>? = null
        val synced = ModuleRemotePreferences.syncSnapshotCoordinated(
            readLocal = { mapOf("switch" to true) },
            confirmLocal = { error("not recovering") },
            writeRemote = { remote = it; true },
            isPending = { false },
            finishRecovery = { error("not recovering") },
        )
        assertTrue(synced)
        assertEquals(mapOf("switch" to true), remote)
    }

    @Test
    fun `an unsynced notice clears only after the snapshot reaches the remote store`() {
        var unsynced = true
        var remote: Map<String, Boolean>? = null
        fun sync(commit: Boolean): Boolean = ModuleRemotePreferences.syncSnapshotCoordinated(
            readLocal = { mapOf("switch" to true) },
            confirmLocal = { true },
            writeRemote = { snapshot ->
                if (commit) {
                    remote = snapshot
                    true
                } else {
                    false
                }
            },
            isPending = { false },
            finishRecovery = { error("not recovering") },
            clearUnsynced = { unsynced = false },
        )

        assertFalse(sync(commit = false))
        assertTrue(unsynced)
        assertTrue(sync(commit = true))
        assertFalse(unsynced)
        assertEquals(mapOf("switch" to true), remote)
    }

    @Test
    fun `ordinary sync notice yields to import recovery and precedes review`() {
        assertEquals(
            SettingsRecoveryNotice.PENDING,
            recoveryNotice(pending = true, unsynced = true, review = true),
        )
        assertEquals(
            SettingsRecoveryNotice.UNSYNCED,
            recoveryNotice(pending = false, unsynced = true, review = true),
        )
        assertEquals(
            SettingsRecoveryNotice.REVIEW,
            recoveryNotice(pending = false, unsynced = false, review = true),
        )
        assertEquals(
            SettingsRecoveryNotice.NONE,
            recoveryNotice(pending = false, unsynced = false, review = false),
        )
    }

    @Test
    fun `a thrown remote error and an unconfirmed journal update retain pending recovery`() {
        var pending = true
        var recoveryCalls = 0
        assertFalse(syncWithPendingRecovery(
            isPending = { pending },
            syncRemote = { error("framework unavailable") },
            finishRecovery = { recoveryCalls++; true },
        ))
        assertTrue(pending)
        assertEquals(0, recoveryCalls)

        assertTrue(syncWithPendingRecovery(
            isPending = { pending },
            syncRemote = { true },
            finishRecovery = { recoveryCalls++; false },
        ))
        assertTrue(pending)
        assertEquals(1, recoveryCalls)
    }

    @Test
    fun `repeated attach and bind reconcile only once and retain review until acknowledged`() {
        val disk = Disk(pending = true)
        val reopened = Coordinator(disk)
        assertTrue(reopened.sync())
        assertTrue(reopened.sync())
        assertEquals(1, disk.finishedRecoveries)
        assertTrue(disk.review)
        assertFalse(disk.pending)
    }

    @Test
    fun `a new ordinary write waits for a recovery snapshot and cannot be overwritten by it`() {
        val disk = Disk(pending = true)
        val enteredRemote = CountDownLatch(1)
        val releaseRemote = CountDownLatch(1)
        val normalStarted = CountDownLatch(1)
        val failure = AtomicReference<Throwable?>(null)
        val recovery = checkedThread(failure) {
            Coordinator(disk).sync(beforeCommit = {
                enteredRemote.countDown()
                check(releaseRemote.await(5, TimeUnit.SECONDS))
            })
        }
        val normal = checkedThread(failure) {
            normalStarted.countDown()
            ModuleRemotePreferences.writeCoordinated(
                writeLocal = { disk.local["switch"] = true },
                writeRemote = { disk.remote["switch"] = true; true },
            )
        }

        recovery.start()
        try {
            assertTrue(enteredRemote.await(5, TimeUnit.SECONDS))
            normal.start()
            assertTrue(normalStarted.await(5, TimeUnit.SECONDS))
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (normal.isAlive && normal.state != Thread.State.BLOCKED && System.nanoTime() < deadline) Thread.yield()
            assertEquals(Thread.State.BLOCKED, normal.state)
        } finally {
            releaseRemote.countDown()
            recovery.join(5_000)
            if (normal.state != Thread.State.NEW) normal.join(5_000)
        }
        assertFalse(recovery.isAlive)
        assertFalse(normal.isAlive)
        assertNull(failure.get())
        assertEquals(true, disk.local["switch"])
        assertEquals(true, disk.remote["switch"])
        assertFalse(disk.pending)
    }

    private class Disk(var pending: Boolean = false) {
        var review = false
        var finishedImports = 0
        var finishedRecoveries = 0
        val local = mutableMapOf<String, Any>("switch" to false, "other" to "keep")
        val durableLocal = local.toMutableMap()
        val remote = local.toMutableMap()

        fun restore(action: () -> SettingsRestoreResult): SettingsRestoreResult = restoreWithPendingRecovery(
            begin = { pending = true; true },
            finishImport = { pending = false; finishedImports++; true },
            restore = action,
        )
    }

    private class Coordinator(private val disk: Disk) {
        fun sync(
            available: Boolean = true,
            commit: Boolean = true,
            localCommit: Boolean = true,
            beforeCommit: () -> Unit = {},
        ): Boolean = ModuleRemotePreferences.syncSnapshotCoordinated(
            readLocal = { disk.local.toMap() },
            confirmLocal = { snapshot ->
                if (!localCommit) false else {
                    disk.durableLocal.clear()
                    disk.durableLocal.putAll(snapshot)
                    true
                }
            },
            writeRemote = { snapshot ->
                beforeCommit()
                if (!available || !commit) false else {
                    disk.remote.clear()
                    disk.remote.putAll(snapshot)
                    true
                }
            },
            isPending = { disk.pending },
            finishRecovery = { disk.pending = false; disk.review = true; disk.finishedRecoveries++; true },
        )
    }

    private fun checkedThread(failure: AtomicReference<Throwable?>, action: () -> Unit): Thread = Thread {
        runCatching(action).exceptionOrNull()?.let { failure.compareAndSet(null, it) }
    }.apply { isDaemon = true }
}
