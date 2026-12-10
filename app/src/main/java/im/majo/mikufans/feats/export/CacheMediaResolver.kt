package im.majo.mikufans.feats.export

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.file.Files

internal data class CacheEntryRow(
    val serializedEntry: String?,
    val entryPath: String?,
)

/** Read-only access to the host download database. Return null when it is unavailable. */
internal fun interface CacheEntrySource {
    fun query(page: Int, bvid: String): List<CacheEntryRow>?
}

internal fun interface TrackClassifier {
    /** Returns the MIME type declared by the first track, or null when unreadable. */
    fun mimeOf(file: File): String?
}

/**
 * Resolves a completed host cache entry for [ExportTask] and validates every path
 * before any media is opened. The database and the cache files are only read.
 */
internal class CacheMediaResolver(
    private val source: CacheEntrySource,
    private val downloadRoot: File?,
    private val classifier: TrackClassifier,
) : ExportMediaResolver {
    override val unexpectedFailureCode = ExportErrorCode.CACHE_ACCESS_FAILED

    override fun resolve(
        task: ExportTask,
        onProgress: (RemuxProgress) -> Unit,
        checkCancelled: () -> Boolean,
    ): MediaResolution {
        if (!task.isValid()) return MediaResolution.Failure(ExportErrorCode.TASK_INVALID)
        if (task.source != ExportSource.CACHE) {
            return MediaResolution.Failure(ExportErrorCode.SOURCE_UNSUPPORTED)
        }

        val rows = runCatching { source.query(task.page, task.bvid) }.getOrNull()
            ?: return MediaResolution.Failure(ExportErrorCode.CACHE_DATABASE_MISSING)
        if (rows.size != 1) {
            return MediaResolution.Failure(ExportErrorCode.CACHE_ENTRY_NOT_UNIQUE)
        }

        val row = rows[0]
        val identity = CacheEntryReader.read(row.serializedEntry)
            ?: return MediaResolution.Failure(ExportErrorCode.CACHE_IDENTITY_MISMATCH)
        if (identity.bvid != task.bvid ||
            identity.aid != task.aid ||
            identity.cid != task.cid ||
            identity.page != task.page
        ) {
            return MediaResolution.Failure(ExportErrorCode.CACHE_IDENTITY_MISMATCH)
        }
        if (!identity.completed) {
            return MediaResolution.Failure(ExportErrorCode.CACHE_NOT_COMPLETED)
        }

        val root = downloadRoot?.absoluteFile
            ?: return MediaResolution.Failure(ExportErrorCode.CACHE_PATH_REJECTED)
        val appRoot = root.parentFile
            ?: return MediaResolution.Failure(ExportErrorCode.CACHE_PATH_REJECTED)
        if (!root.isDirectory || !isStrictlyInsideWithoutLinks(root, appRoot.absoluteFile)) {
            return MediaResolution.Failure(ExportErrorCode.CACHE_PATH_REJECTED)
        }

        val directory = row.entryPath?.let(::parseFileUri)?.absoluteFile
            ?: return MediaResolution.Failure(ExportErrorCode.CACHE_PATH_REJECTED)
        if (!directory.isDirectory || !isStrictlyInsideWithoutLinks(directory, root)) {
            return MediaResolution.Failure(ExportErrorCode.CACHE_PATH_REJECTED)
        }

        val tracks = mutableListOf<File>()
        val error = collectTracks(directory, directory, 0, intArrayOf(0), tracks)
        if (error != null) return MediaResolution.Failure(error)
        if (tracks.size != 2) return MediaResolution.Failure(ExportErrorCode.CACHE_TRACKS_MISSING)

        var video: File? = null
        var audio: File? = null
        for (track in tracks) {
            val mime = runCatching { classifier.mimeOf(track) }.getOrNull()
                ?: return MediaResolution.Failure(ExportErrorCode.CACHE_ACCESS_FAILED)
            when {
                mime.startsWith("video/") && video == null -> video = track
                mime.startsWith("audio/") && audio == null -> audio = track
                else -> return MediaResolution.Failure(ExportErrorCode.CACHE_TRACKS_MISSING)
            }
        }
        val videoFile = video ?: return MediaResolution.Failure(ExportErrorCode.CACHE_TRACKS_MISSING)
        val audioFile = audio ?: return MediaResolution.Failure(ExportErrorCode.CACHE_TRACKS_MISSING)
        return MediaResolution.Success(videoFile, audioFile, origin = MediaOrigin.CACHE)
    }

    /** @return an error code, or null when the directory contains exactly two tracks. */
    private fun collectTracks(
        directory: File,
        root: File,
        depth: Int,
        visited: IntArray,
        tracks: MutableList<File>,
    ): ExportErrorCode? {
        if (depth > MAX_DEPTH) return ExportErrorCode.CACHE_PATH_REJECTED
        val files = directory.listFiles() ?: return ExportErrorCode.CACHE_ACCESS_FAILED
        for (file in files) {
            if (++visited[0] > MAX_ENTRIES) return ExportErrorCode.CACHE_PATH_REJECTED
            if (!isStrictlyInsideWithoutLinks(file, root)) {
                return ExportErrorCode.CACHE_PATH_REJECTED
            }
            when {
                file.isDirectory -> {
                    val error = collectTracks(file, root, depth + 1, visited, tracks)
                    if (error != null) return error
                }

                file.isFile && file.name.endsWith(".m4s") -> {
                    tracks += file
                    if (tracks.size > 2) return ExportErrorCode.CACHE_TRACKS_MISSING
                }
            }
        }
        return null
    }

    private fun isStrictlyInsideWithoutLinks(candidate: File, root: File): Boolean {
        val normalizedRoot = root.toPath().normalize().toFile()
        val normalizedCandidate = candidate.toPath().normalize().toFile()
        if (normalizedCandidate == normalizedRoot) return false
        if (!normalizedCandidate.toPath().startsWith(normalizedRoot.toPath())) return false

        val canonicalRoot = runCatching { normalizedRoot.canonicalPath }.getOrNull() ?: return false
        val canonicalCandidate = runCatching { normalizedCandidate.canonicalPath }.getOrNull() ?: return false
        if (!canonicalCandidate.startsWith(canonicalRoot + File.separator)) return false

        var current: File? = normalizedCandidate
        while (current != null && current != normalizedRoot) {
            if (runCatching { Files.isSymbolicLink(current.toPath()) }.getOrDefault(true)) return false
            current = current.parentFile
        }
        return current == normalizedRoot
    }

    /**
     * Accepts only an absolute, authority-less `file:` URI whose path stays a plain
     * local path. Query strings, fragments and authorities are rejected.
     */
    private fun parseFileUri(raw: String): File? {
        if (raw.length > MAX_PATH_CHARS) return null
        if (!raw.startsWith("file:")) return null
        var remainder = raw.substring("file:".length)
        if (remainder.startsWith("//")) {
            remainder = remainder.substring(2)
            val slash = remainder.indexOf('/')
            if (slash < 0 || slash != 0) return null
            remainder = remainder.substring(slash)
        }
        if (!remainder.startsWith("/")) return null
        if (remainder.contains('?') || remainder.contains('#')) return null

        val decoded = percentDecode(remainder) ?: return null
        if (!decoded.startsWith("/")) return null
        if (decoded.any { it < ' ' }) return null
        return File(decoded)
    }

    private fun percentDecode(value: String): String? {
        val builder = StringBuilder(value.length)
        val pending = ByteArrayOutputStream()
        var index = 0
        while (index < value.length) {
            val char = value[index]
            if (char != '%') {
                if (pending.size() > 0) {
                    builder.append(decodeUtf8(pending.toByteArray()) ?: return null)
                    pending.reset()
                }
                builder.append(char)
                index++
                continue
            }
            if (index + 2 >= value.length) return null
            val high = hex(value[index + 1]) ?: return null
            val low = hex(value[index + 2]) ?: return null
            pending.write((high shl 4) or low)
            index += 3
        }
        if (pending.size() > 0) {
            builder.append(decodeUtf8(pending.toByteArray()) ?: return null)
        }
        return builder.toString()
    }

    private fun decodeUtf8(bytes: ByteArray): String? = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (ignored: CharacterCodingException) {
        null
    }

    private fun hex(char: Char): Int? = when (char) {
        in '0'..'9' -> char - '0'
        in 'a'..'f' -> char - 'a' + 10
        in 'A'..'F' -> char - 'A' + 10
        else -> null
    }

    private companion object {
        const val MAX_PATH_CHARS = 8_192
        const val MAX_DEPTH = 4
        const val MAX_ENTRIES = 128
    }
}
