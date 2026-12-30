package im.majo.mikufans.feats.export

import java.util.Locale

internal enum class ExportSource {
    CACHE,
    DIRECT,
}

internal enum class ExportStatus {
    PREPARING,
    WAITING_TARGET,
    RUNNING,
    DONE,
    FAILED,
    CANCELLED,
    INTERRUPTED,
}

internal enum class ExportErrorCode {
    TASK_INVALID,
    TASK_ALREADY_IN_PROGRESS,
    SOURCE_UNSUPPORTED,
    STORAGE_UNAVAILABLE,
    TARGET_UNAVAILABLE,
    CACHE_DATABASE_MISSING,
    CACHE_ENTRY_NOT_UNIQUE,
    CACHE_IDENTITY_MISMATCH,
    CACHE_NOT_COMPLETED,
    CACHE_PATH_REJECTED,
    CACHE_TRACKS_MISSING,
    CACHE_ACCESS_FAILED,
    SOURCE_UNREADABLE,
    TRACK_UNSUPPORTED,
    REMUX_FAILED,
    OUTPUT_TOO_LARGE,
    OUTPUT_SPACE_INSUFFICIENT,
    OUTPUT_WRITE_FAILED,

    /** No usable player reply was captured for the selected part. */
    DIRECT_REPLY_UNAVAILABLE,

    /** The captured reply belongs to a different part than the requested one. */
    DIRECT_REPLY_MISMATCH,

    /** The reply is not an ordinary video upload. */
    DIRECT_CONTENT_UNSUPPORTED,

    /** DRM-protected or preview-only content. */
    DIRECT_RESTRICTED,

    /** The reply has no representation whose address passed the media address policy. */
    DIRECT_ADDRESS_UNAVAILABLE,

    /** The public playurl fallback could not be reached or returned unusable data. */
    PUBLIC_SOURCE_UNAVAILABLE,

    /** The public playurl fallback answered with a nonzero result code. */
    PUBLIC_SOURCE_REJECTED,

    /** Host reply, public source and existing cache all failed to supply media. */
    ALL_SOURCES_UNAVAILABLE,

    /** An explicitly chosen tier was unavailable from every permitted source. */
    QUALITY_UNAVAILABLE,

    DOWNLOAD_FAILED,
    DOWNLOAD_TOO_LARGE,
}

/**
 * Immutable identity of one export job plus its current fixed state.
 *
 * The state is persisted by [ExportStateStore] as a small text document. Only the
 * video identity, the user-visible part title, timestamps and a fixed error code
 * are stored; media paths, addresses and account data are never part of it.
 */
internal data class ExportTask(
    val source: ExportSource,
    val bvid: String,
    val aid: Long,
    val cid: Long,
    val page: Int,
    val partTitle: String,
    val createdAt: Long,
    val status: ExportStatus = ExportStatus.PREPARING,
    val errorCode: ExportErrorCode? = null,
    val updatedAt: Long = createdAt,
) {
    fun isValid(): Boolean {
        if (!BVID_PATTERN.matches(bvid)) return false
        if (aid <= 0L || cid <= 0L) return false
        if (page !in 0..MAX_PAGE) return false
        // A direct download cannot know the part index from the observed repository, so
        // page 0 means "unknown part". A cached entry always has a real page number.
        if (page == 0 && source != ExportSource.DIRECT) return false
        if (createdAt <= 0L || updatedAt < createdAt) return false
        if (!isSafeTitle(partTitle)) return false
        if (status == ExportStatus.FAILED) {
            if (errorCode == null) return false
        } else if (errorCode != null) {
            return false
        }
        return true
    }

    fun canTransitionTo(next: ExportStatus): Boolean = canTransition(status, next)

    fun transition(next: ExportStatus, at: Long, error: ExportErrorCode? = null): ExportTask? {
        if (!isValid() || !canTransitionTo(next)) return null
        if (next == ExportStatus.FAILED) {
            if (error == null) return null
        } else if (error != null) {
            return null
        }
        if (at <= 0L || at < updatedAt) return null
        return copy(status = next, errorCode = error, updatedAt = at)
    }

    fun tempKey(): String =
        "${source.name.lowercase(Locale.US)}-$bvid-$aid-$cid-$page"

    fun encode(): String {
        require(isValid()) { "Invalid export task" }
        return listOf(
            "format=$FORMAT",
            "version=$VERSION",
            "source=${source.name}",
            "bvid=$bvid",
            "aid=$aid",
            "cid=$cid",
            "page=$page",
            "title=${escape(partTitle)}",
            "created=$createdAt",
            "updated=$updatedAt",
            "status=${status.name}",
            "error=${errorCode?.name ?: ""}",
        ).joinToString("\n")
    }

    companion object {
        private const val FORMAT = "mikufans-export-task"
        private const val VERSION = 1
        private const val MAX_PAGE = 100_000
        private const val MAX_TITLE_LENGTH = 512
        private const val MAX_ENCODED_LENGTH = 16_384
        internal val BVID_PATTERN = Regex("^BV[0-9A-Za-z]{10}$")
        private val KEYS = setOf(
            "format",
            "version",
            "source",
            "bvid",
            "aid",
            "cid",
            "page",
            "title",
            "created",
            "updated",
            "status",
            "error",
        )

        internal fun canTransition(from: ExportStatus, to: ExportStatus): Boolean = when (from) {
            ExportStatus.PREPARING -> to == ExportStatus.WAITING_TARGET ||
                to == ExportStatus.RUNNING ||
                to == ExportStatus.FAILED ||
                to == ExportStatus.CANCELLED ||
                to == ExportStatus.INTERRUPTED

            ExportStatus.WAITING_TARGET -> to == ExportStatus.RUNNING ||
                to == ExportStatus.FAILED ||
                to == ExportStatus.CANCELLED ||
                to == ExportStatus.INTERRUPTED

            ExportStatus.RUNNING -> to == ExportStatus.DONE ||
                to == ExportStatus.FAILED ||
                to == ExportStatus.CANCELLED ||
                to == ExportStatus.INTERRUPTED

            ExportStatus.DONE,
            ExportStatus.FAILED,
            ExportStatus.CANCELLED,
            ExportStatus.INTERRUPTED,
            -> false
        }

        /** Returns null for unknown, truncated or otherwise corrupted persisted data. */
        fun decode(raw: String?): ExportTask? {
            if (raw == null || raw.isEmpty() || raw.length > MAX_ENCODED_LENGTH) return null

            val fields = mutableMapOf<String, String>()
            for (line in raw.split('\n')) {
                if (line.isEmpty()) return null
                val separator = line.indexOf('=')
                if (separator <= 0) return null
                val key = line.substring(0, separator)
                if (key !in KEYS || fields.put(key, line.substring(separator + 1)) != null) return null
            }

            if (fields["format"] != FORMAT || fields["version"] != VERSION.toString()) return null
            val source = fields["source"]?.let { value ->
                ExportSource.entries.firstOrNull { it.name == value }
            } ?: return null
            val bvid = fields["bvid"] ?: return null
            val aid = fields["aid"]?.toPositiveLong() ?: return null
            val cid = fields["cid"]?.toPositiveLong() ?: return null
            val page = fields["page"]?.toPage() ?: return null
            val title = fields["title"]?.let(::unescape) ?: return null
            val created = fields["created"]?.toPositiveLong() ?: return null
            val updated = fields["updated"]?.toPositiveLong() ?: return null
            val status = fields["status"]?.let { value ->
                ExportStatus.entries.firstOrNull { it.name == value }
            } ?: return null
            val errorValue = fields["error"] ?: return null
            val error = if (errorValue.isEmpty()) {
                null
            } else {
                ExportErrorCode.entries.firstOrNull { it.name == errorValue } ?: return null
            }

            return ExportTask(
                source = source,
                bvid = bvid,
                aid = aid,
                cid = cid,
                page = page,
                partTitle = title,
                createdAt = created,
                status = status,
                errorCode = error,
                updatedAt = updated,
            ).takeIf { it.isValid() }
        }

        private fun isSafeTitle(value: String): Boolean {
            if (value.length > MAX_TITLE_LENGTH) return false
            var index = 0
            while (index < value.length) {
                val char = value[index]
                when {
                    char == '\t' || char == '\n' || char == '\r' -> index++
                    char < ' ' || char == '\uFFFE' || char == '\uFFFF' -> return false
                    Character.isHighSurrogate(char) -> {
                        if (index + 1 >= value.length || !Character.isLowSurrogate(value[index + 1])) return false
                        index += 2
                    }

                    Character.isLowSurrogate(char) -> return false
                    else -> index++
                }
            }
            return true
        }

        private fun escape(value: String): String = buildString(value.length) {
            value.forEach { char ->
                when (char) {
                    '\\' -> append("\\\\")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    else -> append(char)
                }
            }
        }

        private fun unescape(value: String): String? {
            val builder = StringBuilder(value.length)
            var index = 0
            while (index < value.length) {
                val char = value[index++]
                if (char != '\\') {
                    builder.append(char)
                    continue
                }
                if (index >= value.length) return null
                when (val escaped = value[index++]) {
                    '\\' -> builder.append('\\')
                    'n' -> builder.append('\n')
                    'r' -> builder.append('\r')
                    else -> return null
                }
            }
            return builder.toString()
        }

        private fun String.toPositiveLong(): Long? {
            if (!LONG_PATTERN.matches(this)) return null
            return toLongOrNull()?.takeIf { it > 0L }
        }

        private fun String.toPage(): Int? {
            if (!INT_PATTERN.matches(this)) return null
            return toIntOrNull()?.takeIf { it in 0..MAX_PAGE }
        }

        private val LONG_PATTERN = Regex("^[0-9]{1,19}$")
        private val INT_PATTERN = Regex("^[0-9]{1,9}$")
    }
}
