package im.majo.mikufans.feats.export

/**
 * Supplies the media candidates (address lists plus the quality actually on offer) for a
 * direct download.
 *
 * The direct path prefers the host player reply. A public playurl source implements the
 * same contract so the resolver can retry once with it when the host addresses fail at
 * download time. Implementations never log or persist an address.
 */
internal fun interface DirectMediaSource {
    /**
     * Returns a usable selection or a fixed rejection. [MediaCancelledException] is thrown
     * when the user cancelled before a result was available.
     */
    fun obtain(task: ExportTask, checkCancelled: () -> Boolean): MediaSelection
}

/**
 * Reads the in-memory reply captured from the host player and validates it for export.
 *
 * Identity, content kind and DRM/preview checks stay here so the pre-flight check and the
 * download job cannot disagree about which reply may be used.
 */
internal class HostReplyMediaSource(
    private val replies: PlaybackReplySource,
) : DirectMediaSource {
    override fun obtain(task: ExportTask, checkCancelled: () -> Boolean): MediaSelection {
        if (checkCancelled()) throw MediaCancelledException()
        if (!task.isValid()) return MediaSelection.Rejected(ExportErrorCode.TASK_INVALID)
        if (task.source != ExportSource.DIRECT) {
            return MediaSelection.Rejected(ExportErrorCode.SOURCE_UNSUPPORTED)
        }
        val reply = replies.find(task.aid, task.cid)
            ?: return MediaSelection.Rejected(ExportErrorCode.DIRECT_REPLY_UNAVAILABLE)
        if (reply.aid != task.aid || reply.cid != task.cid) {
            // A reply for another part must never be used, and it is not the same as a
            // missing reply: it is a hard error rather than a reason to consult the
            // public source for this task.
            return MediaSelection.Rejected(ExportErrorCode.DIRECT_REPLY_MISMATCH)
        }
        if (!reply.isOrdinaryUgc) {
            return MediaSelection.Rejected(ExportErrorCode.DIRECT_CONTENT_UNSUPPORTED)
        }
        if (reply.drmTechType != 0 || reply.preview) {
            return MediaSelection.Rejected(ExportErrorCode.DIRECT_RESTRICTED)
        }
        return DashSelection.select(reply)
    }
}
