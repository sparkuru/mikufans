package im.majo.mikufans

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateBlockingSaveTest {
    @Test
    fun `keeps the disabled local value and requires a restart when the remote write fails`() {
        var local = true
        val saved = saveCoordinatedBooleanPreference(
            enabled = false,
            previous = true,
            writeLocal = { local = it; true },
            writeRemote = { value -> value },
        )

        assertEquals(CoordinatedWriteResult.RESTART_REQUIRED, saved)
        assertFalse(local)
    }

    @Test
    fun `keeps the enabled local value and requires a restart when remote settings reject it`() {
        var local = false
        val saved = saveCoordinatedBooleanPreference(
            enabled = true,
            previous = false,
            writeLocal = { local = it; true },
            writeRemote = { value -> !value },
        )

        assertEquals(CoordinatedWriteResult.RESTART_REQUIRED, saved)
        assertTrue(local)
    }

    @Test
    fun `restores the remote value if saving the disabled local value fails`() {
        var remote = true
        var localAttempts = 0
        val saved = saveCoordinatedBooleanPreference(
            enabled = false,
            previous = true,
            writeLocal = { ++localAttempts > 1 },
            writeRemote = { remote = it; true },
        )

        assertEquals(CoordinatedWriteResult.FAILED, saved)
        assertTrue(remote)
    }

    @Test
    fun `persists both values when both writes succeed`() {
        var local = true
        var remote = true
        val saved = saveCoordinatedBooleanPreference(
            enabled = false,
            previous = true,
            writeLocal = { local = it; true },
            writeRemote = { remote = it; true },
        )

        assertEquals(CoordinatedWriteResult.SYNCED, saved)
        assertFalse(local)
        assertFalse(remote)
    }

    @Test
    fun `enables both values when both writes succeed`() {
        var local = false
        var remote = false
        val saved = saveCoordinatedBooleanPreference(
            enabled = true,
            previous = false,
            writeLocal = { local = it; true },
            writeRemote = { remote = it; true },
        )

        assertEquals(CoordinatedWriteResult.SYNCED, saved)
        assertTrue(local)
        assertTrue(remote)
    }

    @Test
    fun `restores a first write that changes memory before reporting failure`() {
        var local = false
        var attempts = 0
        val saved = saveCoordinatedBooleanPreference(
            enabled = true,
            previous = false,
            writeLocal = { value -> local = value; ++attempts > 1 },
            writeRemote = { true },
        )

        assertEquals(CoordinatedWriteResult.FAILED, saved)
        assertFalse(local)
    }

    @Test
    fun `restores both writes when the second changes memory before reporting failure`() {
        var local = true
        var remote = true
        var localAttempts = 0
        val saved = saveCoordinatedBooleanPreference(
            enabled = false,
            previous = true,
            writeLocal = { value -> local = value; ++localAttempts > 1 },
            writeRemote = { remote = it; true },
        )

        assertEquals(CoordinatedWriteResult.FAILED, saved)
        assertTrue(local)
        assertTrue(remote)
    }

    @Test
    fun `retains the enabled local value if remote rollback cannot be confirmed`() {
        var local = false
        var remote = false
        val saved = saveCoordinatedBooleanPreference(
            enabled = true,
            previous = false,
            writeLocal = { local = it; true },
            writeRemote = { value -> if (value) remote = true; false },
        )

        assertEquals(CoordinatedWriteResult.RESTART_REQUIRED, saved)
        assertTrue(local)
        assertTrue(remote)
    }

    @Test
    fun `keeps the disabled local value after restoring a remote write that failed`() {
        var local = true
        var remote = true
        var remoteAttempts = 0
        val saved = saveCoordinatedBooleanPreference(
            enabled = false,
            previous = true,
            writeLocal = { local = it; true },
            writeRemote = { value -> remote = value; ++remoteAttempts > 1 },
        )

        assertEquals(CoordinatedWriteResult.RESTART_REQUIRED, saved)
        assertFalse(local)
        assertTrue(remote)
    }

    @Test
    fun `keeps the disabled local value when a remote write throws after changing state`() {
        var local = true
        var remote = false
        val saved = saveCoordinatedBooleanPreference(
            enabled = false,
            previous = true,
            writeLocal = { local = it; true },
            writeRemote = { value ->
                remote = value
                if (!value) error("remote result unavailable")
                true
            },
        )

        assertEquals(CoordinatedWriteResult.RESTART_REQUIRED, saved)
        assertFalse(local)
        assertTrue(remote)
    }

    @Test
    fun `keeps remote disabled when local rollback cannot be confirmed`() {
        var local = true
        var remote = true
        val saved = saveCoordinatedBooleanPreference(
            enabled = false,
            previous = true,
            writeLocal = { value -> if (!value) local = false; false },
            writeRemote = { remote = it; true },
        )

        assertEquals(CoordinatedWriteResult.FAILED, saved)
        assertFalse(local)
        assertFalse(remote)
    }

    @Test
    fun `each save result maps to one switch behavior`() {
        assertEquals(
            CoordinatedSwitchFeedback.NONE,
            coordinatedSwitchFeedback(CoordinatedWriteResult.SYNCED),
        )
        assertEquals(
            CoordinatedSwitchFeedback.KEEP_WITH_RESTART_NOTICE,
            coordinatedSwitchFeedback(CoordinatedWriteResult.RESTART_REQUIRED),
        )
        assertEquals(
            CoordinatedSwitchFeedback.REVERT_WITH_SYNC_NOTICE,
            coordinatedSwitchFeedback(CoordinatedWriteResult.FAILED),
        )
    }
}
