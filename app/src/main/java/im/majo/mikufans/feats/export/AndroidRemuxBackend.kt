package im.majo.mikufans.feats.export

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import java.io.File
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer

/**
 * MediaExtractor/MediaMuxer implementation used inside the host process. It never
 * re-encodes, preserves the source sample timing and never closes the caller's
 * descriptor.
 */
internal class AndroidRemuxBackend : RemuxBackend {
    override fun remux(
        request: RemuxRequest,
        output: FileDescriptor,
        totalBytes: Long,
        maxOutputBytes: Long,
        checkCancelled: () -> Boolean,
        onProgress: (RemuxProgress) -> Unit,
    ): Long {
        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var videoDescriptor: FileDescriptor? = null
        var audioDescriptor: FileDescriptor? = null
        var muxer: MediaMuxer? = null
        try {
            videoDescriptor = openTrackNoFollow(request.video)
                ?: throw RemuxFailureException(ExportErrorCode.SOURCE_UNREADABLE)
            audioDescriptor = openTrackNoFollow(request.audio)
                ?: throw RemuxFailureException(ExportErrorCode.SOURCE_UNREADABLE)
            try {
                videoExtractor.setDataSource(videoDescriptor)
                audioExtractor.setDataSource(audioDescriptor)
            } catch (ignored: Exception) {
                throw RemuxFailureException(ExportErrorCode.SOURCE_UNREADABLE)
            }

            val videoTrack = findTrack(videoExtractor, VIDEO_PREFIX)
            val audioTrack = findTrack(audioExtractor, AUDIO_PREFIX)
            if (videoTrack < 0 || audioTrack < 0) {
                throw RemuxFailureException(ExportErrorCode.TRACK_UNSUPPORTED)
            }

            val created = try {
                MediaMuxer(output, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            } catch (ignored: Exception) {
                throw MuxerRejectedException()
            }
            muxer = created

            val outputVideo = try {
                created.addTrack(videoExtractor.getTrackFormat(videoTrack))
            } catch (ignored: Exception) {
                throw RemuxFailureException(ExportErrorCode.REMUX_FAILED)
            }
            val outputAudio = try {
                created.addTrack(audioExtractor.getTrackFormat(audioTrack))
            } catch (ignored: Exception) {
                throw RemuxFailureException(ExportErrorCode.REMUX_FAILED)
            }
            try {
                created.start()
            } catch (ignored: Exception) {
                throw RemuxFailureException(ExportErrorCode.REMUX_FAILED)
            }

            val bufferSize = maxOf(
                bufferSizeOf(videoExtractor.getTrackFormat(videoTrack)),
                bufferSizeOf(audioExtractor.getTrackFormat(audioTrack)),
            )
            val buffer = ByteBuffer.allocateDirect(bufferSize)
            val info = MediaCodec.BufferInfo()

            val videoResult = copyTrack(
                videoExtractor, videoTrack, outputVideo, created, buffer, info,
                totalBytes, 0L, 0L, 0L, maxOutputBytes, checkCancelled, onProgress,
            )
            val audioResult = copyTrack(
                audioExtractor, audioTrack, outputAudio, created, buffer, info,
                totalBytes, videoResult.bytes, videoResult.samples, videoResult.lastPresentationTimeUs,
                maxOutputBytes, checkCancelled, onProgress,
            )
            // A track that declares a format but yields no sample would still let the
            // muxer finish; never report that as a playable export.
            if (videoResult.samples == 0L) {
                throw RemuxFailureException(ExportErrorCode.SOURCE_UNREADABLE)
            }
            if (audioResult.samples == videoResult.samples) {
                throw RemuxFailureException(ExportErrorCode.SOURCE_UNREADABLE)
            }

            try {
                created.stop()
            } catch (ignored: Exception) {
                throw RemuxFailureException(ExportErrorCode.REMUX_FAILED)
            }
            return audioResult.bytes
        } finally {
            muxer?.let { created -> runCatching { created.release() } }
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor.release() }
            closeTrackQuietly(videoDescriptor)
            closeTrackQuietly(audioDescriptor)
        }
    }

    override fun copy(
        source: File,
        output: FileDescriptor,
        maxOutputBytes: Long,
        checkCancelled: () -> Boolean,
        onProgress: (Long) -> Unit,
    ): Long {
        val buffer = ByteArray(COPY_BUFFER_BYTES)
        var total = 0L
        FileInputStream(source).use { input ->
            while (true) {
                if (checkCancelled()) throw RemuxCancelledException()
                val read = input.read(buffer)
                if (read < 0) break
                if (read == 0) continue
                total += read
                if (total > maxOutputBytes) {
                    throw RemuxFailureException(ExportErrorCode.OUTPUT_TOO_LARGE)
                }

                var offset = 0
                while (offset < read) {
                    val written = try {
                        Os.write(output, buffer, offset, read - offset)
                    } catch (error: ErrnoException) {
                        throw RemuxFailureException(
                            if (error.errno == OsConstants.ENOSPC) {
                                ExportErrorCode.OUTPUT_SPACE_INSUFFICIENT
                            } else {
                                ExportErrorCode.OUTPUT_WRITE_FAILED
                            },
                        )
                    } catch (ignored: IOException) {
                        throw RemuxFailureException(ExportErrorCode.OUTPUT_WRITE_FAILED)
                    }
                    if (written <= 0) throw RemuxFailureException(ExportErrorCode.OUTPUT_WRITE_FAILED)
                    offset += written
                }
                onProgress(total)
            }
        }
        return total
    }

    /**
     * Extractor sample flags are not the muxer flag set: only the sync bit is shared,
     * so encrypted and partial samples are rejected instead of being rewritten as
     * codec-config/end-of-stream markers.
     */
    private fun copyTrack(
        extractor: MediaExtractor,
        track: Int,
        outputTrack: Int,
        muxer: MediaMuxer,
        buffer: ByteBuffer,
        info: MediaCodec.BufferInfo,
        totalBytes: Long,
        baseBytes: Long,
        baseSamples: Long,
        basePresentationTimeUs: Long,
        maxOutputBytes: Long,
        checkCancelled: () -> Boolean,
        onProgress: (RemuxProgress) -> Unit,
    ): CopyStats {
        extractor.selectTrack(track)
        var bytes = baseBytes
        var samples = baseSamples
        var lastPresentationTimeUs = basePresentationTimeUs
        try {
            while (true) {
                if (checkCancelled()) throw RemuxCancelledException()
                buffer.clear()
                val size = try {
                    extractor.readSampleData(buffer, 0)
                } catch (ignored: Exception) {
                    throw RemuxFailureException(ExportErrorCode.SOURCE_UNREADABLE)
                }
                if (size < 0) break

                val presentationTimeUs = extractor.sampleTime
                val sampleFlags = extractor.sampleFlags
                if (sampleFlags and (MediaExtractor.SAMPLE_FLAG_ENCRYPTED or
                        MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0
                ) {
                    throw RemuxFailureException(ExportErrorCode.TRACK_UNSUPPORTED)
                }
                if (sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) {
                    info.flags = MediaCodec.BUFFER_FLAG_KEY_FRAME
                } else {
                    info.flags = 0
                }
                info.offset = 0
                info.size = size
                info.presentationTimeUs = presentationTimeUs
                try {
                    muxer.writeSampleData(outputTrack, buffer, info)
                } catch (ignored: Exception) {
                    throw RemuxFailureException(ExportErrorCode.OUTPUT_WRITE_FAILED)
                }

                bytes += size
                if (bytes > maxOutputBytes) {
                    throw RemuxFailureException(ExportErrorCode.OUTPUT_TOO_LARGE)
                }
                if (presentationTimeUs > lastPresentationTimeUs) {
                    lastPresentationTimeUs = presentationTimeUs
                }
                samples++
                onProgress(RemuxProgress(samples, bytes, totalBytes, lastPresentationTimeUs))
                extractor.advance()
            }
        } finally {
            runCatching { extractor.unselectTrack(track) }
        }
        return CopyStats(bytes, samples, lastPresentationTimeUs)
    }

    private fun findTrack(extractor: MediaExtractor, prefix: String): Int {
        for (index in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)
            if (mime != null && mime.startsWith(prefix)) return index
        }
        return -1
    }

    private fun bufferSizeOf(format: MediaFormat): Int {
        val declared = runCatching {
            format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
        }.getOrDefault(0)
        return declared.coerceIn(MIN_SAMPLE_BUFFER_BYTES, MAX_SAMPLE_BUFFER_BYTES)
    }

    private data class CopyStats(
        val bytes: Long,
        val samples: Long,
        val lastPresentationTimeUs: Long,
    )

    private companion object {
        const val VIDEO_PREFIX = "video/"
        const val AUDIO_PREFIX = "audio/"
        const val COPY_BUFFER_BYTES = 64 * 1024
        const val MIN_SAMPLE_BUFFER_BYTES = 1024 * 1024
        const val MAX_SAMPLE_BUFFER_BYTES = 16 * 1024 * 1024
    }
}
