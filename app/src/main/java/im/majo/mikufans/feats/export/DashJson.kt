package im.majo.mikufans.feats.export

/**
 * Shared, bounded DASH representation reader for official JSON playurl responses.
 *
 * Only whitelisted fields needed for track selection are kept. Addresses stay in memory
 * and are still filtered by [MediaAddressPolicy]; no parser message includes an address.
 */
internal object DashJson {
    /** Bound for the whole response body; the observed sample is far smaller. */
    const val MAX_RESPONSE_CHARS = 1_048_576

    internal const val MAX_REPRESENTATIONS = 64

    /**
     * Reads one DASH representation list. A missing list is treated as empty; a value of
     * the wrong type or an oversized list is unusable and aborts the whole selection.
     */
    fun representations(value: Any?): List<DashMedia>? {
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
                codecs = (item["codecs"] as? String)?.take(128),
            )
        }
        return result
    }
}

internal fun Any?.longValue(): Long? = when (this) {
    is Long -> this
    is Int -> toLong()
    is Double -> if (this % 1.0 == 0.0) toLong() else null
    else -> null
}

internal fun Any?.intValue(): Int? = longValue()
    ?.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }
    ?.toInt()
