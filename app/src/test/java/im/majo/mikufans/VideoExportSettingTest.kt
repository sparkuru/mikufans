package im.majo.mikufans

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoExportSettingTest {
    @Test
    fun `video export is enabled by default`() {
        assertTrue(ModuleSettings.isVideoExportEnabled(FakePreferences()))
    }

    @Test
    fun `an explicit false disables the export entry`() {
        val prefs = FakePreferences(mutableMapOf(ModuleSettings.KEY_VIDEO_EXPORT_ENABLED to false))

        assertFalse(ModuleSettings.isVideoExportEnabled(prefs))
    }

    @Test
    fun `the switch is part of settings backup and needs a host restart`() {
        assertTrue(ModuleSettings.KEY_VIDEO_EXPORT_ENABLED in SettingsBackup.allowedKeys)
        assertEquals(
            ModuleSettings.DEFAULT_VIDEO_EXPORT_ENABLED,
            SettingsBackup.restartScopedDefaults[ModuleSettings.KEY_VIDEO_EXPORT_ENABLED],
        )
    }

    /** Only boolean reads are used by the accessors under test. */
    private class FakePreferences(
        private val values: MutableMap<String, Any?> = mutableMapOf(),
    ) : SharedPreferences {
        override fun getAll(): MutableMap<String, *> = values

        override fun getString(key: String?, defValue: String?): String? = values[key] as? String ?: defValue

        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            @Suppress("UNCHECKED_CAST")
            (values[key] as? Set<String>)?.toMutableSet() ?: defValues

        override fun getInt(key: String?, defValue: Int): Int = values[key] as? Int ?: defValue

        override fun getLong(key: String?, defValue: Long): Long = values[key] as? Long ?: defValue

        override fun getFloat(key: String?, defValue: Float): Float = values[key] as? Float ?: defValue

        override fun getBoolean(key: String?, defValue: Boolean): Boolean = values[key] as? Boolean ?: defValue

        override fun contains(key: String?): Boolean = values.containsKey(key)

        override fun edit(): SharedPreferences.Editor = throw UnsupportedOperationException("read-only test preferences")

        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit

        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit
    }
}
