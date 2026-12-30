package im.majo.mikufans.feats.export

import java.util.Locale

/** One usable representation: an identity plus the ordered addresses that passed the policy. */
internal data class MediaCandidate(
    val id: Int,
    val codecid: Int,
    val bandwidth: Long,
    val addresses: List<String>,
)

internal sealed class MediaSelection {
    data class Selected(
        val video: MediaCandidate,
        val audio: MediaCandidate,
        val qualityId: Int,
    ) : MediaSelection()

    data class Rejected(val code: ExportErrorCode) : MediaSelection()
}

/**
 * Chooses one video and one audio representation from a captured reply.
 *
 * Only H.264 (codec id 7) video is accepted: it is the codec the observed host replies
 * offered, the one verified to mux into MP4 on the target devices, and the only one whose
 * quality label can be stated to the user without guessing. The video preference is the
 * quality the host reported for the current part; otherwise the highest bandwidth wins.
 * Audio takes the highest bandwidth representation. A representation without any
 * address that satisfies [MediaAddressPolicy] is not a candidate.
 *
 * The reported [qualityId] always comes from the chosen representation, so a 360P stream
 * is never presented as a higher quality.
 */
internal object DashSelection {
    /** H.264/AVC as listed by the observed 3.20.4 reply. */
    const val H264_CODEC_ID = 7

    private val QUALITY_LABELS = mapOf(
        6 to "240P",
        16 to "360P",
        32 to "480P",
        64 to "720P",
        74 to "720P60",
        80 to "1080P",
        112 to "1080P+",
        116 to "1080P60",
        120 to "4K",
        125 to "HDR",
        126 to "杜比视界",
        127 to "8K",
    )

    fun select(reply: DirectPlaybackReply): MediaSelection =
        select(reply.videos, reply.audios, reply.quality)

    /**
     * Chooses one H.264 video and one audio representation from any representation lists.
     *
     * [preferredQuality] is used only when the source reports a current quality (the host
     * player reply). A source without that hint picks the highest-bandwidth H.264 video.
     * The returned [MediaSelection.Selected.qualityId] always comes from the chosen
     * representation, so a caller can show its label without trusting any separate
     * `support_formats`/`accept_quality` field.
     */
    fun select(
        videos: List<DashMedia>,
        audios: List<DashMedia>,
        preferredQuality: Int?,
    ): MediaSelection {
        if (videos.isEmpty() || audios.isEmpty()) {
            return MediaSelection.Rejected(ExportErrorCode.TRACK_UNSUPPORTED)
        }

        if (videos.none { it.codecid == H264_CODEC_ID }) {
            return MediaSelection.Rejected(ExportErrorCode.TRACK_UNSUPPORTED)
        }
        val videoCandidates = candidates(videos, requireH264 = true)
        if (videoCandidates.isEmpty()) {
            // H.264 exists but no representation has an address that passed the policy.
            return MediaSelection.Rejected(ExportErrorCode.DIRECT_ADDRESS_UNAVAILABLE)
        }

        val audioCandidates = candidates(audios, requireH264 = false)
        if (audioCandidates.isEmpty()) {
            return MediaSelection.Rejected(ExportErrorCode.DIRECT_ADDRESS_UNAVAILABLE)
        }

        val preferred = preferredQuality?.let { quality ->
            videoCandidates.firstOrNull { it.id == quality }
        }
        val video = preferred ?: videoCandidates.maxWith(compareBy({ it.bandwidth }, { it.id }))
        val audio = audioCandidates.maxWith(compareBy({ it.bandwidth }, { it.id }))
        return MediaSelection.Selected(video = video, audio = audio, qualityId = video.id)
    }

    /** Only advertise a tier when a validated AVC video and identifiable AAC audio exist. */
    fun qualityIds(videos: List<DashMedia>, audios: List<DashMedia>): List<Int> {
        if (aacCandidates(audios).isEmpty()) return emptyList()
        return candidates(videos, requireH264 = true).map { it.id }.distinct().sortedDescending()
    }

    /** Unlike the existing automatic preference, an explicit choice never changes tiers. */
    fun selectExact(videos: List<DashMedia>, audios: List<DashMedia>, qualityId: Int): MediaSelection {
        val video = candidates(videos, requireH264 = true)
            .filter { it.id == qualityId }
            .maxByOrNull { it.bandwidth }
        val audio = aacCandidates(audios).maxWithOrNull(compareBy({ it.bandwidth }, { it.id }))
        if (video == null || audio == null) return MediaSelection.Rejected(ExportErrorCode.QUALITY_UNAVAILABLE)
        return MediaSelection.Selected(video, audio, video.id)
    }

    private fun aacCandidates(audios: List<DashMedia>): List<MediaCandidate> = candidates(
        audios.filter { audio ->
            val codecs = audio.codecs?.trim()?.lowercase(Locale.US)
            if (!codecs.isNullOrEmpty()) codecs.startsWith("mp4a.") else audio.id in AAC_AUDIO_IDS
        },
        requireH264 = false,
    )

    // The host reply omits the codec string for its ordinary AAC representations.
    private val AAC_AUDIO_IDS = setOf(30216, 30232, 30280)

    private fun candidates(representations: List<DashMedia>, requireH264: Boolean): List<MediaCandidate> =
        representations
            .asSequence()
            .filter { representation -> !requireH264 || representation.codecid == H264_CODEC_ID }
            .mapNotNull { representation ->
                val addresses = MediaAddressPolicy.normalizeAll(representation.baseUrl, representation.backupUrls)
                if (addresses.isEmpty()) {
                    null
                } else {
                    MediaCandidate(
                        id = representation.id,
                        codecid = representation.codecid,
                        bandwidth = representation.bandwidth,
                        addresses = addresses,
                    )
                }
            }
            .toList()

    /** Fixed label for a known quality id; unknown ids stay numeric instead of guessed. */
    fun qualityLabel(qualityId: Int): String =
        QUALITY_LABELS[qualityId] ?: String.format(Locale.US, "画质%d", qualityId)

    /** Label for the codec actually selected; only H.264 is accepted as video today. */
    fun codecLabel(codecId: Int): String = when (codecId) {
        H264_CODEC_ID -> "H.264"
        else -> String.format(Locale.US, "编码%d", codecId)
    }
}
