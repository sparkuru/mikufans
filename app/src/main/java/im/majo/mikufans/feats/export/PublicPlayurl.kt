package im.majo.mikufans.feats.export

/**
 * Parses the anonymous `x/player/playurl` DASH response and selects a track pair.
 *
 * The parser is pure so the fallback decision can be tested on the JVM. It only reads the
 * fields needed for selection; `support_formats` and `accept_quality` are deliberately not
 * used for labelling, because the label must come from the representation that is actually
 * downloaded. Addresses are still filtered by [MediaAddressPolicy].
 */
internal object PublicPlayurl {
    /** Bound for the whole response body; the observed sample is far smaller. */
    const val MAX_RESPONSE_CHARS = DashJson.MAX_RESPONSE_CHARS

    fun select(json: String, qualityId: Int? = null): MediaSelection {
        val root = MiniJson.parseObject(json, MAX_RESPONSE_CHARS)
            ?: return rejected(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE)
        val code = root["code"].longValue()
            ?: return rejected(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE)
        if (code != 0L) return rejected(ExportErrorCode.PUBLIC_SOURCE_REJECTED)

        val data = root["data"] as? Map<*, *>
            ?: return rejected(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE)
        if (data.containsKey("is_preview") && when (val preview = data["is_preview"]) {
                is Boolean -> preview
                is Number -> preview.toDouble() != 0.0
                else -> true
            } || data.containsKey("drm_tech_type") && data["drm_tech_type"].intValue() != 0
        ) return rejected(ExportErrorCode.DIRECT_RESTRICTED)
        val dash = data["dash"] as? Map<*, *>
            ?: return rejected(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE)

        val videos = DashJson.representations(dash["video"])
            ?: return rejected(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE)
        val audios = DashJson.representations(dash["audio"])
            ?: return rejected(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE)
        return if (qualityId == null) {
            DashSelection.select(videos = videos, audios = audios, preferredQuality = null)
        } else {
            DashSelection.selectExact(videos, audios, qualityId)
        }
    }

    private fun rejected(code: ExportErrorCode) = MediaSelection.Rejected(code)
}
