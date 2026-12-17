package im.majo.mikufans

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import java.util.concurrent.atomic.AtomicBoolean

object ModuleRemotePreferences : XposedServiceHelper.OnServiceListener {
    private const val TAG = "mikufans"

    private val registered = AtomicBoolean(false)
    @Volatile private var appContext: Context? = null
    @Volatile private var service: XposedService? = null

    fun init(context: Context) {
        appContext = context.applicationContext ?: context
        if (registered.compareAndSet(false, true)) {
            XposedServiceHelper.registerListener(this)
        }
    }

    fun attach(context: Context, prefs: SharedPreferences) {
        init(context)
        syncSnapshot(prefs)
    }

    @Synchronized
    override fun onServiceBind(service: XposedService) {
        this.service = service
        appContext?.let { context ->
            syncSnapshot(context.moduleSettingsPreferences())
        }
    }

    @Synchronized
    override fun onServiceDied(service: XposedService) {
        if (this.service === service) this.service = null
    }

    @Synchronized
    fun syncSnapshot(prefs: SharedPreferences) {
        val recovery = appContext?.let(SettingsRecoveryStorage::preferences)
        syncSnapshotCoordinated(
            readLocal = { prefs.all },
            confirmLocal = { values -> commitPreferenceChanges(prefs, values) },
            writeRemote = { values ->
                withRemoteEditor { editor ->
                    editor.clear()
                    values.forEach { (key, value) -> editor.putValue(key, value) }
                }
            },
            isPending = { recovery != null && SettingsRecoveryStorage.notice(recovery) == SettingsRecoveryNotice.PENDING },
            finishRecovery = { recovery != null && SettingsRecoveryStorage.finishRecovery(recovery) },
            clearUnsynced = { recovery != null && SettingsRecoveryStorage.clearUnsynced(recovery) },
        )
    }

    @Synchronized
    internal fun <T> syncSnapshotCoordinated(
        readLocal: () -> T,
        confirmLocal: (T) -> Boolean,
        writeRemote: (T) -> Boolean,
        isPending: () -> Boolean,
        finishRecovery: () -> Boolean,
        clearUnsynced: () -> Unit = {},
    ): Boolean {
        val synced = syncWithPendingRecovery(
            isPending = isPending,
            syncRemote = {
                val local = readLocal()
                // SharedPreferences can change in memory even when an earlier commit failed.
                // Confirm that exact snapshot on disk before it can clear a pending recovery.
                if (isPending() && !confirmLocal(local)) false else writeRemote(local)
            },
            finishRecovery = finishRecovery,
        )
        if (synced) runCatching(clearUnsynced)
        return synced
    }

    @Synchronized
    fun applyOperations(operations: List<PreferenceOperation>): Boolean {
        if (operations.isEmpty()) return true
        return withRemoteEditor { editor ->
            operations.forEach { operation ->
                when (operation) {
                    PreferenceOperation.Clear -> editor.clear()
                    is PreferenceOperation.Remove -> editor.remove(operation.key)
                    is PreferenceOperation.Put -> editor.putValue(operation.key, operation.value)
                }
            }
        }
    }

    @Synchronized
    internal fun <T> writeCoordinated(
        writeLocal: () -> T,
        writeRemote: () -> Boolean,
        onRemoteUnconfirmed: () -> Unit = {},
    ): T {
        val result = writeLocal()
        if (!runCatching(writeRemote).getOrDefault(false)) runCatching(onRemoteUnconfirmed)
        return result
    }

    /** Keeps the settings page notice while a local change is missing from the remote store. */
    @Synchronized
    internal fun markSettingsUnsynced() {
        appContext?.let { SettingsRecoveryStorage.markUnsynced(SettingsRecoveryStorage.preferences(it)) }
    }

    @Synchronized
    internal fun setBlockUpdateEnabled(context: Context, enabled: Boolean): CoordinatedWriteResult = setBooleanPreference(
        context,
        ModuleSettings.KEY_BLOCK_UPDATE_ENABLED,
        ModuleSettings.DEFAULT_BLOCK_UPDATE_ENABLED,
        enabled,
    )

    @Synchronized
    internal fun setPaidEmoticonFixEnabled(context: Context, enabled: Boolean): CoordinatedWriteResult = setBooleanPreference(
        context,
        ModuleSettings.KEY_PAID_EMOTICON_FIX_ENABLED,
        ModuleSettings.DEFAULT_PAID_EMOTICON_FIX_ENABLED,
        enabled,
    )

    @Synchronized
    internal fun setLocalApiEnabled(context: Context, enabled: Boolean): CoordinatedWriteResult =
        setBooleanPreference(context, ModuleSettings.KEY_LOCAL_API_ENABLED, false, enabled)

    @Synchronized
    internal fun setReduceTelemetryEnabled(context: Context, enabled: Boolean): CoordinatedWriteResult = setBooleanPreference(
        context,
        ModuleSettings.KEY_REDUCE_TELEMETRY_ENABLED,
        ModuleSettings.DEFAULT_REDUCE_TELEMETRY_ENABLED,
        enabled,
    )

    @Synchronized
    internal fun restoreSettings(context: Context, values: Map<String, Any>): SettingsRestoreResult {
        val local = context.moduleSettingsPreferences()
        val previousLocal = runCatching { SettingsBackup.replacement(SettingsBackup.snapshot(local)) }
            .getOrElse { return SettingsRestoreResult.ROLLED_BACK }
        val target = SettingsBackup.replacement(values)
        val remote = service?.let { currentService ->
            runCatching { currentService.getRemotePreferences(ModuleSettings.PREFS_NAME) }
                .getOrElse { return SettingsRestoreResult.ROLLED_BACK }
        }
        val previousRemote = remote?.let {
            runCatching { SettingsBackup.replacement(SettingsBackup.snapshot(it)) }
                .getOrElse { return SettingsRestoreResult.ROLLED_BACK }
        }
        val recovery = SettingsRecoveryStorage.preferences(context)
        val result = restoreWithPendingRecovery(
            begin = { SettingsRecoveryStorage.begin(recovery) },
            finishImport = { SettingsRecoveryStorage.finishImport(recovery) },
            restore = {
                restoreCoordinatedSettings(
                    target = target,
                    previousLocal = previousLocal,
                    previousRemote = previousRemote,
                    restartScopedDefaults = SettingsBackup.restartScopedDefaults,
                    writeLocal = { commitPreferenceChanges(local, it) },
                    writeRemote = { changes -> remote != null && commitPreferenceChanges(remote, changes) },
                )
            },
        )
        // A confirmed restore wrote both stores, so an older ordinary-write notice is stale.
        if (result == SettingsRestoreResult.SUCCESS) SettingsRecoveryStorage.clearUnsynced(recovery)
        return result
    }

    private fun commitPreferenceChanges(prefs: SharedPreferences, changes: Map<String, Any?>): Boolean {
        val editor = prefs.edit()
        changes.forEach { (key, value) ->
            when (value) {
                null -> editor.remove(key)
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
                is String -> editor.putString(key, value)
                is Set<*> -> editor.putStringSet(key, value.map { it as String }.toMutableSet())
                else -> throw IllegalArgumentException("Invalid preference value")
            }
        }
        return editor.commit()
    }

    private fun setBooleanPreference(
        context: Context,
        key: String,
        default: Boolean,
        enabled: Boolean,
    ): CoordinatedWriteResult = runCatching {
        val local = context.moduleSettingsPreferences()
        val previous = local.getBoolean(key, default)
        val remote = runCatching { service?.getRemotePreferences(ModuleSettings.PREFS_NAME) }.getOrNull()
        if (remote == null) {
            // Without a remote service the local value is still saved; the host has to
            // restart to read it, so this is not a plain success.
            return@runCatching if (local.edit().putBoolean(key, enabled).commit()) {
                CoordinatedWriteResult.RESTART_REQUIRED
            } else {
                CoordinatedWriteResult.FAILED
            }
        }
        saveCoordinatedBooleanPreference(
            enabled = enabled,
            previous = previous,
            writeLocal = { value ->
                local.edit().putBoolean(key, value).commit()
            },
            writeRemote = { value ->
                remote.edit().putBoolean(key, value).commit()
            },
        )
    }.getOrDefault(CoordinatedWriteResult.FAILED)

    private fun withRemoteEditor(block: (SharedPreferences.Editor) -> Unit): Boolean {
        val currentService = service ?: return false
        return runCatching {
            val editor = currentService.getRemotePreferences(ModuleSettings.PREFS_NAME).edit()
            block(editor)
            editor.commit()
        }.onFailure {
            Log.w(TAG, "sync remote preferences failed: ${it.javaClass.simpleName}")
        }.getOrDefault(false)
    }

    private fun SharedPreferences.Editor.putValue(key: String, value: Any?) {
        when (value) {
            null -> remove(key)
            is Boolean -> putBoolean(key, value)
            is Int -> putInt(key, value)
            is Long -> putLong(key, value)
            is Float -> putFloat(key, value)
            is String -> putString(key, value)
            is Set<*> -> putStringSet(key, value.map { it.toString() }.toSet())
            is List<*> -> putStringSet(key, value.map { it.toString() }.toSet())
            else -> putString(key, value.toString())
        }
    }

    private fun Context.moduleSettingsPreferences(): SharedPreferences =
        getSharedPreferences(ModuleSettings.PREFS_NAME, Context.MODE_PRIVATE)
}

internal fun restoreCoordinatedSettings(
    target: Map<String, Any?>,
    previousLocal: Map<String, Any?>,
    previousRemote: Map<String, Any?>?,
    restartScopedDefaults: Map<String, Boolean>,
    writeLocal: (Map<String, Any?>) -> Boolean,
    writeRemote: (Map<String, Any?>) -> Boolean,
): SettingsRestoreResult {
    fun writeSafely(writer: (Map<String, Any?>) -> Boolean, values: Map<String, Any?>): Boolean =
        values.isEmpty() || runCatching { writer(values) }.getOrDefault(false)

    if (previousRemote == null) {
        if (writeSafely(writeLocal, target)) return SettingsRestoreResult.PENDING_REMOTE
        return if (writeSafely(writeLocal, previousLocal)) SettingsRestoreResult.ROLLED_BACK
        else SettingsRestoreResult.UNCERTAIN
    }

    fun restorePrevious(localMayHaveChanged: Boolean): SettingsRestoreResult {
        if (localMayHaveChanged) {
            val disabled = restartScopedDefaults.keys.associateWith { false }
            if (!writeSafely(writeRemote, disabled)) return SettingsRestoreResult.UNCERTAIN
            if (!writeSafely(writeLocal, previousLocal)) return SettingsRestoreResult.UNCERTAIN
        }
        return if (writeSafely(writeRemote, previousRemote)) SettingsRestoreResult.ROLLED_BACK
        else SettingsRestoreResult.UNCERTAIN
    }

    val disabled = restartScopedDefaults.filter { (key, default) -> (target[key] as? Boolean ?: default).not() }
        .keys.associateWith { false }
    if (!writeSafely(writeRemote, disabled)) return restorePrevious(localMayHaveChanged = false)
    if (!writeSafely(writeLocal, target)) return restorePrevious(localMayHaveChanged = true)
    if (!writeSafely(writeRemote, target)) return restorePrevious(localMayHaveChanged = true)
    return SettingsRestoreResult.SUCCESS
}

internal fun saveCoordinatedBooleanPreference(
    enabled: Boolean,
    previous: Boolean,
    writeLocal: (Boolean) -> Boolean,
    writeRemote: (Boolean) -> Boolean,
): CoordinatedWriteResult {
    fun writeSafely(writer: (Boolean) -> Boolean, value: Boolean): Boolean =
        runCatching { writer(value) }.getOrDefault(false)

    if (enabled) {
        if (!writeSafely(writeLocal, true)) {
            writeSafely(writeLocal, previous)
            return CoordinatedWriteResult.FAILED
        }
        if (writeSafely(writeRemote, true)) return CoordinatedWriteResult.SYNCED
        // The local value is the user's intent and stays saved; a restart applies it.
        // A failed remote write may have taken effect, so still try to confirm the
        // previous remote value before leaving the two stores temporarily different.
        writeSafely(writeRemote, previous)
        return CoordinatedWriteResult.RESTART_REQUIRED
    }
    if (!writeSafely(writeRemote, false)) {
        writeSafely(writeRemote, previous)
        return if (writeSafely(writeLocal, false)) {
            CoordinatedWriteResult.RESTART_REQUIRED
        } else {
            CoordinatedWriteResult.FAILED
        }
    }
    if (writeSafely(writeLocal, false)) return CoordinatedWriteResult.SYNCED
    if (writeSafely(writeLocal, previous)) writeSafely(writeRemote, previous)
    return CoordinatedWriteResult.FAILED
}

/**
 * Outcome of a setting that has to be written both locally and into the host's
 * framework-provided remote preferences.
 *
 * [RESTART_REQUIRED] means the local value is saved but the host's running process
 * cannot see it until it restarts; [FAILED] means even the local write could not be
 * confirmed and the switch has to be reverted.
 */
internal enum class CoordinatedWriteResult {
    SYNCED,
    RESTART_REQUIRED,
    FAILED,
}

sealed interface PreferenceOperation {
    data object Clear : PreferenceOperation
    data class Remove(val key: String) : PreferenceOperation
    data class Put(val key: String, val value: Any?) : PreferenceOperation
}
