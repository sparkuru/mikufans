package im.majo.mikufans

import android.content.Context
import android.content.SharedPreferences

internal enum class SettingsRecoveryNotice { NONE, PENDING, UNSYNCED, REVIEW }

/**
 * Import recovery is the most urgent notice. An ordinary write that never reached the
 * remote store yields to it but is still shown before the post-recovery review.
 */
internal fun recoveryNotice(pending: Boolean, unsynced: Boolean, review: Boolean): SettingsRecoveryNotice =
    when {
        pending -> SettingsRecoveryNotice.PENDING
        unsynced -> SettingsRecoveryNotice.UNSYNCED
        review -> SettingsRecoveryNotice.REVIEW
        else -> SettingsRecoveryNotice.NONE
    }

internal object SettingsRecoveryStorage {
    private const val PREFERENCES_NAME = "settings_restore_recovery"
    private const val KEY_PENDING = "pending_sync"
    private const val KEY_UNSYNCED = "unsynced_settings"
    private const val KEY_REVIEW = "review_settings"

    fun preferences(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    fun notice(preferences: SharedPreferences): SettingsRecoveryNotice = runCatching {
        recoveryNotice(
            pending = preferences.getBoolean(KEY_PENDING, false),
            unsynced = preferences.getBoolean(KEY_UNSYNCED, false),
            review = preferences.getBoolean(KEY_REVIEW, false),
        )
    }.getOrDefault(SettingsRecoveryNotice.PENDING)

    /** Records that a local settings change may not have reached the remote store. */
    fun markUnsynced(preferences: SharedPreferences): Boolean = runCatching {
        if (preferences.getBoolean(KEY_UNSYNCED, false)) {
            true
        } else {
            preferences.edit().putBoolean(KEY_UNSYNCED, true).commit()
        }
    }.getOrDefault(false)

    /** Clears the notice only after a complete local snapshot reached the remote store. */
    fun clearUnsynced(preferences: SharedPreferences): Boolean = runCatching {
        if (!preferences.getBoolean(KEY_UNSYNCED, false)) {
            true
        } else {
            preferences.edit().remove(KEY_UNSYNCED).commit()
        }
    }.getOrDefault(false)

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
