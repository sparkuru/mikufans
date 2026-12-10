package im.majo.mikufans.feats.export

/** Identity fields read from one serialized host `download_entry` value. */
internal data class CacheEntryIdentity(
    val bvid: String,
    val aid: Long,
    val cid: Long,
    val page: Int,
    val completed: Boolean,
    val partTitle: String?,
)

/**
 * Reads the identity envelope of a host `download_entry` value.
 *
 * The database content is untrusted, so a malformed or partial document is rejected
 * as a whole instead of being partially used. The optional part title is normalised
 * separately so display code never receives control characters.
 */
internal object CacheEntryReader {
    private const val MAX_JSON_CHARS = 262_144
    private const val MAX_PART_CHARS = 200
    private const val MAX_PAGE = 100_000

    fun read(serialized: String?): CacheEntryIdentity? {
        if (serialized == null) return null
        val envelope = MiniJson.parseObject(serialized, MAX_JSON_CHARS) ?: return null
        val inner = envelope["json_str"] as? String ?: return null
        val entry = MiniJson.parseObject(inner, MAX_JSON_CHARS) ?: return null
        val pageData = entry["page_data"] as? Map<*, *> ?: return null
        val aid = entry["avid"].asLong() ?: return null
        val bvid = entry["bvid"] as? String ?: return null
        val cid = pageData["cid"].asLong() ?: return null
        val page = pageData["page"].asLong()
            ?.takeIf { it in 1..MAX_PAGE }
            ?.toInt()
            ?: return null
        val completed = entry["is_completed"] as? Boolean ?: return null
        val part = (pageData["part"] as? String)?.let(::normalizePartTitle)
        return CacheEntryIdentity(bvid, aid, cid, page, completed, part)
    }

    private fun normalizePartTitle(raw: String): String? {
        val builder = StringBuilder(minOf(raw.length, MAX_PART_CHARS))
        var index = 0
        while (index < raw.length && builder.length < MAX_PART_CHARS) {
            val char = raw[index]
            when {
                char == '\t' || char == '\n' || char == '\r' -> builder.append(' ')
                char < ' ' || char == '\uFFFE' || char == '\uFFFF' -> Unit
                Character.isHighSurrogate(char) -> {
                    if (index + 1 < raw.length && Character.isLowSurrogate(raw[index + 1])) {
                        builder.append(char).append(raw[index + 1])
                        index++
                    }
                }

                Character.isLowSurrogate(char) -> Unit
                else -> builder.append(char)
            }
            index++
        }
        return builder.toString().trim().ifEmpty { null }
    }

    private fun Any?.asLong(): Long? = when (this) {
        is Long -> this
        is Int -> toLong()
        is Double -> if (isFinite() && this % 1.0 == 0.0 && this in LONG_MIN_AS_DOUBLE..LONG_MAX_AS_DOUBLE) {
            toLong()
        } else {
            null
        }

        else -> null
    }

    private val LONG_MIN_AS_DOUBLE = Long.MIN_VALUE.toDouble()
    private val LONG_MAX_AS_DOUBLE = Long.MAX_VALUE.toDouble()
}

/** One completed cached part of the requested video. */
internal data class CachedPart(
    val page: Int,
    val cid: Long,
    val aid: Long,
    val partTitle: String,
)

/**
 * Read-only listing of every cached part of one video. Returns null when the host
 * database is unavailable; individual unusable rows are skipped by the parser.
 */
internal fun interface CachePartSource {
    fun list(bvid: String): List<CacheEntryRow>?
}

/**
 * Turns raw database rows into a displayable part list.
 *
 * Rows are kept only when the stored identity matches [bvid], the entry is completed
 * and the page/cid/aid values are usable. A page with conflicting cid or aid values is
 * dropped instead of picking one arbitrarily: the resolver re-validates the exact
 * identity before any media is opened, so an ambiguous list entry must not be offered.
 */
internal fun parseCachedParts(rows: List<CacheEntryRow>, bvid: String): List<CachedPart> {
    if (bvid.isEmpty()) return emptyList()
    val byPage = LinkedHashMap<Int, MutableList<CacheEntryIdentity>>()
    rows.forEach { row ->
        val identity = CacheEntryReader.read(row.serializedEntry) ?: return@forEach
        if (identity.bvid != bvid || !identity.completed) return@forEach
        if (identity.aid <= 0L || identity.cid <= 0L) return@forEach
        byPage.getOrPut(identity.page) { mutableListOf() } += identity
    }
    return byPage.entries.mapNotNull { (page, entries) ->
        val cids = entries.map { it.cid }.toSet()
        val aids = entries.map { it.aid }.toSet()
        if (cids.size != 1 || aids.size != 1) return@mapNotNull null
        CachedPart(
            page = page,
            cid = cids.single(),
            aid = aids.single(),
            partTitle = entries.firstNotNullOfOrNull { it.partTitle } ?: fallbackPartTitle(page),
        )
    }.sortedBy { it.page }
}

/** Display name for a cached part whose stored title is missing. */
internal fun fallbackPartTitle(page: Int): String = "第${page}话"
