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

    /** Existing source implementations remain valid; a single result must match exactly. */
    fun obtainExact(task: ExportTask, qualityId: Int, checkCancelled: () -> Boolean): MediaSelection =
        when (val result = obtain(task, checkCancelled)) {
            is MediaSelection.Selected -> if (result.qualityId == qualityId && result.video.id == qualityId) {
                result
            } else {
                MediaSelection.Rejected(ExportErrorCode.QUALITY_UNAVAILABLE)
            }
            is MediaSelection.Rejected -> result
        }

    fun qualities(task: ExportTask, checkCancelled: () -> Boolean): QualityOptions =
        when (val result = obtain(task, checkCancelled)) {
            is MediaSelection.Selected -> QualityOptions.Available(listOf(result.qualityId))
            is MediaSelection.Rejected -> QualityOptions.Rejected(result.code)
        }
}

/** Safe to hand to the UI: only tier IDs, never addresses or session data. */
internal sealed class QualityOptions {
    data class Available(val ids: List<Int>, val queryFailed: Boolean = false) : QualityOptions()
    data class Rejected(val code: ExportErrorCode) : QualityOptions()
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
    override fun obtain(task: ExportTask, checkCancelled: () -> Boolean): MediaSelection =
        withReply(task, checkCancelled, { DashSelection.select(it) }, { MediaSelection.Rejected(it) })

    override fun obtainExact(task: ExportTask, qualityId: Int, checkCancelled: () -> Boolean): MediaSelection =
        withReply(task, checkCancelled, { DashSelection.selectExact(it.videos, it.audios, qualityId) }, { MediaSelection.Rejected(it) })

    override fun qualities(task: ExportTask, checkCancelled: () -> Boolean): QualityOptions =
        withReply(task, checkCancelled, { QualityOptions.Available(DashSelection.qualityIds(it.videos, it.audios)) }, { QualityOptions.Rejected(it) })

    private fun <T> withReply(
        task: ExportTask,
        checkCancelled: () -> Boolean,
        use: (DirectPlaybackReply) -> T,
        reject: (ExportErrorCode) -> T,
    ): T {
        if (checkCancelled()) throw MediaCancelledException()
        if (!task.isValid()) return reject(ExportErrorCode.TASK_INVALID)
        if (task.source != ExportSource.DIRECT) {
            return reject(ExportErrorCode.SOURCE_UNSUPPORTED)
        }
        val reply = replies.find(task.aid, task.cid)
            ?: return reject(ExportErrorCode.DIRECT_REPLY_UNAVAILABLE)
        if (reply.aid != task.aid || reply.cid != task.cid) {
            // A reply for another part must never be used, and it is not the same as a
            // missing reply: it is a hard error rather than a reason to consult the
            // public source for this task.
            return reject(ExportErrorCode.DIRECT_REPLY_MISMATCH)
        }
        if (!reply.isOrdinaryUgc) {
            return reject(ExportErrorCode.DIRECT_CONTENT_UNSUPPORTED)
        }
        if (reply.drmTechType != 0 || reply.preview) {
            return reject(ExportErrorCode.DIRECT_RESTRICTED)
        }
        return use(reply)
    }
}
