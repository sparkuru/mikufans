package im.majo.mikufans.feats.export

/**
 * Task-private bridge to the host's official first-party WebView session.
 *
 * Each task creates one transport and calls [close] in a finally block. Implementations
 * may perform WebView operations on the main thread only, while callers wait on a
 * background job thread with a bounded timeout. [open] must confirm the official HTTPS
 * origin; [evaluate] must return only the whitelisted JSON payload written by
 * [AuthorizedPlayurl]'s scripts, never a raw response or cookie. A late callback from a
 * closed or timed-out task must not affect any later task.
 */
internal interface HostSessionTransport {
    fun open(checkCancelled: () -> Boolean): Boolean

    fun evaluate(script: String, checkCancelled: () -> Boolean): String?

    fun close()
}

/**
 * Direct source backed by the host WebView's own normal session.
 *
 * The official `nav` endpoint's strict boolean `isLogin` gates the playurl request; an
 * anonymous session is a recoverable unavailability, not a rejection. Selection always
 * comes from the H.264/AAC representations actually returned for this task's aid/cid,
 * using the highest usable H.264 video and AAC audio. A preview/DRM answer is a hard
 * rejection; cancellation propagates as [MediaCancelledException] so no fallback runs.
 */
internal class HostSessionPlayurlSource(
    private val transportFactory: () -> HostSessionTransport,
) : DirectMediaSource {
    override fun obtain(task: ExportTask, checkCancelled: () -> Boolean): MediaSelection {
        if (checkCancelled()) throw MediaCancelledException()
        if (!task.isValid()) return MediaSelection.Rejected(ExportErrorCode.TASK_INVALID)
        if (task.source != ExportSource.DIRECT) {
            return MediaSelection.Rejected(ExportErrorCode.SOURCE_UNSUPPORTED)
        }
        val transport = transportFactory()
        try {
            if (!transport.open(checkCancelled)) {
                return MediaSelection.Rejected(ExportErrorCode.DIRECT_REPLY_UNAVAILABLE)
            }
            val navJson = transport.evaluate(AuthorizedPlayurl.navScript(), checkCancelled)
                ?: return MediaSelection.Rejected(ExportErrorCode.DIRECT_REPLY_UNAVAILABLE)
            val nav = AuthorizedPlayurl.parseNav(navJson)
                ?: return MediaSelection.Rejected(ExportErrorCode.DIRECT_REPLY_UNAVAILABLE)
            if (!nav.login) {
                return MediaSelection.Rejected(ExportErrorCode.DIRECT_REPLY_UNAVAILABLE)
            }
            val playurlJson = transport.evaluate(
                AuthorizedPlayurl.playurlScript(task.aid, task.cid),
                checkCancelled,
            ) ?: return MediaSelection.Rejected(ExportErrorCode.DIRECT_REPLY_UNAVAILABLE)
            val playurl = AuthorizedPlayurl.parsePlayurl(playurlJson)
                ?: return MediaSelection.Rejected(ExportErrorCode.DIRECT_REPLY_UNAVAILABLE)
            if (playurl.isPreview || playurl.drmTechType != 0) {
                return MediaSelection.Rejected(ExportErrorCode.DIRECT_RESTRICTED)
            }
            return DashSelection.select(
                videos = playurl.videos,
                audios = playurl.audios,
                preferredQuality = null,
            )
        } finally {
            transport.close()
        }
    }
}
