package im.majo.mikufans

import android.content.Context
import android.content.SharedPreferences
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

internal object SettingsBackupRegressionCases {
    fun cases(context: Context): List<Pair<String, () -> Unit>> = listOf(
        "settings backup round trip excludes credentials and cache" to { roundTrip(context) },
        "settings backup rejects malformed and incompatible files" to ::rejectMalformed,
        "settings backup validates types and numeric ranges" to ::rejectInvalidValues,
        "settings backup rejects duplicate keys and invalid copy combination" to ::rejectDuplicatesAndInvariants,
        "settings backup restores legacy categories and preserves unrelated keys" to { restoreLegacy(context) },
        "settings backup rejects oversized content" to ::rejectOversized,
        "settings recovery pending and review notices update listeners" to { recoveryNoticeUpdates(context) },
        "settings recovery retains pending marker when status commit fails" to { recoveryMarkerFailure(context) },
    )

    private fun roundTrip(context: Context) = withPreferences(context) { prefs ->
        check(
            prefs.edit()
                .putBoolean(ModuleSettings.KEY_PURIFY_SHARE_ENABLED, true)
                .putBoolean(ModuleSettings.KEY_DISABLE_LONG_PRESS_COPY_ENABLED, true)
                .putBoolean(ModuleSettings.KEY_ENHANCE_LONG_PRESS_COPY_ENABLED, true)
                .putInt(ModuleSettings.KEY_CUSTOM_DOWNLOAD_CONCURRENCY, 7)
                .putStringSet(ModuleSettings.KEY_HIDDEN_BOTTOM_BAR_ITEMS, mutableSetOf("one", "two"))
                .putString(ModuleSettings.KEY_LAST_ACCESS_KEY, "test-secret-marker")
                .putString(ModuleSettings.KEY_RUNTIME_HOST_PACKAGE, "test-runtime-marker")
                .putStringSet(ModuleSettings.KEY_KNOWN_BOTTOM_BAR_ITEMS, mutableSetOf("test-cache-marker"))
                .commit(),
        )
        val encoded = SettingsBackup.encode(prefs)
        val decoded = SettingsBackup.decode(encoded).values
        check(!encoded.contains("test-secret-marker"))
        check(!encoded.contains("test-runtime-marker"))
        check(!encoded.contains("test-cache-marker"))
        check(ModuleSettings.KEY_LAST_ACCESS_KEY !in decoded)
        check(ModuleSettings.KEY_RUNTIME_HOST_PACKAGE !in decoded)
        check(ModuleSettings.KEY_KNOWN_BOTTOM_BAR_ITEMS !in decoded)
        check(decoded[ModuleSettings.KEY_PURIFY_SHARE_ENABLED] == true)
        check(decoded[ModuleSettings.KEY_CUSTOM_DOWNLOAD_CONCURRENCY] == 7)
        check(decoded[ModuleSettings.KEY_HIDDEN_BOTTOM_BAR_ITEMS] == setOf("one", "two"))
        check(SettingsBackup.encode(prefs) == encoded)
    }

    private fun rejectMalformed() {
        listOf(
            "",
            "{",
            "[]",
            """{"format":"other","version":1,"settings":{}}""",
            """{"format":"mikufans-settings","version":2,"settings":{}}""",
            """{"format":"mikufans-settings","settings":{}}""",
            """{"format":"mikufans-settings","version":1,"settings":{},"unknown":true}""",
            """{"format":"mikufans-settings","version":1,"settings":{}} trailing""",
            json("\"${ModuleSettings.KEY_LAST_ACCESS_KEY}\":\"test-secret\""),
            json("\"unknown_setting\":true"),
        ).forEach { check(runCatching { SettingsBackup.decode(it) }.isFailure) }
    }

    private fun rejectInvalidValues() {
        val concurrency = ModuleSettings.KEY_CUSTOM_DOWNLOAD_CONCURRENCY
        val share = ModuleSettings.KEY_PURIFY_SHARE_ENABLED
        val mode = ModuleSettings.KEY_SKIP_VIDEO_AD_MODE_PREFIX + "intro"
        val hidden = ModuleSettings.KEY_HIDDEN_BOTTOM_BAR_ITEMS
        listOf(
            "\"$concurrency\":0",
            "\"$concurrency\":13",
            "\"$concurrency\":2.0",
            "\"$concurrency\":\"2\"",
            "\"$share\":1",
            "\"$mode\":4",
            "\"${ModuleSettings.KEY_SKIP_VIDEO_AD_MODE_PREFIX}unknown\":1",
            "\"$hidden\":[\"valid\",1]",
            "\"$hidden\":[\"duplicate\",\"duplicate\"]",
            "\"$hidden\":[\"bad\\u0000value\"]",
            "\"$hidden\":[\"bad\\uD800value\"]",
        ).forEach { check(runCatching { SettingsBackup.decode(json(it)) }.isFailure) }
    }

    private fun rejectDuplicatesAndInvariants() {
        val share = ModuleSettings.KEY_PURIFY_SHARE_ENABLED
        val enhance = ModuleSettings.KEY_ENHANCE_LONG_PRESS_COPY_ENABLED
        val base = ModuleSettings.KEY_DISABLE_LONG_PRESS_COPY_ENABLED
        listOf(
            json("\"$share\":true,\"$share\":false"),
            json("\"$enhance\":true"),
            json("\"$base\":false,\"$enhance\":true"),
            """{"format":"mikufans-settings","format":"mikufans-settings","version":1,"settings":{}}""",
        ).forEach { check(runCatching { SettingsBackup.decode(it) }.isFailure) }
    }

    private fun restoreLegacy(context: Context) = withPreferences(context) { source ->
        val modeKey = ModuleSettings.KEY_SKIP_VIDEO_AD_MODE_PREFIX + "intro"
        check(source.edit().putStringSet(ModuleSettings.KEY_SKIP_VIDEO_AD_CATEGORIES, mutableSetOf("intro")).commit())
        val backup = SettingsBackup.decode(SettingsBackup.encode(source))
        withPreferences(context) { destination ->
            check(
                destination.edit()
                    .putInt(modeKey, SkipVideoAdMode.IGNORE.value)
                    .putString(ModuleSettings.KEY_LAST_ACCESS_KEY, "existing-secret")
                    .putString(ModuleSettings.KEY_RUNTIME_HOST_PACKAGE, "existing-runtime")
                    .commit(),
            )
            val editor = destination.edit()
            SettingsBackup.replacement(backup.values).forEach { (key, value) ->
                when (value) {
                    null -> editor.remove(key)
                    is Boolean -> editor.putBoolean(key, value)
                    is Int -> editor.putInt(key, value)
                    is Set<*> -> editor.putStringSet(key, value.map { it as String }.toMutableSet())
                    else -> error("unexpected fixture value")
                }
            }
            check(editor.commit())
            check(!destination.contains(modeKey))
            check(ModuleSettings.getSkipVideoAdMode(destination, "intro") == SkipVideoAdMode.AUTO_SKIP)
            check(destination.getString(ModuleSettings.KEY_LAST_ACCESS_KEY, null) == "existing-secret")
            check(destination.getString(ModuleSettings.KEY_RUNTIME_HOST_PACKAGE, null) == "existing-runtime")
        }
    }

    private fun rejectOversized() {
        check(runCatching { SettingsBackup.decode(" ".repeat(SettingsBackup.MAX_BYTES + 1)) }.isFailure)
    }

    private fun recoveryNoticeUpdates(context: Context) = withPreferences(context) { prefs ->
        val pendingNotified = CountDownLatch(1)
        val reviewNotified = CountDownLatch(1)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { changed, _ ->
            when (SettingsRecoveryStorage.notice(changed)) {
                SettingsRecoveryNotice.PENDING -> pendingNotified.countDown()
                SettingsRecoveryNotice.REVIEW -> reviewNotified.countDown()
                SettingsRecoveryNotice.UNSYNCED, SettingsRecoveryNotice.NONE -> Unit
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        try {
            check(SettingsRecoveryStorage.notice(prefs) == SettingsRecoveryNotice.NONE)
            check(SettingsRecoveryStorage.begin(prefs))
            check(pendingNotified.await(5, TimeUnit.SECONDS))
            check(SettingsRecoveryStorage.notice(prefs) == SettingsRecoveryNotice.PENDING)
            check(SettingsRecoveryStorage.finishRecovery(prefs))
            check(reviewNotified.await(5, TimeUnit.SECONDS))
            check(SettingsRecoveryStorage.notice(prefs) == SettingsRecoveryNotice.REVIEW)
            check(prefs.all.values.all { it is Boolean })
            SettingsRecoveryStorage.acknowledgeReview(prefs)
            check(SettingsRecoveryStorage.notice(prefs) == SettingsRecoveryNotice.NONE)
        } finally {
            prefs.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }

    private fun recoveryMarkerFailure(context: Context) = withPreferences(context) { prefs ->
        check(SettingsRecoveryStorage.begin(prefs))
        val failed = object : SharedPreferences by prefs {
            override fun edit(): SharedPreferences.Editor {
                val delegate = prefs.edit()
                return object : SharedPreferences.Editor by delegate {
                    override fun remove(key: String?): SharedPreferences.Editor {
                        delegate.remove(key)
                        return this
                    }

                    override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor {
                        delegate.putBoolean(key, value)
                        return this
                    }

                    override fun commit(): Boolean {
                        delegate.commit()
                        return false
                    }
                }
            }
        }
        check(!SettingsRecoveryStorage.finishRecovery(failed))
        check(SettingsRecoveryStorage.notice(prefs) == SettingsRecoveryNotice.PENDING)
    }

    private fun json(settings: String): String =
        """{"format":"mikufans-settings","version":1,"settings":{$settings}}"""

    private inline fun withPreferences(context: Context, block: (SharedPreferences) -> Unit) {
        val name = "settings_backup_test_${System.nanoTime()}"
        val file = File(context.dataDir, "shared_prefs/$name.xml")
        val backupFile = File(file.path + ".bak")
        check(!file.exists() && !backupFile.exists())
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            block(prefs)
        } finally {
            // commit waits for earlier apply writes before the test-owned files are removed.
            val drained = prefs.edit().clear().commit()
            val deleted = context.deleteSharedPreferences(name)
            check(drained && deleted && !file.exists() && !backupFile.exists())
        }
    }
}
