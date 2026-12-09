package im.majo.mikufans

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.lang.ref.WeakReference
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

internal class SettingsBackupController(context: Context) {
    internal enum class Picker { EXPORT, IMPORT }
    internal enum class Work { EXPORT, READ_IMPORT, RESTORE }

    internal sealed interface State {
        data object Idle : State
        data class Picking(val picker: Picker) : State
        data class Working(val work: Work) : State
        data class ConfirmImport(val backup: SettingsBackupData) : State
        data class Finished(
            val message: Int,
            val refreshSettings: Boolean = false,
            val sideEffectsFailed: Boolean = false,
        ) : State
    }

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var owner: WeakReference<SettingsActivity>? = null
    private var state: State = State.Idle
    private var currentOperation: BackupOperation? = null

    fun attach(activity: SettingsActivity) {
        owner = WeakReference(activity)
        activity.onBackupStateChanged(state)
    }

    fun detach(activity: SettingsActivity) {
        if (owner?.get() === activity) owner = null
    }

    fun beginPicking(picker: Picker): Boolean {
        if (state != State.Idle) return false
        update(State.Picking(picker))
        return true
    }

    fun cancelPicking() {
        if (state is State.Picking) update(State.Idle)
    }

    fun pickingFailed() {
        if (state is State.Picking) update(State.Finished(R.string.settings_backup_picker_failed))
    }

    fun selectionFailed(picker: Picker) {
        if (acceptResult(picker)) update(State.Finished(R.string.settings_backup_selection_failed))
    }

    fun currentWork(): Work? = (state as? State.Working)?.work

    fun cancelFileOperation(): Boolean {
        val work = currentWork() ?: return false
        if (work == Work.RESTORE) return false
        val operation = currentOperation ?: return false
        currentOperation = null
        operation.cancel()
        update(State.Finished(if (work == Work.EXPORT) {
            R.string.settings_backup_export_cancelled
        } else {
            R.string.settings_backup_read_cancelled
        }))
        return true
    }

    fun selectedExport(uri: Uri) {
        if (!acceptResult(Picker.EXPORT)) return
        runInBackground(Work.EXPORT) { operation ->
            try {
                operation.ensureActive()
                val prefs = appContext.getSharedPreferences(ModuleSettings.PREFS_NAME, Context.MODE_PRIVATE)
                val bytes = SettingsBackup.encode(prefs).toByteArray(Charsets.UTF_8)
                require(bytes.size <= SettingsBackup.MAX_BYTES)
                operation.ensureActive()
                val output = appContext.contentResolver.openOutputStream(uri)
                    ?: throw IOException("No output stream")
                output.use { stream ->
                    operation.track(stream)
                    try {
                        var position = 0
                        while (position < bytes.size) {
                            operation.ensureActive()
                            val count = minOf(8_192, bytes.size - position)
                            stream.write(bytes, position, count)
                            position += count
                        }
                        operation.ensureActive()
                    } finally {
                        operation.untrack(stream)
                    }
                }
                State.Finished(R.string.settings_backup_export_success)
            } catch (_: Exception) {
                State.Finished(R.string.settings_backup_export_failed)
            }
        }
    }

    fun selectedImport(uri: Uri) {
        if (!acceptResult(Picker.IMPORT)) return
        runInBackground(Work.READ_IMPORT) { operation ->
            val bytes = try {
                readLimited(uri, operation)
            } catch (_: BackupTooLargeException) {
                return@runInBackground State.Finished(R.string.settings_backup_invalid)
            } catch (_: Exception) {
                return@runInBackground State.Finished(R.string.settings_backup_read_failed)
            }
            try {
                operation.ensureActive()
                val decoder = Charsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                val json = decoder.decode(ByteBuffer.wrap(bytes)).toString()
                State.ConfirmImport(SettingsBackup.decode(json))
            } catch (_: Exception) {
                State.Finished(R.string.settings_backup_invalid)
            }
        }
    }

    fun cancelImport() {
        if (state is State.ConfirmImport) update(State.Idle)
    }

    fun confirmImport() {
        val backup = (state as? State.ConfirmImport)?.backup ?: return
        runInBackground(Work.RESTORE) { _ ->
            val result = try {
                SettingsBackup.restore(appContext, backup)
            } catch (_: Exception) {
                SettingsRestoreResult.UNCERTAIN
            }
            val sideEffectsFailed = result != SettingsRestoreResult.ROLLED_BACK &&
                !runCatching { refreshSideEffects() }.getOrDefault(false)
            val message = when (result) {
                SettingsRestoreResult.SUCCESS -> R.string.settings_backup_import_success
                SettingsRestoreResult.PENDING_REMOTE -> R.string.settings_backup_import_pending
                SettingsRestoreResult.ROLLED_BACK -> R.string.settings_backup_import_rolled_back
                SettingsRestoreResult.UNCERTAIN -> R.string.settings_backup_import_uncertain
            }
            State.Finished(message, refreshSettings = true, sideEffectsFailed = sideEffectsFailed)
        }
    }

    fun acknowledgeFinished() {
        if (state is State.Finished) update(State.Idle)
    }

    private fun acceptResult(picker: Picker): Boolean {
        val current = state
        return current == State.Idle || current is State.Picking && current.picker == picker
    }

    private fun runInBackground(work: Work, action: (BackupOperation) -> State) {
        val operation = BackupOperation()
        currentOperation = operation
        update(State.Working(work))
        val worker = Thread({
            val result = action(operation)
            mainHandler.post {
                if (canDeliverBackupResult(currentOperation, operation)) {
                    currentOperation = null
                    update(result)
                }
            }
        }, "mikufans-settings-backup")
        operation.setThread(worker)
        worker.start()
    }

    private fun update(next: State) {
        state = next
        owner?.get()?.onBackupStateChanged(next)
    }

    private fun readLimited(uri: Uri, operation: BackupOperation): ByteArray {
        operation.ensureActive()
        val input = appContext.contentResolver.openInputStream(uri) ?: throw IOException("No input stream")
        return input.use { stream ->
            operation.track(stream)
            try {
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8_192)
                var total = 0
                while (true) {
                    operation.ensureActive()
                    val count = stream.read(buffer, 0, minOf(buffer.size, SettingsBackup.MAX_BYTES - total + 1))
                    operation.ensureActive()
                    if (count < 0) break
                    if (count == 0) throw IOException("Empty read")
                    total += count
                    if (total > SettingsBackup.MAX_BYTES) throw BackupTooLargeException()
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            } finally {
                operation.untrack(stream)
            }
        }
    }

    private fun refreshSideEffects(): Boolean {
        val prefs = appContext.getSharedPreferences(ModuleSettings.PREFS_NAME, Context.MODE_PRIVATE)
        val cacheUpdated = runCatching { ModuleSettings.refreshSkipVideoAdCache(prefs) }.isSuccess
        val iconUpdated = runCatching {
            DesktopIconHelper.applySetting(appContext, ModuleSettings.isHideDesktopIconEnabled(prefs))
        }.isSuccess
        return cacheUpdated && iconUpdated
    }

    private class BackupTooLargeException : Exception()
}

internal fun canDeliverBackupResult(current: BackupOperation?, completed: BackupOperation): Boolean =
    current === completed && !completed.isCancelled()

internal class BackupOperation {
    private val cancelled = AtomicBoolean(false)
    private val resource = AtomicReference<Closeable?>()
    @Volatile private var thread: Thread? = null

    fun setThread(worker: Thread) {
        thread = worker
        if (cancelled.get()) worker.interrupt()
    }

    fun track(closeable: Closeable) {
        check(resource.compareAndSet(null, closeable))
        if (cancelled.get()) {
            resource.compareAndSet(closeable, null)
            throw CancellationException()
        }
    }

    fun untrack(closeable: Closeable) {
        resource.compareAndSet(closeable, null)
    }

    fun ensureActive() {
        if (cancelled.get()) throw CancellationException()
    }

    fun isCancelled(): Boolean = cancelled.get()

    fun cancel() {
        if (!cancelled.compareAndSet(false, true)) return
        thread?.interrupt()
        resource.getAndSet(null)?.let { closeable ->
            Thread({ runCatching { closeable.close() } }, "mikufans-backup-cancel").start()
        }
    }
}
