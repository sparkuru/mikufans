package im.majo.mikufans.feats.export

import java.io.FileDescriptor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

internal enum class ExportStateWrite {
    NOT_ATTEMPTED,
    PERSISTED,
    FAILED,
}

internal sealed class ExportResult {
    data object Busy : ExportResult()

    data class Success(
        val stateWrite: ExportStateWrite,
        val tempFileLeftover: Boolean = false,
        /** Real quality/codec of the exported bytes; `null` for a cache export. */
        val qualityId: Int? = null,
        val codecId: Int? = null,
        /** Which source supplied the bytes, so a fallback is visible in the result. */
        val origin: MediaOrigin? = null,
    ) : ExportResult()

    data class Cancelled(
        val stateWrite: ExportStateWrite,
        val outputMayBePartial: Boolean,
        val tempFileLeftover: Boolean,
    ) : ExportResult()

    data class Failure(
        val code: ExportErrorCode,
        val stateWrite: ExportStateWrite,
        val outputMayBePartial: Boolean = false,
        val tempFileLeftover: Boolean = false,
    ) : ExportResult()
}

internal class ExportMutex {
    private val locked = AtomicBoolean(false)

    fun tryAcquire(): Boolean = locked.compareAndSet(false, true)

    fun release() {
        locked.set(false)
    }

    companion object {
        /** One export at a time for the whole process. */
        val process = ExportMutex()
    }
}

/**
 * Runs one export job for either source.
 *
 * The job is persisted before any media is resolved. A failed persistence write
 * therefore prevents the export from touching the user's document. The resolver for the
 * task's source produces the track pair; anything it created is released before the
 * result is returned. The caller owns the output descriptor; this class never closes it.
 *
 * A record left by a killed process is refused as
 * [ExportErrorCode.TASK_ALREADY_IN_PROGRESS]; deciding whether to mark it
 * interrupted and when to clear it belongs to the user-facing entry point.
 */
internal class ExportSession(
    private val resolverFactory: (ExportTask) -> ExportMediaResolver,
    private val store: ExportStateStore,
    private val remuxerFactory: (ExportTask) -> MediaRemuxer,
    private val mutex: ExportMutex = ExportMutex.process,
    private val clock: () -> Long = System::currentTimeMillis,
    private val logger: (String, Throwable?) -> Unit = { _, _ -> },
) {
    private val cancelled = AtomicBoolean(false)
    private val lastTime = AtomicLong(0L)

    /** Requests cancellation of the active job. A cancel before [run] is honoured too. */
    fun cancel() {
        cancelled.set(true)
    }

    fun run(
        task: ExportTask,
        output: FileDescriptor?,
        onProgress: (RemuxProgress) -> Unit = {},
    ): ExportResult {
        if (!mutex.tryAcquire()) return ExportResult.Busy
        try {
            // Do not reset [cancelled] here: a cancel requested between showing the
            // progress dialog and this call must still stop the job. A session is
            // single-use, so no stale flag can leak into a later job.
            if (!task.isValid()) {
                return ExportResult.Failure(
                    ExportErrorCode.TASK_INVALID,
                    ExportStateWrite.NOT_ATTEMPTED,
                )
            }
            when (store.begin(task)) {
                ExportBeginResult.STARTED -> {
                    // A clock correction after task creation must not strand the persisted job.
                    lastTime.set(task.updatedAt)
                }
                ExportBeginResult.INVALID -> return ExportResult.Failure(
                    ExportErrorCode.TASK_INVALID,
                    ExportStateWrite.NOT_ATTEMPTED,
                )

                ExportBeginResult.ALREADY_IN_PROGRESS -> return ExportResult.Failure(
                    ExportErrorCode.TASK_ALREADY_IN_PROGRESS,
                    ExportStateWrite.NOT_ATTEMPTED,
                )

                ExportBeginResult.WRITE_FAILED -> return ExportResult.Failure(
                    ExportErrorCode.STORAGE_UNAVAILABLE,
                    ExportStateWrite.FAILED,
                )
            }
            if (cancelled.get()) {
                return finishCancelled(outputMayBePartial = false, tempFileLeftover = false)
            }
            // Record destination errors even when the provider refused to open the
            // document. Never fetch tracks for an unusable destination.
            if (output == null || !output.valid()) {
                return finishFailure(ExportErrorCode.TARGET_UNAVAILABLE)
            }
            return runPersisted(task, output, onProgress)
        } finally {
            cancelled.set(false)
            mutex.release()
        }
    }

    private fun runPersisted(
        task: ExportTask,
        output: FileDescriptor?,
        onProgress: (RemuxProgress) -> Unit,
    ): ExportResult {
        val resolver = resolverFactory(task)
        var result: ExportResult = ExportResult.Failure(
            ExportErrorCode.TASK_INVALID,
            ExportStateWrite.NOT_ATTEMPTED,
        )
        try {
            result = resolveAndRemux(task, output, onProgress, resolver)
        } finally {
            // Temporary source media (a direct download) must not survive the job, and a
            // deletion that could not be confirmed is surfaced on the result.
            val released = runCatching { resolver.release() }.getOrDefault(false)
            if (!released) result = result.withTempLeftover()
        }
        return result
    }

    private fun resolveAndRemux(
        task: ExportTask,
        output: FileDescriptor?,
        onProgress: (RemuxProgress) -> Unit,
        resolver: ExportMediaResolver,
    ): ExportResult {
        val resolution = try {
            resolver.resolve(task, onProgress) {
                cancelled.get() || Thread.currentThread().isInterrupted
            }
        } catch (ignored: MediaCancelledException) {
            return finishCancelled(outputMayBePartial = false, tempFileLeftover = false)
        } catch (error: Exception) {
            // Only the failure kind is logged: source messages can carry private paths.
            logger("export media resolution failed: ${error.javaClass.simpleName}", null)
            return finishFailure(resolver.unexpectedFailureCode)
        }
        if (resolution is MediaResolution.Failure) {
            if (cancelled.get()) return finishCancelled(outputMayBePartial = false, tempFileLeftover = false)
            return finishFailure(resolution.code)
        }
        val source = resolution as MediaResolution.Success

        if (!store.update(ExportStatus.WAITING_TARGET, null, now())) {
            return finishFailure(ExportErrorCode.STORAGE_UNAVAILABLE)
        }
        if (output == null || !output.valid()) {
            return finishFailure(ExportErrorCode.TARGET_UNAVAILABLE)
        }
        if (cancelled.get()) {
            return finishCancelled(outputMayBePartial = false, tempFileLeftover = false)
        }
        if (!store.update(ExportStatus.RUNNING, null, now())) {
            return finishFailure(ExportErrorCode.STORAGE_UNAVAILABLE)
        }

        val remuxResult = try {
            remuxerFactory(task).remux(
                request = RemuxRequest(source.video, source.audio),
                output = output,
                checkCancelled = { cancelled.get() || Thread.currentThread().isInterrupted },
                onProgress = onProgress,
            )
        } catch (error: Exception) {
            logger("export remux failed: ${error.javaClass.simpleName}", null)
            RemuxResult.Failure(ExportErrorCode.REMUX_FAILED, outputMayBePartial = true)
        }

        return when (remuxResult) {
            is RemuxResult.Success -> {
                val persisted = store.finish(ExportStatus.DONE, null, now())
                ExportResult.Success(
                    stateWrite = if (persisted) ExportStateWrite.PERSISTED else ExportStateWrite.FAILED,
                    tempFileLeftover = remuxResult.tempFileLeftover,
                    qualityId = source.qualityId,
                    codecId = source.codecId,
                    origin = source.origin,
                )
            }

            is RemuxResult.Cancelled -> finishCancelled(
                outputMayBePartial = remuxResult.outputMayBePartial,
                tempFileLeftover = remuxResult.tempFileLeftover,
            )

            is RemuxResult.Failure -> {
                val persisted = store.finish(ExportStatus.FAILED, remuxResult.code, now())
                ExportResult.Failure(
                    code = remuxResult.code,
                    stateWrite = if (persisted) ExportStateWrite.PERSISTED else ExportStateWrite.FAILED,
                    outputMayBePartial = remuxResult.outputMayBePartial,
                    tempFileLeftover = remuxResult.tempFileLeftover,
                )
            }
        }
    }

    private fun finishFailure(
        code: ExportErrorCode,
        outputMayBePartial: Boolean = false,
        tempFileLeftover: Boolean = false,
    ): ExportResult {
        val persisted = store.finish(ExportStatus.FAILED, code, now())
        return ExportResult.Failure(
            code = code,
            stateWrite = if (persisted) ExportStateWrite.PERSISTED else ExportStateWrite.FAILED,
            outputMayBePartial = outputMayBePartial,
            tempFileLeftover = tempFileLeftover,
        )
    }

    private fun finishCancelled(
        outputMayBePartial: Boolean,
        tempFileLeftover: Boolean,
    ): ExportResult {
        val persisted = store.finish(ExportStatus.CANCELLED, null, now())
        return ExportResult.Cancelled(
            stateWrite = if (persisted) ExportStateWrite.PERSISTED else ExportStateWrite.FAILED,
            outputMayBePartial = outputMayBePartial,
            tempFileLeftover = tempFileLeftover,
        )
    }

    private fun now(): Long = lastTime.updateAndGet { previous -> maxOf(previous, clock()) }
}

private fun ExportResult.withTempLeftover(): ExportResult = when (this) {
    is ExportResult.Success -> copy(tempFileLeftover = true)
    is ExportResult.Cancelled -> copy(tempFileLeftover = true)
    is ExportResult.Failure -> copy(tempFileLeftover = true)
    ExportResult.Busy -> this
}
