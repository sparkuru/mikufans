package im.majo.mikufans

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentCopySettingTest {
    @Test
    fun `content copy is disabled by default`() {
        assertFalse(ModuleSettings.isContentCopyEnabled(FakePreferences()))
    }

    @Test
    fun `legacy body copy switches still enable the unified switch`() {
        assertTrue(ModuleSettings.isContentCopyEnabled(legacy(disable = true, enhance = true)))
        assertTrue(ModuleSettings.isContentCopyEnabled(legacy(disable = true, enhance = false)))
        assertTrue(ModuleSettings.isContentCopyEnabled(legacy(disable = false, enhance = true)))
        assertFalse(ModuleSettings.isContentCopyEnabled(legacy(disable = false, enhance = false)))
    }

    @Test
    fun `an explicit unified value wins over legacy values`() {
        val off = legacy(disable = true, enhance = true)
            .apply { put(ModuleSettings.KEY_CONTENT_COPY_ENABLED, false) }
        assertFalse(ModuleSettings.isContentCopyEnabled(off))

        val on = legacy(disable = false, enhance = false)
            .apply { put(ModuleSettings.KEY_CONTENT_COPY_ENABLED, true) }
        assertTrue(ModuleSettings.isContentCopyEnabled(on))
    }

    @Test
    fun `migration persists the legacy value once and later legacy edits are ignored`() {
        val prefs = legacy(disable = true, enhance = false)

        assertTrue(ModuleSettings.migrateContentCopySetting(prefs))
        assertTrue(prefs.getBoolean(ModuleSettings.KEY_CONTENT_COPY_ENABLED, false))
        assertFalse(ModuleSettings.migrateContentCopySetting(prefs))

        prefs.put(ModuleSettings.KEY_CONTENT_COPY_ENABLED, false)
        prefs.put(ModuleSettings.KEY_ENHANCE_LONG_PRESS_COPY_ENABLED, true)
        assertFalse(ModuleSettings.isContentCopyEnabled(prefs))
    }

    @Test
    fun `migration preserves an explicit unified value`() {
        val prefs = legacy(disable = true, enhance = true)
            .apply { put(ModuleSettings.KEY_CONTENT_COPY_ENABLED, false) }

        assertFalse(ModuleSettings.migrateContentCopySetting(prefs))
        assertFalse(ModuleSettings.isContentCopyEnabled(prefs))
    }

    @Test
    fun `migration does nothing without a legacy value`() {
        assertFalse(ModuleSettings.migrateContentCopySetting(FakePreferences()))
    }

    @Test
    fun `unified and legacy copy keys stay in the settings backup`() {
        assertTrue(ModuleSettings.KEY_CONTENT_COPY_ENABLED in SettingsBackup.allowedKeys)
        assertTrue(ModuleSettings.KEY_DISABLE_LONG_PRESS_COPY_ENABLED in SettingsBackup.allowedKeys)
        assertTrue(ModuleSettings.KEY_ENHANCE_LONG_PRESS_COPY_ENABLED in SettingsBackup.allowedKeys)
    }

    @Test
    fun `backup restore writes the unified copy value to local and remote`() {
        val unified = ModuleSettings.KEY_CONTENT_COPY_ENABLED
        val local = mutableMapOf<String, Any?>(unified to true)
        val remote = mutableMapOf<String, Any?>(unified to true)

        val result = restoreCoordinatedSettings(
            target = mapOf(unified to false),
            previousLocal = local.toMap(),
            previousRemote = remote.toMap(),
            restartScopedDefaults = emptyMap(),
            writeLocal = { changes -> applyChanges(local, changes); true },
            writeRemote = { changes -> applyChanges(remote, changes); true },
        )

        assertEquals(SettingsRestoreResult.SUCCESS, result)
        assertEquals(false, local[unified])
        assertEquals(false, remote[unified])
    }

    private fun applyChanges(store: MutableMap<String, Any?>, changes: Map<String, Any?>) {
        changes.forEach { (key, value) ->
            if (value == null) store.remove(key) else store[key] = value
        }
    }

    private fun legacy(disable: Boolean, enhance: Boolean): FakePreferences = FakePreferences(
        mutableMapOf(
            ModuleSettings.KEY_DISABLE_LONG_PRESS_COPY_ENABLED to disable,
            ModuleSettings.KEY_ENHANCE_LONG_PRESS_COPY_ENABLED to enhance,
        ),
    )

    private class FakePreferences(
        private val values: MutableMap<String, Any?> = mutableMapOf(),
    ) : SharedPreferences {
        fun put(key: String, value: Any?) {
            values[key] = value
        }

        override fun getAll(): MutableMap<String, *> = values.toMutableMap()

        override fun getString(key: String?, defValue: String?): String? = values[key] as? String ?: defValue

        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            @Suppress("UNCHECKED_CAST")
            (values[key] as? Set<String>)?.toMutableSet() ?: defValues

        override fun getInt(key: String?, defValue: Int): Int = values[key] as? Int ?: defValue

        override fun getLong(key: String?, defValue: Long): Long = values[key] as? Long ?: defValue

        override fun getFloat(key: String?, defValue: Float): Float = values[key] as? Float ?: defValue

        override fun getBoolean(key: String?, defValue: Boolean): Boolean = values[key] as? Boolean ?: defValue

        override fun contains(key: String?): Boolean = values.containsKey(key)

        override fun edit(): SharedPreferences.Editor = Editor()

        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit

        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit

        private inner class Editor : SharedPreferences.Editor {
            private val changes = mutableMapOf<String, Any?>()
            private var clearRequested = false

            override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply {
                if (key != null) changes[key] = value
            }

            override fun putStringSet(
                key: String?,
                values: MutableSet<String>?,
            ): SharedPreferences.Editor = apply {
                if (key != null) changes[key] = values?.toSet()
            }

            override fun putInt(key: String?, value: Int): SharedPreferences.Editor = apply {
                if (key != null) changes[key] = value
            }

            override fun putLong(key: String?, value: Long): SharedPreferences.Editor = apply {
                if (key != null) changes[key] = value
            }

            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = apply {
                if (key != null) changes[key] = value
            }

            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = apply {
                if (key != null) changes[key] = value
            }

            override fun remove(key: String?): SharedPreferences.Editor = apply {
                if (key != null) changes[key] = null
            }

            override fun clear(): SharedPreferences.Editor = apply {
                clearRequested = true
            }

            override fun commit(): Boolean {
                apply()
                return true
            }

            override fun apply() {
                if (clearRequested) values.clear()
                changes.forEach { (key, value) ->
                    if (value == null) values.remove(key) else values[key] = value
                }
                changes.clear()
                clearRequested = false
            }
        }
    }
}
