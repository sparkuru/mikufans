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
    const val MAX_RESPONSE_CHARS = 1_048_576

    private const val MAX_REPRESENTATIONS = 64

    fun select(json: String): MediaSelection {
        val root = MiniJson.parseObject(json, MAX_RESPONSE_CHARS)
            ?: return rejected(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE)
        val code = root["code"].longValue()
            ?: return rejected(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE)
        if (code != 0L) return rejected(ExportErrorCode.PUBLIC_SOURCE_REJECTED)

        val data = root["data"] as? Map<*, *>
            ?: return rejected(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE)
        val dash = data["dash"] as? Map<*, *>
            ?: return rejected(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE)

        val videos = representations(dash["video"])
            ?: return rejected(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE)
        val audios = representations(dash["audio"])
            ?: return rejected(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE)
        return DashSelection.select(videos = videos, audios = audios, preferredQuality = null)
    }

    /**
     * Reads one DASH representation list. A missing list is treated as empty; a value of
     * the wrong type or an oversized list is unusable and aborts the whole selection.
     */
    private fun representations(value: Any?): List<DashMedia>? {
        if (value == null) return emptyList()
        val raw = value as? List<*> ?: return null
        if (raw.size > MAX_REPRESENTATIONS) return null

        val result = ArrayList<DashMedia>(raw.size)
        for (element in raw) {
            val item = element as? Map<*, *> ?: continue
            val id = item["id"].intValue()?.takeIf { it > 0 } ?: continue
            val baseUrl = (item["baseUrl"] as? String) ?: (item["base_url"] as? String) ?: continue
            if (baseUrl.isEmpty() || baseUrl.length > MediaAddressPolicy.MAX_ADDRESS_LENGTH) continue
            val backups = (item["backupUrl"] ?: item["backup_url"]) as? List<*>
            val backupUrls = backups.orEmpty()
                .filterIsInstance<String>()
                .filter { it.length <= MediaAddressPolicy.MAX_ADDRESS_LENGTH }
                .take(MediaAddressPolicy.MAX_ADDRESSES)
            result += DashMedia(
                id = id,
                codecid = item["codecid"].intValue() ?: 0,
                bandwidth = item["bandwidth"].longValue() ?: 0L,
                baseUrl = baseUrl,
                backupUrls = backupUrls,
            )
        }
        return result
    }

    private fun rejected(code: ExportErrorCode) = MediaSelection.Rejected(code)
}

private fun Any?.longValue(): Long? = when (this) {
    is Long -> this
    is Int -> toLong()
    is Double -> if (this % 1.0 == 0.0) toLong() else null
    else -> null
}

private fun Any?.intValue(): Int? = longValue()
    ?.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }
    ?.toInt()
