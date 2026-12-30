package im.majo.mikufans.feats.export

import android.annotation.SuppressLint
import java.io.File
import java.io.FileDescriptor
import java.io.FileOutputStream

internal data class RemuxRequest(
    val video: File,
    val audio: File,
)

internal enum class TransferPhase {
    VIDEO, AUDIO, OUTPUT, DOWNLOAD, RETRYING, MERGING, RETRYING_OUTPUT, SAVING, CANCELLING,
}

internal data class RemuxProgress(
    val samples: Long,
    val bytes: Long,
    val totalBytes: Long,
    val lastPresentationTimeUs: Long,
    val phase: TransferPhase = TransferPhase.OUTPUT,
)

/**
 * Media framework boundary. The default implementation uses MediaExtractor and
 * MediaMuxer; tests provide a fake.
 */
internal interface RemuxBackend {
    /**
     * Copies all samples from [request] into [output] without re-encoding.
     *
     * @throws MuxerRejectedException when the muxer cannot be constructed for the
     * descriptor itself, which allows the caller to retry through a private file.
     */
    fun remux(
        request: RemuxRequest,
        output: FileDescriptor,
        totalBytes: Long,
        maxOutputBytes: Long,
        checkCancelled: () -> Boolean,
        onProgress: (RemuxProgress) -> Unit,
    ): Long

    /** Streams an already muxed file into [output] and returns the copied size. */
    fun copy(
        source: File,
        output: FileDescriptor,
        maxOutputBytes: Long,
        checkCancelled: () -> Boolean,
        onProgress: (Long) -> Unit,
    ): Long
}

internal class MuxerRejectedException : Exception()

internal class RemuxCancelledException : Exception()

internal class RemuxFailureException(val code: ExportErrorCode) : Exception()

internal sealed class RemuxResult {
    abstract fun withTempLeftover(): RemuxResult

    data class Success(
        val bytesWritten: Long,
        val usedTempFile: Boolean,
        val tempFileLeftover: Boolean = false,
    ) : RemuxResult() {
        override fun withTempLeftover(): RemuxResult = copy(tempFileLeftover = true)
    }

    data class Cancelled(
        val usedTempFile: Boolean,
        val outputMayBePartial: Boolean,
        val tempFileLeftover: Boolean = false,
    ) : RemuxResult() {
        override fun withTempLeftover(): RemuxResult = copy(tempFileLeftover = true)
    }

    data class Failure(
        val code: ExportErrorCode,
        val outputMayBePartial: Boolean,
        val tempFileLeftover: Boolean = false,
    ) : RemuxResult() {
        override fun withTempLeftover(): RemuxResult = copy(tempFileLeftover = true)
    }
}

/**
 * Remuxes the two resolved tracks (a host cache entry or a finished download) into a
 * user-selected descriptor.
 *
 * The descriptor is tried first. When the muxer rejects it, the media is muxed into
 * a private file inside this job's directory and then streamed to the descriptor.
 * Temporary files are deleted before returning; a deletion failure is reported.
 *
 * The free-space check only guards the private fallback: a document provider may
 * report space that it cannot actually accept, so the resulting write error still
 * decides the outcome.
 */
@SuppressLint("UsableSpace")
internal class MediaRemuxer(
    private val backend: RemuxBackend,
    private val tempDir: File,
    private val maxOutputBytes: Long = MAX_OUTPUT_BYTES,
    private val availableBytes: () -> Long = { tempDir.usableSpace },
    private val deleteTempFile: (File) -> Boolean = { it.delete() },
    private val tempMarginBytes: Long = TEMP_MARGIN_BYTES,
) {
    fun remux(
        request: RemuxRequest,
        output: FileDescriptor?,
        checkCancelled: () -> Boolean,
        onProgress: (RemuxProgress) -> Unit = {},
    ): RemuxResult {
        if (output == null || !output.valid()) {
            return RemuxResult.Failure(ExportErrorCode.TARGET_UNAVAILABLE, outputMayBePartial = false)
        }

        val videoBytes = request.video.length()
        val audioBytes = request.audio.length()
        if (!request.video.isFile || !request.audio.isFile || videoBytes <= 0L || audioBytes <= 0L) {
            return RemuxResult.Failure(ExportErrorCode.SOURCE_UNREADABLE, outputMayBePartial = false)
        }
        if (videoBytes > Long.MAX_VALUE - audioBytes) {
            return RemuxResult.Failure(ExportErrorCode.OUTPUT_TOO_LARGE, outputMayBePartial = false)
        }
        val totalBytes = videoBytes + audioBytes
        if (totalBytes > maxOutputBytes) {
            return RemuxResult.Failure(ExportErrorCode.OUTPUT_TOO_LARGE, outputMayBePartial = false)
        }

        if (checkCancelled()) {
            return RemuxResult.Cancelled(usedTempFile = false, outputMayBePartial = false)
        }

        try {
            onProgress(RemuxProgress(0, 0, 0, 0, TransferPhase.MERGING))
            val written = backend.remux(
                request = request,
                output = output,
                totalBytes = totalBytes,
                maxOutputBytes = maxOutputBytes,
                checkCancelled = checkCancelled,
                onProgress = { onProgress(it.copy(phase = TransferPhase.MERGING)) },
            )
            if (written <= 0L) {
                return RemuxResult.Failure(ExportErrorCode.REMUX_FAILED, outputMayBePartial = true)
            }
            if (written > maxOutputBytes) {
                return RemuxResult.Failure(ExportErrorCode.OUTPUT_TOO_LARGE, outputMayBePartial = true)
            }
            onProgress(RemuxProgress(0, 0, 0, 0, TransferPhase.SAVING))
            return RemuxResult.Success(written, usedTempFile = false)
        } catch (ignored: MuxerRejectedException) {
            // The document descriptor is not accepted; retry through a private file.
            onProgress(RemuxProgress(0, 0, 0, 0, TransferPhase.RETRYING_OUTPUT))
        } catch (ignored: RemuxCancelledException) {
            return RemuxResult.Cancelled(usedTempFile = false, outputMayBePartial = true)
        } catch (failure: RemuxFailureException) {
            return RemuxResult.Failure(failure.code, outputMayBePartial = true)
        } catch (ignored: Exception) {
            return RemuxResult.Failure(ExportErrorCode.OUTPUT_WRITE_FAILED, outputMayBePartial = true)
        }

        return remuxThroughTempFile(request, output, totalBytes, checkCancelled, onProgress)
    }

    private fun remuxThroughTempFile(
        request: RemuxRequest,
        output: FileDescriptor,
        totalBytes: Long,
        checkCancelled: () -> Boolean,
        onProgress: (RemuxProgress) -> Unit,
    ): RemuxResult {
        if (checkCancelled()) {
            return RemuxResult.Cancelled(usedTempFile = true, outputMayBePartial = false)
        }
        if (!tempDir.exists() && !tempDir.mkdirs()) {
            return RemuxResult.Failure(ExportErrorCode.OUTPUT_WRITE_FAILED, outputMayBePartial = false)
        }
        if (!tempDir.isDirectory) {
            return RemuxResult.Failure(ExportErrorCode.OUTPUT_WRITE_FAILED, outputMayBePartial = false)
        }

        val available = runCatching { availableBytes() }.getOrDefault(-1L)
        if (available >= 0L && available < requiredSpace(totalBytes)) {
            return RemuxResult.Failure(ExportErrorCode.OUTPUT_SPACE_INSUFFICIENT, outputMayBePartial = false)
        }

        val tempFile = File(tempDir, TEMP_FILE_NAME)
        deleteTempFile(tempFile)

        var outcome: RemuxResult
        try {
            onProgress(RemuxProgress(0, 0, 0, 0, TransferPhase.MERGING))
            val written = FileOutputStream(tempFile).use { stream ->
                backend.remux(
                    request = request,
                    output = stream.fd,
                    totalBytes = totalBytes,
                    maxOutputBytes = maxOutputBytes,
                    checkCancelled = checkCancelled,
                    onProgress = { onProgress(it.copy(phase = TransferPhase.MERGING)) },
                )
            }
            outcome = if (written <= 0L) {
                RemuxResult.Failure(ExportErrorCode.REMUX_FAILED, outputMayBePartial = false)
            } else {
                val copyBytes = tempFile.length().takeIf { it > 0L } ?: written
                onProgress(RemuxProgress(0, 0, copyBytes, 0, TransferPhase.SAVING))
                val copied = backend.copy(
                    source = tempFile,
                    output = output,
                    maxOutputBytes = maxOutputBytes,
                    checkCancelled = checkCancelled,
                    onProgress = { copiedBytes ->
                        onProgress(RemuxProgress(0L, copiedBytes, copyBytes, 0L, TransferPhase.SAVING))
                    },
                )
                if (copied <= 0L) {
                    RemuxResult.Failure(ExportErrorCode.OUTPUT_WRITE_FAILED, outputMayBePartial = false)
                } else {
                    RemuxResult.Success(copied, usedTempFile = true)
                }
            }
        } catch (ignored: RemuxCancelledException) {
            outcome = RemuxResult.Cancelled(usedTempFile = true, outputMayBePartial = true)
        } catch (failure: RemuxFailureException) {
            outcome = RemuxResult.Failure(failure.code, outputMayBePartial = true)
        } catch (ignored: MuxerRejectedException) {
            outcome = RemuxResult.Failure(ExportErrorCode.REMUX_FAILED, outputMayBePartial = false)
        } catch (ignored: Exception) {
            outcome = RemuxResult.Failure(ExportErrorCode.OUTPUT_WRITE_FAILED, outputMayBePartial = true)
        }

        val leftover = tempFile.exists() && !deleteTempFile(tempFile)
        return if (leftover) outcome.withTempLeftover() else outcome
    }

    private fun requiredSpace(totalBytes: Long): Long =
        if (totalBytes > Long.MAX_VALUE - tempMarginBytes) Long.MAX_VALUE else totalBytes + tempMarginBytes

    private companion object {
        const val MAX_OUTPUT_BYTES = 4L * 1024L * 1024L * 1024L
        const val TEMP_MARGIN_BYTES = 16L * 1024L * 1024L
        const val TEMP_FILE_NAME = "export-temp.mp4"
    }
}
