package im.majo.mikufans.feats.export

import java.io.File

/** Where the exported track bytes actually came from. */
internal enum class MediaOrigin {
    /** The host's first-party WebView session for this part. */
    SESSION,

    /** The host player reply for this part. */
    HOST,

    /** The anonymous public playurl source. */
    PUBLIC,

    /** An existing completed host cache entry. */
    CACHE,
}

/**
 * One resolved pair of tracks that [MediaRemuxer] can copy without re-encoding.
 *
 * [qualityId] and [codecId] describe the representation whose bytes were actually
 * downloaded, not the quality a source merely offered. A cache export has no such
 * metadata, so both stay `null` there and the UI shows no quality claim. [origin]
 * records which source supplied the media so a fallback is never hidden.
 */
internal sealed class MediaResolution {
    data class Success(
        val video: File,
        val audio: File,
        val qualityId: Int? = null,
        val codecId: Int? = null,
        val origin: MediaOrigin? = null,
    ) : MediaResolution()

    data class Failure(val code: ExportErrorCode) : MediaResolution()
}

/**
 * Thrown by a resolver when the user cancelled the job before the tracks were ready.
 *
 * The session maps this to a cancelled result; a target document may not have been
 * written yet, so it must not be reported as a partial output.
 */
internal class MediaCancelledException : Exception()

/**
 * Produces the video/audio track pair for one [ExportTask].
 *
 * Cache export and direct download both end up as two local files, which keeps the
 * muxing, progress and cancellation behaviour in one place. [resolve] may block; the
 * session runs it on the job thread.
 *
 * [unexpectedFailureCode] is reported when [resolve] throws, so a failed cache read and
 * a failed download are not hidden behind the same fixed sentence. [release] deletes the
 * private temporary media created by [resolve] and returns false when something remains;
 * it is safe to call more than once and after a failed resolve.
 */
internal interface ExportMediaResolver {
    val unexpectedFailureCode: ExportErrorCode

    fun resolve(
        task: ExportTask,
        onProgress: (RemuxProgress) -> Unit = {},
        checkCancelled: () -> Boolean = { false },
    ): MediaResolution

    fun release(): Boolean = true
}
