package im.majo.mikufans.feats.hook

import im.majo.mikufans.readAvailableBoolean
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Modifier

class UpdateBlockingPreferenceTest {
    @Test
    fun `a stale remote value does not override a confirmed disabled setting in the same instance`() {
        var providerValue: Boolean? = true
        val readSources = { readAvailableBoolean(provider = { providerValue }, remote = { true }) }
        val preference = RestartScopedBooleanSetting(readSources)

        assertTrue(preference.isEnabled())
        providerValue = false
        assertFalse(preference.isEnabled())
        providerValue = null
        assertFalse(preference.isEnabled())
        assertTrue(RestartScopedBooleanSetting(readSources).isEnabled())
    }

    @Test
    fun `fails open when settings cannot be read and retries later`() {
        var sourceAvailable = false
        val preference = RestartScopedBooleanSetting {
            if (sourceAvailable) true else error("settings unavailable")
        }

        assertFalse(preference.isEnabled())
        sourceAvailable = true
        assertTrue(preference.isEnabled())
    }

    @Test
    fun `unavailable recovery preference leaves the original path enabled and can recover`() {
        var savedValue: Boolean? = null
        val preference = RestartScopedBooleanSetting { savedValue }

        assertFalse(preference.isEnabled())
        savedValue = true
        assertTrue(preference.isEnabled())
        savedValue = false
        assertFalse(preference.isEnabled())
        savedValue = true
        assertFalse(preference.isEnabled())
    }

    @Test
    fun `accepts only a matching void instance update method`() {
        val type = UpdateMethods::class.java

        assertNotNull(findVoidInstanceMethod(type, "valid", String::class.java))
        assertNull(findVoidInstanceMethod(type, "missing", String::class.java))
        assertNull(findVoidInstanceMethod(type, "valid", Int::class.javaPrimitiveType!!))
        assertNull(findVoidInstanceMethod(type, "returnsValue", String::class.java))
        assertNull(findVoidInstanceMethod(type, "staticMethod", String::class.java))
    }

    @Test
    fun `recovery entry is a private no-argument void instance method`() {
        val method = findVoidInstanceMethod(RecoveryProvider::class.java, "startUpdate")

        assertNotNull(method)
        assertTrue(Modifier.isPrivate(method!!.modifiers))
        assertNull(findVoidInstanceMethod(RecoveryProviderWithArgument::class.java, "startUpdate"))
        assertNull(findVoidInstanceMethod(RecoveryProviderReturningValue::class.java, "startUpdate"))
        assertNull(findVoidInstanceMethod(RecoveryProviderWithStaticMethod::class.java, "startUpdate"))
        assertNull(findVoidInstanceMethod(RecoveryProvider::class.java, "unknown"))
    }

    private class UpdateMethods {
        fun valid(value: String) = Unit
        fun returnsValue(value: String) = value

        companion object {
            @JvmStatic fun staticMethod(value: String) = Unit
        }
    }

    private class RecoveryProvider {
        private fun startUpdate() = Unit
    }

    private class RecoveryProviderWithArgument {
        private fun startUpdate(value: String) = Unit
    }

    private class RecoveryProviderReturningValue {
        private fun startUpdate() = true
    }

    private class RecoveryProviderWithStaticMethod {
        companion object {
            @JvmStatic fun startUpdate() = Unit
        }
    }
}
