package im.majo.mikufans.health

import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import kotlin.concurrent.thread
import org.junit.Assert.*
import org.junit.Test

class HealthTest {
    private val owner = HookStats(HookId.ShareHook)
    private fun snapshot(start: Long = 1, seq: Long = 1, scope: Scope = Scope.MAIN) =
        Snapshot(Run(scope, 1, start, scope.ordinal + 10), seq, 100,
            Version(true, 1003, 35, 1234, 102), listOf(owner.read()))

    @Test fun mixedRegistrationAndOriginalFailure() {
        assertEquals("未确认", owner.read().status)
        owner.skip(Skip.DISABLED)
        assertEquals("已关闭", owner.read().status)
        val delayed = { owner.installing(true) {} }
        delayed()
        assertEquals("已安装未触发", owner.read().status)
        val original = IllegalArgumentException("sensitive")
        assertSame(original, runCatching {
            owner.callback(Phase.REPLACE, { original }) { throw original }
        }.exceptionOrNull())
        assertEquals("已触发", owner.read().status)
        assertEquals(0L, owner.read().errors)
        runCatching { owner.installing { owner.installing(true) { error("sensitive") } } }
        assertEquals("部分成功", owner.read().status)
        assertEquals(1, owner.read().failed)
        assertEquals(1L, owner.read().errors)
    }

    @Test fun concurrentAndClearedCallbacks() {
        List(8) { thread { repeat(500) { owner.callback(Phase.BEFORE, { null }) {} } } }.forEach { it.join() }
        assertEquals(4000L, owner.read().calls)
        runCatching { owner.callback(Phase.AFTER, { null }) { owner.reset(); error("old") } }
        assertEquals(0L, owner.read().errors)
        owner.callback(Phase.AFTER, { null }) {}
        assertEquals(1L, owner.read().calls)
    }

    @Test fun boundedSanitizedHistoryAndFailedExport() {
        val sentinel = "account-secret-https://example.invalid"
        owner.failure(IllegalStateException(sentinel), Phase.INSTALL)
        assertEquals("安装失败", owner.read().status)
        repeat(5) { runCatching { owner.callback(Phase.BEFORE, { null }) { throw IOException(sentinel) } } }
        val reading = owner.read()
        assertEquals(6L, reading.errors)
        assertEquals(5, reading.recent.size)
        assertTrue(reading.recent.all { it.kind == Fault.OTHER })
        val h = History().merge(0, snapshot())
        val bytes = Wire.encode(snapshot())
        assertEquals(snapshot(), Wire.decode(bytes))
        for (text in listOf(bytes.decodeToString(), report(h), summary(h.runs))) {
            assertFalse(text.contains(sentinel))
            assertFalse(text.contains("IOException"))
        }
        assertThrows(IOException::class.java) {
            writeReport(h) { object : OutputStream() {
                override fun write(b: Int) = throw IOException()
            } }
        }
        assertThrows(IllegalStateException::class.java) { writeReport(h) { null } }
    }

    @Test fun rejectUnknownOversizedOrCrossScopeData() {
        for (bad in listOf(ByteArray(Wire.LIMIT + 1), Wire.encode(snapshot()) + 0.toByte(),
            Wire.encode(snapshot()).also { it[0] = 2 }, Wire.encode(snapshot(scope = Scope.DOWNLOAD)),
            Wire.encode(snapshot().copy(hooks = listOf(owner.read(), owner.read()))))) {
            assertTrue(runCatching { Wire.decode(bad) }.isFailure)
        }
    }

    @Test fun refreshRequiresMatchingResponsePerProcess() {
        val window = RefreshWindow()
        window.begin(1)
        window.saved(0, snapshot().run)
        assertTrue(window.finish(1).isEmpty())
        window.begin(2)
        window.saved(1, snapshot(scope = Scope.WEB).run)
        window.saved(2, snapshot().run)
        assertEquals(setOf(Scope.MAIN), window.finish(2).keys)
        window.saved(2, snapshot(scope = Scope.WEB).run)
        assertTrue(window.finish(2).isEmpty())
    }

    @Test fun independentRetentionAndLateWrites() {
        val dir = Files.createTempDirectory("health").toFile()
        try {
            val store = HistoryStore(dir)
            listOf(Scope.MAIN, Scope.WEB).map { scope ->
                thread { for (i in 1L..6L) store.update { it.merge(0, snapshot(i, 1, scope)) } }
            }.forEach { it.join() }
            val h = store.update { it.merge(0, snapshot(6, 2)) }
            assertEquals(10, h.runs.size)
            assertTrue(h.runs.all { it.run.startNanos >= 2 })
            assertThrows(IllegalArgumentException::class.java) { h.merge(0, snapshot(6)) }
            assertThrows(IllegalArgumentException::class.java) { h.merge(0, snapshot(1, 3)) }
            val cleared = store.update { History(it.generation + 1, 1, 7) }
            assertTrue(cleared.predatesClear(snapshot(6).run))
            assertThrows(IllegalArgumentException::class.java) { store.update { it.merge(0, snapshot(6, 3)) } }
            assertTrue(HistoryStore(dir).read().runs.isEmpty())
            assertEquals(1, store.update { it.merge(1, snapshot(8)) }.runs.size)
        } finally {
            dir.deleteRecursively()
        }
    }
}
