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
 * When the optional [authorized] source is assembled, [resolve] tries it first: it uses
 * the host's own first-party WebView session for this task's aid/cid and reports its
 * actual selected representation. An anonymous session, timeout or recoverable source
 * failure is not a rejection: the resolver continues with the captured host player
 * reply, the anonymous public [PublicPlayurlMediaSource], then an already completed host
 * cache entry for the same bvid/cid. A mismatch, non-ordinary, DRM/preview or storage
 * failure is a hard rejection and never reaches the later sources.
 *
 * A reply is not guaranteed either. After a part switch the host may replay a cached
 * playback response without calling the hooked parser, and the reply itself may have no
 * usable track or address. Those source-unavailable cases are not rejections.
 *
 * On a real 3.20.4 device the signed reply addresses were rejected by the CDN, so when a
 * media download fails the resolver also retries once through the public source before
 * the cache fallback. Cancellation never falls back, an earlier success never asks a
 * later source, and a failed source is reported as a failure, not as success.
 *
 * Nothing about the media is persisted and no address or host name is logged. Both files
 * are deleted by [release]; the session calls it after the muxer finishes so a failed,
 * cancelled or completed job does not leave the downloaded tracks behind. A cache
 * fallback reads the host cache in place and never deletes it.
 */
internal class DirectMediaResolver(
    private val primary: DirectMediaSource,
    private val downloader: MediaDownloader,
    private val tempRoot: File,
    private val fallback: DirectMediaSource? = null,
    private val cacheSource: CachePartSource? = null,
    private val cacheResolverFactory: ((ExportTask) -> ExportMediaResolver)? = null,
    private val logger: (String, Throwable?) -> Unit = { _, _ -> },
    private val authorized: DirectMediaSource? = null,
) : ExportMediaResolver {
    constructor(
        replies: PlaybackReplySource,
        downloader: MediaDownloader,
        tempRoot: File,
        fallback: DirectMediaSource? = null,
        cacheSource: CachePartSource? = null,
        cacheResolverFactory: ((ExportTask) -> ExportMediaResolver)? = null,
        logger: (String, Throwable?) -> Unit = { _, _ -> },
        authorized: DirectMediaSource? = null,
    ) : this(
        HostReplyMediaSource(replies),
        downloader,
        tempRoot,
        fallback,
        cacheSource,
        cacheResolverFactory,
        logger,
        authorized,
    )

    override val unexpectedFailureCode = ExportErrorCode.DOWNLOAD_FAILED

    @Volatile
    private var directory: File? = null

    /** Result of validating a task before the user is asked for a destination. */
    sealed class Preparation {
        /**
         * A null selection means the host reply could not supply the media; the public
         * source or an existing cache entry decides. [fallbackReason] keeps the host's
         * fixed code for the report when no later source succeeds.
         */
        data class Ready(
            val selection: MediaSelection.Selected?,
            val fallbackReason: ExportErrorCode? = null,
        ) : Preparation()

        data class Rejected(val code: ExportErrorCode) : Preparation()
    }

    /**
     * Validates identity, content kind and representation choice without networking.
     *
     * The entry point calls this before opening the document picker so an unsupported,
     * restricted or otherwise unusable part is explained instead of after choosing a
     * file. [authorized] is never consulted here: the host session request starts only
     * after the user confirms the save location and the job runs. A host source that
     * cannot carry this part is not a rejection: it yields `Ready(null)` and the public
     * source or the cache is consulted when the job runs. Content kind, DRM/preview and
     * identity mismatches stay hard rejections.
     */
    fun prepare(task: ExportTask): Preparation {
        if (!task.isValid()) return Preparation.Rejected(ExportErrorCode.TASK_INVALID)
        return when (val selection = primary.obtain(task) { false }) {
            is MediaSelection.Selected -> Preparation.Ready(selection)
            is MediaSelection.Rejected -> {
                if (selection.code in FALLBACK_REASONS) {
                    Preparation.Ready(null, selection.code)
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
        val ready = preparation as Preparation.Ready
        val selection = ready.selection
        var lastFailure: ExportErrorCode? = ready.fallbackReason
        val targetDir = File(tempRoot, task.tempKey() + "-media")
        if (!targetDir.isDirectory && !targetDir.mkdirs() && !targetDir.isDirectory) {
            return MediaResolution.Failure(ExportErrorCode.STORAGE_UNAVAILABLE)
        }
        directory = targetDir

        if (authorized != null) {
            when (val authSelection = authorized.obtain(task, checkCancelled)) {
                is MediaSelection.Selected -> {
                    deleteTracks(targetDir)
                    when (
                        val authResult = download(
                            authSelection,
                            targetDir,
                            onProgress,
                            checkCancelled,
                            MediaOrigin.SESSION,
                        )
                    ) {
                        is MediaResolution.Success -> {
                            logger("direct export host session used", null)
                            return authResult
                        }

                        is MediaResolution.Failure -> {
                            lastFailure = authResult.code
                            logger("direct export host session failed: ${authResult.code}", null)
                            if (authResult.code in LOCAL_FAILURES) {
                                return MediaResolution.Failure(authResult.code)
                            }
                        }
                    }
                }

                is MediaSelection.Rejected -> {
                    if (authSelection.code !in FALLBACK_REASONS) {
                        logger("direct export host session rejected: ${authSelection.code}", null)
                        return MediaResolution.Failure(authSelection.code)
                    }
                    lastFailure = authSelection.code
                    logger("direct export host session unavailable: ${authSelection.code}", null)
                }
            }
            if (checkCancelled()) throw MediaCancelledException()
        }

        if (selection != null) {
            when (val primaryResult = download(selection, targetDir, onProgress, checkCancelled, MediaOrigin.HOST)) {
                is MediaResolution.Success -> return primaryResult
                is MediaResolution.Failure -> {
                    lastFailure = primaryResult.code
                    logger("direct export host source failed: ${primaryResult.code}", null)
                    if (primaryResult.code in LOCAL_FAILURES) {
                        return MediaResolution.Failure(primaryResult.code)
                    }
                }
            }
        }
        if (checkCancelled()) throw MediaCancelledException()

        if (fallback != null) {
            val fallbackSelection = when (val obtained = fallback.obtain(task, checkCancelled)) {
                is MediaSelection.Selected -> obtained
                is MediaSelection.Rejected -> {
                    lastFailure = obtained.code
                    logger("direct export public source rejected: ${obtained.code}", null)
                    null
                }
            }
            if (fallbackSelection != null) {
                deleteTracks(targetDir)
                when (
                    val fallbackResult = download(
                        fallbackSelection,
                        targetDir,
                        onProgress,
                        checkCancelled,
                        MediaOrigin.PUBLIC,
                    )
                ) {
                    is MediaResolution.Success -> {
                        logger(
                            if (selection != null) {
                                "direct export public source used after host failure"
                            } else {
                                "direct export public source used without a host reply"
                            },
                            null,
                        )
                        return fallbackResult
                    }

                    is MediaResolution.Failure -> {
                        lastFailure = fallbackResult.code
                        logger("direct export public source failed: ${fallbackResult.code}", null)
                        if (fallbackResult.code in LOCAL_FAILURES) {
                            return MediaResolution.Failure(fallbackResult.code)
                        }
                    }
                }
            }
        }
        if (checkCancelled()) throw MediaCancelledException()

        when (val cacheResult = resolveFromCache(task, onProgress, checkCancelled)) {
            is MediaResolution.Success -> return cacheResult
            is MediaResolution.Failure -> {
                lastFailure = cacheResult.code
                logger("direct export cache fallback failed: ${cacheResult.code}", null)
            }

            null -> Unit
        }

        val cacheFallbackConfigured = cacheSource != null && cacheResolverFactory != null
        return MediaResolution.Failure(
            if (cacheFallbackConfigured) {
                ExportErrorCode.ALL_SOURCES_UNAVAILABLE
            } else {
                lastFailure ?: ExportErrorCode.DIRECT_REPLY_UNAVAILABLE
            },
        )
    }

    /**
     * Last-resort source: an already completed cache entry for the same video and part.
     *
     * Only the immutable bvid/cid from the task are matched. The aid, page and title of
     * the cache task come from the cache entry itself so the cache resolver validates
     * exactly the identity it will read; the direct task's unknown page is never copied
     * into it.
     */
    private fun resolveFromCache(
        task: ExportTask,
        onProgress: (RemuxProgress) -> Unit,
        checkCancelled: () -> Boolean,
    ): MediaResolution? {
        val source = cacheSource ?: return null
        val factory = cacheResolverFactory ?: return null
        val rows = runCatching { source.list(task.bvid) }.getOrNull()
            ?: return MediaResolution.Failure(ExportErrorCode.CACHE_DATABASE_MISSING)
        val part = parseCachedParts(rows, task.bvid).firstOrNull { it.cid == task.cid }
            ?: run {
                logger("direct export cache fallback: no completed part for this cid", null)
                return null
            }
        val cacheTask = ExportTask(
            source = ExportSource.CACHE,
            bvid = task.bvid,
            aid = part.aid,
            cid = part.cid,
            page = part.page,
            partTitle = part.partTitle,
            createdAt = task.createdAt,
        )
        if (!cacheTask.isValid()) return null
        val resolver = runCatching { factory(cacheTask) }.getOrNull() ?: return null
        return try {
            resolver.resolve(cacheTask, onProgress, checkCancelled)
        } finally {
            runCatching { resolver.release() }
        }
    }

    private fun download(
        selection: MediaSelection.Selected,
        targetDir: File,
        onProgress: (RemuxProgress) -> Unit,
        checkCancelled: () -> Boolean,
        origin: MediaOrigin,
    ): MediaResolution {
        val videoFile = File(targetDir, VIDEO_NAME)
        val audioFile = File(targetDir, AUDIO_NAME)
        deleteQuietly(videoFile)
        deleteQuietly(audioFile)

        val videoOutcome = try {
            downloader.download(
                selection.video,
                videoFile,
                checkCancelled,
            ) { done, expected -> onProgress(RemuxProgress(0, done, expected, 0, TransferPhase.VIDEO)) }
        } catch (local: LocalMediaWriteException) {
            logger("direct export video local write failed", null)
            return MediaResolution.Failure(ExportErrorCode.OUTPUT_WRITE_FAILED)
        }
        if (videoOutcome is DownloadOutcome.Failed) {
            logger("direct export video download failed: ${videoOutcome.code}", null)
            return MediaResolution.Failure(videoOutcome.code)
        }
        if (videoFile.length() <= 0L) return MediaResolution.Failure(ExportErrorCode.SOURCE_UNREADABLE)

        val audioOutcome = try {
            downloader.download(
                selection.audio,
                audioFile,
                checkCancelled,
            ) { done, expected -> onProgress(RemuxProgress(0, done, expected, 0, TransferPhase.AUDIO)) }
        } catch (local: LocalMediaWriteException) {
            logger("direct export audio local write failed", null)
            return MediaResolution.Failure(ExportErrorCode.OUTPUT_WRITE_FAILED)
        }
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
            origin = origin,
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

    private fun deleteQuietly(file: File) {
        if (file.exists()) runCatching { file.delete() }
    }

    private companion object {
        const val VIDEO_NAME = "video.m4s"
        const val AUDIO_NAME = "audio.m4s"

        val TRACK_NAMES = listOf(VIDEO_NAME, AUDIO_NAME)

        /** Host rejections that the public source or an existing cache may still satisfy. */
        val FALLBACK_REASONS = setOf(
            ExportErrorCode.DIRECT_REPLY_UNAVAILABLE,
            ExportErrorCode.TRACK_UNSUPPORTED,
            ExportErrorCode.DIRECT_ADDRESS_UNAVAILABLE,
        )

        /** Local capacity or write failures must stop instead of switching media source. */
        val LOCAL_FAILURES = setOf(
            ExportErrorCode.STORAGE_UNAVAILABLE,
            ExportErrorCode.TARGET_UNAVAILABLE,
            ExportErrorCode.OUTPUT_SPACE_INSUFFICIENT,
            ExportErrorCode.OUTPUT_WRITE_FAILED,
            ExportErrorCode.DOWNLOAD_TOO_LARGE,
        )
    }
}
