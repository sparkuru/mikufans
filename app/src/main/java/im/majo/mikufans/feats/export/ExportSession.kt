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
 * Runs one cache-export job.
 *
 * The job is persisted before any media is resolved. A failed persistence write
 * therefore prevents the export from touching the user's document. The caller owns
 * the output descriptor; this class never closes it.
 *
 * A record left by a killed process is refused as
 * [ExportErrorCode.TASK_ALREADY_IN_PROGRESS]; deciding whether to mark it
 * interrupted and when to clear it belongs to the user-facing entry point.
 */
internal class ExportSession(
    private val resolver: CacheMediaResolver,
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
            if (task.source != ExportSource.CACHE) {
                return ExportResult.Failure(
                    ExportErrorCode.SOURCE_UNSUPPORTED,
                    ExportStateWrite.NOT_ATTEMPTED,
                )
            }
            when (store.begin(task)) {
                ExportBeginResult.STARTED -> Unit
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
        val resolution = try {
            resolver.resolve(task)
        } catch (error: Exception) {
            // Only the failure kind is logged: source messages can carry private paths.
            logger("export cache resolution failed: ${error.javaClass.simpleName}", null)
            return finishFailure(ExportErrorCode.CACHE_ACCESS_FAILED)
        }
        if (resolution is CacheResolution.Failure) {
            return finishFailure(resolution.code)
        }
        val source = resolution as CacheResolution.Success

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
