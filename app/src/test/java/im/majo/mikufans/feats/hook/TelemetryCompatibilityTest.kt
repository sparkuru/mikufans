package im.majo.mikufans.feats.hook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TelemetryCompatibilityTest {
    @Test
    fun hostRequiresExactPackageProcessAndVersion() {
        assertTrue(isSupportedTelemetryHost(TELEMETRY_TARGET_PACKAGE, TELEMETRY_TARGET_PACKAGE, "3.20.4", 8_230_800))
        assertFalse(isSupportedTelemetryHost("tv.danmaku.bili", TELEMETRY_TARGET_PACKAGE, "3.20.4", 8_230_800))
        assertFalse(isSupportedTelemetryHost(TELEMETRY_TARGET_PACKAGE, "$TELEMETRY_TARGET_PACKAGE:download", "3.20.4", 8_230_800))
        assertFalse(isSupportedTelemetryHost(TELEMETRY_TARGET_PACKAGE, TELEMETRY_TARGET_PACKAGE, null, 8_230_800))
        assertFalse(isSupportedTelemetryHost(TELEMETRY_TARGET_PACKAGE, TELEMETRY_TARGET_PACKAGE, "3.20.5", 8_230_800))
        assertFalse(isSupportedTelemetryHost(TELEMETRY_TARGET_PACKAGE, TELEMETRY_TARGET_PACKAGE, "3.20.4", 8_230_801))
    }

    @Test
    fun methodLookupRequiresAnInstanceVoidMethodWithExactParameters() {
        assertNotNull(findTelemetryMethod(Fixture::class.java, "event", String::class.java))
        assertNotNull(findTelemetryMethod(Fixture::class.java, "send", ByteArray::class.java))
        assertNull(findTelemetryMethod(null, "event", String::class.java))
        assertNull(findTelemetryMethod(Fixture::class.java, "missing", String::class.java))
        assertNull(findTelemetryMethod(Fixture::class.java, "event", Int::class.javaPrimitiveType!!))
        assertNull(findTelemetryMethod(Fixture::class.java, "status", String::class.java))
        assertNull(findTelemetryMethod(Fixture::class.java, "staticEvent", String::class.java))
    }

    @Test
    fun suppressionSkipsOnlyEnabledCallsAndPreservesOriginalResult() {
        var calls = 0
        val original = { calls++; "original" }
        assertEquals("original", invokeUnlessTelemetryBlocked(false, original))
        assertNull(invokeUnlessTelemetryBlocked(true, original))
        assertEquals("original", invokeUnlessTelemetryBlocked(false, original))
        assertEquals(2, calls)
    }

    @Test
    fun originalFailurePropagatesWhenSuppressionIsDisabled() {
        val failure = IllegalStateException("original failure")
        try {
            invokeUnlessTelemetryBlocked(false) { throw failure }
            fail("Expected the original failure")
        } catch (caught: IllegalStateException) {
            assertSame(failure, caught)
        }
    }

    @Test
    fun unavailableAndDisabledSettingsKeepOriginalInControl() {
        var value: Boolean? = null
        val setting = RestartScopedBooleanSetting { value }
        var calls = 0
        val original = { calls++; Unit }

        invokeUnlessTelemetryBlocked(setting.isEnabled(), original)
        value = true
        invokeUnlessTelemetryBlocked(setting.isEnabled(), original)
        value = false
        invokeUnlessTelemetryBlocked(setting.isEnabled(), original)
        value = true
        invokeUnlessTelemetryBlocked(setting.isEnabled(), original)

        assertEquals(3, calls)
    }

    @Test
    fun settingsReadExceptionKeepsOriginalInControl() {
        val setting = RestartScopedBooleanSetting { throw IllegalStateException("unavailable") }
        var calls = 0

        invokeUnlessTelemetryBlocked(setting.isEnabled()) { calls++; Unit }

        assertEquals(1, calls)
    }

    private class Fixture {
        @Suppress("UNUSED_PARAMETER")
        private fun event(value: String) = Unit

        @Suppress("UNUSED_PARAMETER")
        private fun send(value: ByteArray) = Unit

        @Suppress("UNUSED_PARAMETER")
        private fun status(value: String): String = value

        companion object {
            @JvmStatic
            @Suppress("UNUSED_PARAMETER")
            fun staticEvent(value: String) = Unit
        }
    }
}
