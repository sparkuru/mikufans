package im.majo.mikufans.feats.export

import im.majo.mikufans.feats.callMethod

/**
 * One DASH representation as read from the host player reply.
 *
 * Only the whitelisted fields needed to choose and fetch a track are kept. Addresses
 * stay in memory only: they are signed, short-lived values and never reach a log or the
 * persisted task state.
 */
internal data class DashMedia(
    val id: Int,
    val codecid: Int,
    val bandwidth: Long,
    val baseUrl: String,
    val backupUrls: List<String>,
    val codecs: String? = null,
)

/**
 * Bounded, read-only copy of the reply captured from the host player.
 *
 * The capture accepts only the observed `PlayViewUniteReply` fields: play arc identity
 * and content kind, DRM/preview flags, and the DASH representation lists. A missing
 * required field makes the whole capture fail, so a partially read reply is never used to
 * pick a track; a representation with an unusable id, address or field is dropped instead.
 * Addresses stay in memory only.
 */
internal data class DirectPlaybackReply(
    val aid: Long,
    val cid: Long,
    val videoType: String,
    val drmTechType: Int,
    val preview: Boolean,
    val quality: Int,
    val videos: List<DashMedia>,
    val audios: List<DashMedia>,
    val capturedAt: Long,
) {
    val isOrdinaryUgc: Boolean get() = videoType == BIZ_TYPE_UGC

    companion object {
        /** Observed `BizType` name for an ordinary user upload. */
        const val BIZ_TYPE_UGC = "BIZ_TYPE_UGC"

        private const val MAX_REPRESENTATIONS = 64
        private const val MAX_TYPE_CHARS = 64

        /**
         * Reads one reply object. [now] becomes its capture timestamp so callers can
         * apply an age limit without a second clock source.
         */
        fun capture(reply: Any?, now: Long): DirectPlaybackReply? {
            if (reply == null) return null
            val arc = reply.member("getPlayArc") ?: return null
            val vod = reply.member("getVodInfo") ?: return null

            val aid = arc.member("getAid").asLong()?.takeIf { it > 0L } ?: return null
            val cid = arc.member("getCid").asLong()?.takeIf { it > 0L } ?: return null
            val videoType = enumName(arc.member("getVideoType"))
                ?.takeIf { it.length <= MAX_TYPE_CHARS }
                ?: return null
            val drmTechType = drmValue(arc) ?: return null
            val preview = arc.member("getIsPreview").asBoolean() ?: return null
            val quality = vod.member("getQuality").asInt() ?: 0

            val videos = representations(
                vod = vod,
                listAccessor = "getStreamListList",
                idOf = { item, wrapper ->
                    // `DashVideo` carries no id: the observed reply puts the quality id on
                    // the wrapping `Stream.stream_info`, while a raw `DashItem` has its own.
                    item.member("getId").asInt()
                        ?: wrapper.member("getStreamInfo")?.member("getQuality")?.asInt()
                },
            ) { stream ->
                // The observed reply wraps each DASH video in a `Stream`; a list of raw
                // DASH items is unwrapped to itself.
                (stream.member("getDashVideo") ?: stream)
                    .takeIf { it.member("getBaseUrl") != null }
            } ?: return null
            val audios = representations(
                vod = vod,
                listAccessor = "getDashAudioList",
                idOf = { item, _ -> item.member("getId").asInt() },
            ) { item -> item } ?: return null

            return DirectPlaybackReply(
                aid = aid,
                cid = cid,
                videoType = videoType,
                drmTechType = drmTechType,
                preview = preview,
                quality = quality,
                videos = videos,
                audios = audios,
                capturedAt = now,
            )
        }

        private fun representations(
            vod: Any,
            listAccessor: String,
            idOf: (item: Any, wrapper: Any) -> Int?,
            unwrap: (Any) -> Any?,
        ): List<DashMedia>? {
            val raw = vod.member(listAccessor) as? List<*> ?: return null
            if (raw.size > MAX_REPRESENTATIONS) return null
            val result = ArrayList<DashMedia>(raw.size)
            for (element in raw) {
                val wrapper = element ?: continue
                val item = unwrap(wrapper) ?: continue
                // A representation without a positive quality id cannot be labelled or
                // matched to the reply's own quality, so it is treated as malformed.
                val id = idOf(item, wrapper)?.takeIf { it > 0 } ?: continue
                val codecid = item.member("getCodecid").asInt() ?: 0
                val bandwidth = item.member("getBandwidth").asLong() ?: 0L
                val baseUrl = item.member("getBaseUrl") as? String ?: continue
                // The reply is host data; an oversized value is not usable and must not be
                // retained in the in-memory cache.
                if (baseUrl.length > MediaAddressPolicy.MAX_ADDRESS_LENGTH) continue
                val backups = (item.member("getBackupUrlList") as? List<*>)
                    .orEmpty()
                    .filterIsInstance<String>()
                    .filter { it.length <= MediaAddressPolicy.MAX_ADDRESS_LENGTH }
                    .take(MediaAddressPolicy.MAX_ADDRESSES)
                result += DashMedia(
                    id = id,
                    codecid = codecid,
                    bandwidth = bandwidth,
                    baseUrl = baseUrl,
                    backupUrls = backups,
                    codecs = (item.member("getCodecs") as? String)?.take(128),
                )
            }
            return result
        }

        private fun enumName(value: Any?): String? = when {
            value == null -> null
            value is Enum<*> -> value.name
            else -> runCatching { value.javaClass.getMethod("name").invoke(value) as? String }.getOrNull()
        }

        /** Reads the DRM marker either as an int field or as its enum form. */
        private fun drmValue(arc: Any): Int? =
            (arc.member("getDrmTechTypeValue") as? Number)?.toInt()
                ?: runCatching {
                    val type = arc.member("getDrmTechType") ?: return null
                    val value = type.javaClass.getMethod("getValue").invoke(type) as? Number
                    value?.toInt()
                }.getOrNull()
    }
}

/** Supplies the most recent captured reply for one part. */
internal fun interface PlaybackReplySource {
    fun find(aid: Long, cid: Long): DirectPlaybackReply?
}

/**
 * Small access-order cache of captured replies.
 *
 * Entries are limited by count and age so a long session cannot grow without bound and
 * an expired reply is not used to start a download with stale signed addresses. The
 * cache is process-local and holds no on-disk state.
 */
internal class PlaybackReplyCache(
    private val maxReplies: Int = MAX_REPLIES,
    private val maxAgeMs: Long = MAX_AGE_MS,
    private val clock: () -> Long = System::currentTimeMillis,
) : PlaybackReplySource {
    private val entries = object : LinkedHashMap<String, DirectPlaybackReply>(maxReplies, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, DirectPlaybackReply>?): Boolean =
            size > maxReplies
    }

    @Synchronized
    fun put(reply: DirectPlaybackReply) {
        entries[key(reply.aid, reply.cid)] = reply
    }

    @Synchronized
    override fun find(aid: Long, cid: Long): DirectPlaybackReply? {
        if (aid <= 0L || cid <= 0L) return null
        val key = key(aid, cid)
        val reply = entries[key] ?: return null
        val age = clock() - reply.capturedAt
        if (age < 0L || age > maxAgeMs) {
            entries.remove(key)
            return null
        }
        return reply
    }

    private fun key(aid: Long, cid: Long): String = "$aid:$cid"

    private companion object {
        const val MAX_REPLIES = 8
        const val MAX_AGE_MS = 10L * 60L * 1000L
    }
}

/** Process-wide reply cache used by the host hook and the direct downloader. */
internal object DirectPlaybackReplies {
    val process = PlaybackReplyCache()
}

private fun Any?.member(name: String): Any? =
    if (this == null) null else runCatching { callMethod(name) }.getOrNull()

private fun Any?.asLong(): Long? = when (this) {
    is Number -> toLong()
    is String -> toLongOrNull()
    else -> null
}

private fun Any?.asInt(): Int? = when (this) {
    is Number -> toInt()
    is String -> toIntOrNull()
    else -> null
}

private fun Any?.asBoolean(): Boolean? = when (this) {
    is Boolean -> this
    is Number -> this != 0
    else -> null
}
