package im.majo.mikufans

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SettingsBackupRestoreTest {
    private val defaults = mapOf("update" to true, "emoji" to false, "telemetry" to false)
    private val previous = mapOf<String, Any?>("update" to false, "emoji" to true, "telemetry" to true, "other" to 1)
    private val target = mapOf<String, Any?>("update" to true, "emoji" to false, "telemetry" to false, "other" to 2)

    @Test
    fun `disables remote first and enables local first for a mixed batch`() {
        val local = previous.toMutableMap()
        val remote = previous.toMutableMap()
        val events = mutableListOf<Pair<String, Map<String, Any?>>>()
        val result = coordinate(local, remote, events)

        assertEquals(SettingsRestoreResult.SUCCESS, result)
        assertEquals(target, local)
        assertEquals(target, remote)
        assertEquals(listOf("remote", "local", "remote"), events.map { it.first })
        assertEquals(mapOf("emoji" to false, "telemetry" to false), events[0].second)
        assertEquals(target, events[1].second)
        assertEquals(target, events[2].second)
    }

    @Test
    fun `absent restart settings use their respective defaults for ordering`() {
        val requested = mapOf<String, Any?>("update" to null, "emoji" to null, "telemetry" to null)
        val events = mutableListOf<Pair<String, Map<String, Any?>>>()
        val result = restoreCoordinatedSettings(
            requested, previous, previous, defaults,
            writeLocal = { events += "local" to it; true },
            writeRemote = { events += "remote" to it; true },
        )

        assertEquals(SettingsRestoreResult.SUCCESS, result)
        assertEquals(mapOf("emoji" to false, "telemetry" to false), events[0].second)
        assertFalse(events[0].second.containsKey("update"))
    }

    @Test
    fun `failed first remote write compensates without changing local`() {
        val local = previous.toMutableMap()
        val remote = previous.toMutableMap()
        var remoteWrites = 0
        var localWrites = 0
        val result = restoreCoordinatedSettings(
            target, previous, previous, defaults,
            writeLocal = { changes -> localWrites++; apply(local, changes); true },
            writeRemote = { changes -> apply(remote, changes); ++remoteWrites > 1 },
        )

        assertEquals(SettingsRestoreResult.ROLLED_BACK, result)
        assertEquals(previous, local)
        assertEquals(previous, remote)
        assertEquals(0, localWrites)
    }

    @Test
    fun `failed local write is compensated after disabling remote`() {
        val local = previous.toMutableMap()
        val remote = previous.toMutableMap()
        val events = mutableListOf<String>()
        var localWrites = 0
        val result = restoreCoordinatedSettings(
            target, previous, previous, defaults,
            writeLocal = { changes -> events += "local"; apply(local, changes); ++localWrites > 1 },
            writeRemote = { changes -> events += "remote"; apply(remote, changes); true },
        )

        assertEquals(SettingsRestoreResult.ROLLED_BACK, result)
        assertEquals(previous, local)
        assertEquals(previous, remote)
        assertEquals(listOf("remote", "local", "remote", "local", "remote"), events)
    }

    @Test
    fun `failed final remote write including a thrown error restores both snapshots`() {
        val local = previous.toMutableMap()
        val remote = previous.toMutableMap()
        var remoteWrites = 0
        val result = restoreCoordinatedSettings(
            target, previous, previous, defaults,
            writeLocal = { changes -> apply(local, changes); true },
            writeRemote = { changes ->
                apply(remote, changes)
                if (++remoteWrites == 2) error("controlled failure after write")
                true
            },
        )

        assertEquals(SettingsRestoreResult.ROLLED_BACK, result)
        assertEquals(previous, local)
        assertEquals(previous, remote)
    }

    @Test
    fun `failed compensation reports uncertainty and does not reenable remote`() {
        val local = previous.toMutableMap()
        val remote = previous.toMutableMap()
        var localWrites = 0
        val result = restoreCoordinatedSettings(
            target, previous, previous, defaults,
            writeLocal = { changes -> apply(local, changes); ++localWrites > 2 },
            writeRemote = { changes -> apply(remote, changes); true },
        )

        assertEquals(SettingsRestoreResult.UNCERTAIN, result)
        assertEquals(false, remote["update"])
        assertEquals(false, remote["emoji"])
        assertEquals(false, remote["telemetry"])
        assertEquals(2, localWrites)
    }

    @Test
    fun `unavailable remote saves locally and accurately reports pending`() {
        val local = previous.toMutableMap()
        val result = restoreCoordinatedSettings(
            target, previous, null, defaults,
            writeLocal = { changes -> apply(local, changes); true },
            writeRemote = { error("remote must not be called") },
        )

        assertEquals(SettingsRestoreResult.PENDING_REMOTE, result)
        assertEquals(target, local)
    }

    @Test
    fun `failed local-only write restores previous state or reports uncertainty`() {
        val local = previous.toMutableMap()
        var writes = 0
        val result = restoreCoordinatedSettings(
            target, previous, null, defaults,
            writeLocal = { changes -> apply(local, changes); ++writes > 1 },
            writeRemote = { error("remote must not be called") },
        )
        assertEquals(SettingsRestoreResult.ROLLED_BACK, result)
        assertEquals(previous, local)

        val uncertain = restoreCoordinatedSettings(
            target, previous, null, defaults,
            writeLocal = { false },
            writeRemote = { error("remote must not be called") },
        )
        assertEquals(SettingsRestoreResult.UNCERTAIN, uncertain)
    }

    private fun coordinate(
        local: MutableMap<String, Any?>,
        remote: MutableMap<String, Any?>,
        events: MutableList<Pair<String, Map<String, Any?>>>,
    ): SettingsRestoreResult = restoreCoordinatedSettings(
        target, previous, previous, defaults,
        writeLocal = { changes -> events += "local" to changes; apply(local, changes); true },
        writeRemote = { changes -> events += "remote" to changes; apply(remote, changes); true },
    )

    private fun apply(store: MutableMap<String, Any?>, changes: Map<String, Any?>) {
        changes.forEach { (key, value) ->
            if (value == null) store.remove(key) else store[key] = value
        }
    }
}
