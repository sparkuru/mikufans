package im.majo.mikufans.feats.export

/**
 * Small persistence boundary so the state store can be exercised without Android.
 *
 * [put] applies all changes or none and reports whether the write was confirmed.
 * A null value removes the key.
 */
internal interface ExportStateStorage {
    fun get(key: String): String?

    fun put(values: Map<String, String?>): Boolean
}

/** Outcome of trying to claim the single persisted job slot. */
internal enum class ExportBeginResult {
    STARTED,
    INVALID,
    ALREADY_IN_PROGRESS,
    WRITE_FAILED,
}

/** Outcome of closing a record left behind by a killed process. */
internal enum class ExportInterruptResult {
    /** No record was present. */
    NOTHING,

    /** The record was moved to [ExportStatus.INTERRUPTED] and kept as the last result. */
    MARKED,

    /** The record could not be decoded and was discarded without a result. */
    CLEARED,

    /** The storage write was not confirmed; the record still blocks the slot. */
    FAILED,
}

/**
 * Persists the single in-progress export and the most recent result.
 *
 * Persisted values contain only the identity, status, timestamps and a fixed error
 * code from [ExportTask]. A failed write is reported so callers can refuse to start
 * writing media.
 */
internal class ExportStateStore(private val storage: ExportStateStorage) {
    fun loadInProgress(): ExportTask? = ExportTask.decode(read(KEY_IN_PROGRESS))

    fun loadLastResult(): ExportTask? = ExportTask.decode(read(KEY_LAST_RESULT))

    /**
     * Claims the in-progress slot for [task].
     *
     * A record left by a killed process is reported as [ExportBeginResult.ALREADY_IN_PROGRESS];
     * the caller must resolve it (mark it interrupted, clear it) rather than treat it as a
     * storage failure. An undecodable record blocks the slot the same way so a possibly
     * running job is never silently replaced.
     */
    fun begin(task: ExportTask): ExportBeginResult {
        if (!task.isValid() || task.status != ExportStatus.PREPARING) return ExportBeginResult.INVALID
        if (read(KEY_IN_PROGRESS) != null) return ExportBeginResult.ALREADY_IN_PROGRESS
        return if (write(mapOf(KEY_IN_PROGRESS to task.encode()))) {
            ExportBeginResult.STARTED
        } else {
            ExportBeginResult.WRITE_FAILED
        }
    }

    /** Advances the persisted in-progress job through the state machine. */
    fun update(next: ExportStatus, error: ExportErrorCode?, at: Long): Boolean {
        val current = loadInProgress() ?: return false
        val updated = current.transition(next, at, error) ?: return false
        return write(mapOf(KEY_IN_PROGRESS to updated.encode()))
    }

    /** Moves the in-progress job to a terminal status and records it as the last result. */
    fun finish(next: ExportStatus, error: ExportErrorCode?, at: Long): Boolean {
        if (!isTerminal(next)) return false
        val current = loadInProgress() ?: return false
        val updated = current.transition(next, at, error) ?: return false
        return write(
            mapOf(
                KEY_IN_PROGRESS to null,
                KEY_LAST_RESULT to updated.encode(),
            ),
        )
    }

    fun clear(): Boolean = write(
        mapOf(
            KEY_IN_PROGRESS to null,
            KEY_LAST_RESULT to null,
        ),
    )

    /**
     * Closes a record left by an earlier process as [ExportStatus.INTERRUPTED].
     *
     * The caller decides when a record is stale; this store only refuses to claim a
     * slot twice. An undecodable record is discarded so it can never block every
     * later job. A failed write leaves the record in place and is reported.
     */
    fun markInterrupted(at: Long): ExportInterruptResult {
        val raw = read(KEY_IN_PROGRESS) ?: return ExportInterruptResult.NOTHING
        val task = ExportTask.decode(raw)
        if (task == null) {
            return if (write(mapOf(KEY_IN_PROGRESS to null))) {
                ExportInterruptResult.CLEARED
            } else {
                ExportInterruptResult.FAILED
            }
        }
        val interrupted = task.transition(ExportStatus.INTERRUPTED, at)
        if (interrupted == null) {
            return if (write(mapOf(KEY_IN_PROGRESS to null))) {
                ExportInterruptResult.CLEARED
            } else {
                ExportInterruptResult.FAILED
            }
        }
        return if (write(
                mapOf(
                    KEY_IN_PROGRESS to null,
                    KEY_LAST_RESULT to interrupted.encode(),
                ),
            )
        ) {
            ExportInterruptResult.MARKED
        } else {
            ExportInterruptResult.FAILED
        }
    }

    private fun read(key: String): String? = runCatching { storage.get(key) }.getOrNull()

    private fun write(values: Map<String, String?>): Boolean =
        runCatching { storage.put(values) }.getOrDefault(false)

    private fun isTerminal(status: ExportStatus): Boolean = when (status) {
        ExportStatus.DONE,
        ExportStatus.FAILED,
        ExportStatus.CANCELLED,
        ExportStatus.INTERRUPTED,
        -> true

        ExportStatus.PREPARING,
        ExportStatus.WAITING_TARGET,
        ExportStatus.RUNNING,
        -> false
    }

    companion object {
        const val PREFERENCES_NAME = "mikufans_export"
        const val KEY_IN_PROGRESS = "in_progress"
        const val KEY_LAST_RESULT = "last_result"
    }
}
