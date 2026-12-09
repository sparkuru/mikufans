package im.majo.mikufans

import android.content.Context
import android.content.SharedPreferences

internal enum class SettingsRecoveryNotice { NONE, PENDING, REVIEW }

internal object SettingsRecoveryStorage {
    private const val PREFERENCES_NAME = "settings_restore_recovery"
    private const val KEY_PENDING = "pending_sync"
    private const val KEY_REVIEW = "review_settings"

    fun preferences(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    fun notice(preferences: SharedPreferences): SettingsRecoveryNotice = runCatching {
        when {
            preferences.getBoolean(KEY_PENDING, false) -> SettingsRecoveryNotice.PENDING
            preferences.getBoolean(KEY_REVIEW, false) -> SettingsRecoveryNotice.REVIEW
            else -> SettingsRecoveryNotice.NONE
        }
    }.getOrDefault(SettingsRecoveryNotice.PENDING)

    fun begin(preferences: SharedPreferences): Boolean =
        preferences.edit().putBoolean(KEY_PENDING, true).commit()

    fun finishImport(preferences: SharedPreferences): Boolean = finish(preferences, review = false)

    fun finishRecovery(preferences: SharedPreferences): Boolean = finish(preferences, review = true)

    fun acknowledgeReview(preferences: SharedPreferences) {
        preferences.edit().remove(KEY_REVIEW).apply()
    }

    private fun finish(preferences: SharedPreferences, review: Boolean): Boolean {
        val saved = runCatching {
            val editor = preferences.edit().remove(KEY_PENDING)
            if (review) editor.putBoolean(KEY_REVIEW, true)
            editor.commit()
        }.getOrDefault(false)
        if (!saved) runCatching { preferences.edit().putBoolean(KEY_PENDING, true).commit() }
        return saved
    }
}

/** A restore must not change either settings store until its recovery marker is durable. */
internal fun restoreWithPendingRecovery(
    begin: () -> Boolean,
    finishImport: () -> Boolean,
    restore: () -> SettingsRestoreResult,
): SettingsRestoreResult {
    if (!runCatching(begin).getOrDefault(false)) return SettingsRestoreResult.ROLLED_BACK
    val result = runCatching(restore).getOrDefault(SettingsRestoreResult.UNCERTAIN)
    if (result == SettingsRestoreResult.SUCCESS && !runCatching(finishImport).getOrDefault(false)) {
        return SettingsRestoreResult.UNCERTAIN
    }
    return result
}

/** Call under the same lock that protects local and remote settings writes. */
internal fun syncWithPendingRecovery(
    isPending: () -> Boolean,
    syncRemote: () -> Boolean,
    finishRecovery: () -> Boolean,
): Boolean {
    val synced = runCatching(syncRemote).getOrDefault(false)
    if (synced && runCatching(isPending).getOrDefault(false)) runCatching(finishRecovery)
    return synced
}
