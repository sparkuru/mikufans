package im.majo.mikufans

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsWriteCoordinationTest {
    @Test
    fun `normal write finishing first cannot sync stale remote data after restore`() {
        val local = AtomicReference("initial")
        val remote = AtomicReference("initial")
        val localWritten = CountDownLatch(1)
        val releaseNormal = CountDownLatch(1)
        val restoreStarted = CountDownLatch(1)
        val failure = AtomicReference<Throwable?>(null)

        val normal = controlledThread(failure) {
            ModuleRemotePreferences.writeCoordinated(
                writeLocal = {
                    local.set("normal")
                    localWritten.countDown()
                    check(releaseNormal.await(5, TimeUnit.SECONDS))
                },
                writeRemote = { remote.set("normal"); true },
            )
        }
        val restore = controlledThread(failure) {
            restoreStarted.countDown()
            synchronized(ModuleRemotePreferences) {
                local.set("backup")
                remote.set("backup")
            }
        }

        normal.start()
        try {
            assertTrue(localWritten.await(5, TimeUnit.SECONDS))
            restore.start()
            assertTrue(restoreStarted.await(5, TimeUnit.SECONDS))
            assertBlocked(restore)
        } finally {
            releaseNormal.countDown()
            normal.join(5_000)
            if (restore.state != Thread.State.NEW) restore.join(5_000)
        }
        assertFalse(normal.isAlive)
        assertFalse(restore.isAlive)
        assertNull(failure.get())
        assertEquals("backup", local.get())
        assertEquals("backup", remote.get())
    }

    @Test
    fun `normal write starting during restore waits until both restored stores are consistent`() {
        val local = AtomicReference("initial")
        val remote = AtomicReference("initial")
        val restoreHasLock = CountDownLatch(1)
        val releaseRestore = CountDownLatch(1)
        val normalStarted = CountDownLatch(1)
        val failure = AtomicReference<Throwable?>(null)

        val restore = controlledThread(failure) {
            synchronized(ModuleRemotePreferences) {
                local.set("backup")
                restoreHasLock.countDown()
                check(releaseRestore.await(5, TimeUnit.SECONDS))
                remote.set("backup")
            }
        }
        val normal = controlledThread(failure) {
            normalStarted.countDown()
            ModuleRemotePreferences.writeCoordinated(
                writeLocal = { local.set("normal") },
                writeRemote = { remote.set("normal"); true },
            )
        }

        restore.start()
        try {
            assertTrue(restoreHasLock.await(5, TimeUnit.SECONDS))
            normal.start()
            assertTrue(normalStarted.await(5, TimeUnit.SECONDS))
            assertBlocked(normal)
        } finally {
            releaseRestore.countDown()
            restore.join(5_000)
            if (normal.state != Thread.State.NEW) normal.join(5_000)
        }
        assertFalse(restore.isAlive)
        assertFalse(normal.isAlive)
        assertNull(failure.get())
        assertEquals("normal", local.get())
        assertEquals("normal", remote.get())
    }

    @Test
    fun `failed local commit still reports its result and attempts the remote write`() {
        var remoteCalled = false
        val result = ModuleRemotePreferences.writeCoordinated(
            writeLocal = { false },
            writeRemote = { remoteCalled = true; true },
        )

        assertFalse(result)
        assertTrue(remoteCalled)
    }

    @Test
    fun `an unconfirmed remote write records the settings notice`() {
        var marked = false
        val result = ModuleRemotePreferences.writeCoordinated(
            writeLocal = { "local" },
            writeRemote = { false },
            onRemoteUnconfirmed = { marked = true },
        )

        assertEquals("local", result)
        assertTrue(marked)
    }

    @Test
    fun `a confirmed remote write leaves no settings notice`() {
        var marked = false
        ModuleRemotePreferences.writeCoordinated(
            writeLocal = { true },
            writeRemote = { true },
            onRemoteUnconfirmed = { marked = true },
        )

        assertFalse(marked)
    }

    @Test
    fun `a thrown remote write is treated as unconfirmed`() {
        var marked = false
        ModuleRemotePreferences.writeCoordinated(
            writeLocal = { true },
            writeRemote = { error("framework unavailable") },
            onRemoteUnconfirmed = { marked = true },
        )

        assertTrue(marked)
    }

    private fun controlledThread(failure: AtomicReference<Throwable?>, action: () -> Unit): Thread = Thread {
        runCatching(action).exceptionOrNull()?.let { failure.compareAndSet(null, it) }
    }.apply { isDaemon = true }

    private fun assertBlocked(thread: Thread) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (thread.isAlive && thread.state != Thread.State.BLOCKED && System.nanoTime() < deadline) {
            Thread.yield()
        }
        assertEquals(Thread.State.BLOCKED, thread.state)
    }
}
