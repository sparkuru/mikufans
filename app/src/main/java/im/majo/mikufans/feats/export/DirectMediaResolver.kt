package im.majo.mikufans.feats.export

import java.io.File

/**
 * Downloads the current part's DASH tracks for a direct export.
 *
 * The preferred source is the captured host player reply: pick the most recent reply for
 * exactly this aid/cid, reject anything that is not an ordinary video or is
 * DRM-protected/preview-only, choose one H.264 video and one audio representation, and
 * fetch both into a private cache directory.
 *
 * A reply is not guaranteed. After a part switch the host may replay a cached playback
 * response without calling the hooked parser, so a missing reply means "no host source"
 * rather than a rejection: the anonymous public [PublicPlayurlMediaSource] then carries
 * the same aid/cid. Any reply that does exist must belong to this part; a mismatched,
 * non-ordinary or DRM/preview reply is rejected and never reaches the public source.
 *
 * On a real 3.20.4 device the signed reply addresses were rejected by the CDN, so when a
 * media download fails the resolver also retries once through the public source.
 * Cancellation never falls back, a host success never asks the public source, and a
 * failed source is reported as a failure, not as success.
 *
 * Nothing about the media is persisted and no address or host name is logged. Both files
 * are deleted by [release]; the session calls it after the muxer finishes so a failed,
 * cancelled or completed job does not leave the downloaded tracks behind.
 */
internal class DirectMediaResolver(
    private val primary: DirectMediaSource,
    private val downloader: MediaDownloader,
    private val tempRoot: File,
    private val fallback: DirectMediaSource? = null,
    private val logger: (String, Throwable?) -> Unit = { _, _ -> },
) : ExportMediaResolver {
    constructor(
        replies: PlaybackReplySource,
        downloader: MediaDownloader,
        tempRoot: File,
        fallback: DirectMediaSource? = null,
        logger: (String, Throwable?) -> Unit = { _, _ -> },
    ) : this(HostReplyMediaSource(replies), downloader, tempRoot, fallback, logger)

    override val unexpectedFailureCode = ExportErrorCode.DOWNLOAD_FAILED

    @Volatile
    private var directory: File? = null

    /** Result of validating a task before the user is asked for a destination. */
    sealed class Preparation {
        /** A null selection means the host reply is unavailable; the public source decides. */
        data class Ready(val selection: MediaSelection.Selected?) : Preparation()

        data class Rejected(val code: ExportErrorCode) : Preparation()
    }

    /**
     * Validates identity, content kind and representation choice without networking.
     *
     * The entry point calls this before opening the document picker so an unsupported,
     * restricted or otherwise unusable part is explained instead of after choosing a
     * file. A missing host reply is not such a case: it yields `Ready(null)` and the
     * public source is consulted when the job runs, since the host may serve a cached
     * playback response without calling the hooked resolver. A reply that belongs to a
     * different part stays a hard rejection.
     */
    fun prepare(task: ExportTask): Preparation {
        if (!task.isValid()) return Preparation.Rejected(ExportErrorCode.TASK_INVALID)
        return when (val selection = primary.obtain(task) { false }) {
            is MediaSelection.Selected -> Preparation.Ready(selection)
            is MediaSelection.Rejected -> {
                // A missing host reply is not fatal: the host may serve a cached playback
                // response without calling the hooked resolver, so the public source has
                // to be able to carry the task on its own. Every other rejection keeps
                // its fixed code (content kind, DRM/preview, identity).
                if (selection.code == ExportErrorCode.DIRECT_REPLY_UNAVAILABLE) {
                    Preparation.Ready(null)
                } else {
                    logger("direct export rejected: ${selection.code}", null)
                    Preparation.Rejected(selection.code)
                }
            }
        }
    }

    override fun resolve(
        task: ExportTask,
        onProgress: (RemuxProgress) -> Unit,
        checkCancelled: () -> Boolean,
    ): MediaResolution {
        val preparation = prepare(task)
        if (preparation is Preparation.Rejected) {
            return MediaResolution.Failure(preparation.code)
        }
        val selection = (preparation as Preparation.Ready).selection
        val targetDir = File(tempRoot, task.tempKey() + "-media")
        if (!targetDir.isDirectory && !targetDir.mkdirs() && !targetDir.isDirectory) {
            return MediaResolution.Failure(ExportErrorCode.STORAGE_UNAVAILABLE)
        }
        directory = targetDir

        if (selection != null) {
            val primaryResult = download(selection, targetDir, onProgress, checkCancelled)
            if (primaryResult is MediaResolution.Success) return primaryResult
            val primaryFailure = primaryResult as MediaResolution.Failure
            logger("direct export host source failed: ${primaryFailure.code}", null)
            if (fallback == null) return primaryFailure
        }
        if (checkCancelled()) throw MediaCancelledException()

        val fallbackSource = fallback ?: return MediaResolution.Failure(
            ExportErrorCode.DIRECT_REPLY_UNAVAILABLE,
        )
        val fallbackSelection = when (val obtained = fallbackSource.obtain(task, checkCancelled)) {
            is MediaSelection.Selected -> obtained
            is MediaSelection.Rejected -> {
                logger("direct export public source rejected: ${obtained.code}", null)
                return MediaResolution.Failure(obtained.code)
            }
        }
        deleteTracks(targetDir)
        val fallbackResult = download(fallbackSelection, targetDir, onProgress, checkCancelled)
        when (fallbackResult) {
            is MediaResolution.Success ->
                logger(
                    if (selection != null) {
                        "direct export public source used after host failure"
                    } else {
                        "direct export public source used without a host reply"
                    },
                    null,
                )

            is MediaResolution.Failure ->
                logger("direct export public source failed: ${fallbackResult.code}", null)
        }
        return fallbackResult
    }

    private fun download(
        selection: MediaSelection.Selected,
        targetDir: File,
        onProgress: (RemuxProgress) -> Unit,
        checkCancelled: () -> Boolean,
    ): MediaResolution {
        val videoFile = File(targetDir, VIDEO_NAME)
        val audioFile = File(targetDir, AUDIO_NAME)
        deleteQuietly(videoFile)
        deleteQuietly(audioFile)

        var completed = 0L
        val videoOutcome = downloader.download(
            selection.video,
            videoFile,
            checkCancelled,
        ) { done, expected -> onProgress(reportProgress(completed, done, expected)) }
        if (videoOutcome is DownloadOutcome.Failed) {
            logger("direct export video download failed: ${videoOutcome.code}", null)
            return MediaResolution.Failure(videoOutcome.code)
        }
        completed = videoFile.length()
        if (completed <= 0L) return MediaResolution.Failure(ExportErrorCode.SOURCE_UNREADABLE)

        val audioOutcome = downloader.download(
            selection.audio,
            audioFile,
            checkCancelled,
        ) { done, expected -> onProgress(reportProgress(completed, done, expected)) }
        if (audioOutcome is DownloadOutcome.Failed) {
            logger("direct export audio download failed: ${audioOutcome.code}", null)
            return MediaResolution.Failure(audioOutcome.code)
        }
        if (audioFile.length() <= 0L) return MediaResolution.Failure(ExportErrorCode.SOURCE_UNREADABLE)
        return MediaResolution.Success(
            video = videoFile,
            audio = audioFile,
            // The label comes from the representation actually fetched: a host reply that
            // offered 480P but was replaced by a 360P public fallback reports 360P.
            qualityId = selection.qualityId,
            codecId = selection.video.codecid,
        )
    }

    override fun release(): Boolean {
        val target = directory ?: return true
        directory = null
        var clean = true
        for (name in TRACK_NAMES) {
            val file = File(target, name)
            if (file.exists() && !file.delete()) clean = false
        }
        if (target.exists() && !target.delete()) clean = false
        return clean
    }

    private fun deleteTracks(targetDir: File) {
        for (name in TRACK_NAMES) {
            deleteQuietly(File(targetDir, name))
        }
    }

    /**
     * Byte progress across both tracks. An unknown length is reported as zero so the
     * dialog keeps its indeterminate state instead of showing a false 100%.
     */
    private fun reportProgress(completed: Long, done: Long, expected: Long): RemuxProgress =
        RemuxProgress(
            samples = 0L,
            bytes = completed + done,
            totalBytes = if (expected > 0L) completed + expected else 0L,
            lastPresentationTimeUs = 0L,
        )

    private fun deleteQuietly(file: File) {
        if (file.exists()) runCatching { file.delete() }
    }

    private companion object {
        const val VIDEO_NAME = "video.m4s"
        const val AUDIO_NAME = "audio.m4s"

        val TRACK_NAMES = listOf(VIDEO_NAME, AUDIO_NAME)
    }
}
