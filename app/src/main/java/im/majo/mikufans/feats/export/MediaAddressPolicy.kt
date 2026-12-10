package im.majo.mikufans.feats.export

import java.net.URI
import java.util.Locale

/**
 * Normalises and filters DASH media addresses taken from the host player reply.
 *
 * The Android 11 observations for International 3.20.4 showed that the reply does not
 * provide uniformly well-formed addresses: the video base address was plain `http` and
 * an audio address did not carry the expected host at all (see the task's
 * `research/direct-runtime.md`). Nothing here trusts the shape of the input.
 *
 * Decisions recorded in code:
 * - `http://` is upgraded to `https://` instead of being rejected. The only source of
 *   these addresses is the host's own playback reply, and refusing every plain-http
 *   address would disable the observed video representation. No plaintext request is
 *   ever made: the rewritten value is parsed again and must still pass every check.
 * - Protocol-relative `//host/path` values get `https:` prepended.
 * - Only the hosts in [ALLOWED_HOST_SUFFIXES] are accepted. The list is intentionally
 *   narrower than "whatever the CDN returned": an address that does not match fails the
 *   export with [ExportErrorCode.DIRECT_ADDRESS_UNAVAILABLE] and the observed domain is
 *   added only after real device evidence. `bilivideo.com` covers the observed
 *   `*.bilivideo.com` media hosts; `bilivideo.cn` and `biliapi.net` are further Bilibili
 *   domains a reply may name but have not been observed serving media on this host yet.
 * - Ports other than the default and 443 are rejected, as are user info, fragments and
 *   non-media hosts, so a redirect or a malformed value cannot point the download at an
 *   unrelated server.
 */
internal object MediaAddressPolicy {
    const val MAX_ADDRESS_LENGTH = 4_096
    const val MAX_ADDRESSES = 8

    private const val HTTPS = "https://"
    private const val HTTP_PREFIX = "http://"
    private const val HTTPS_PREFIX = "https://"

    private val ALLOWED_HOST_SUFFIXES = listOf(
        "bilivideo.com",
        "bilivideo.cn",
        "biliapi.net",
    )

    /**
     * Hosts a signed media address may redirect to. The 3.20.4 player reply points the
     * download at `*.bilivideo.com`, which answers with a 302 to the observed
     * `zz10.yirujs.com` mirror; blocking it made every direct download fail. Only
     * redirect hops may use this list, never a base address from the reply, and the
     * request still carries no account cookie.
     */
    private val ALLOWED_REDIRECT_SUFFIXES = listOf(
        "yirujs.com",
    )

    /** Returns the canonical https URL, or null when the value is unusable. */
    fun normalize(raw: String?, redirect: Boolean = false): String? {
        if (raw == null) return null
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_ADDRESS_LENGTH) return null
        if (trimmed.any { it < ' ' }) return null

        val upgraded = when {
            trimmed.startsWith("//") -> HTTPS + trimmed.substring(2)
            trimmed.startsWith(HTTP_PREFIX, ignoreCase = true) -> HTTPS + trimmed.substring(HTTP_PREFIX.length)
            trimmed.startsWith(HTTPS_PREFIX, ignoreCase = true) -> HTTPS + trimmed.substring(HTTPS_PREFIX.length)
            else -> return null
        }

        val uri = runCatching { URI(upgraded) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        if (uri.rawUserInfo != null) return null
        val host = uri.host?.lowercase(Locale.US) ?: return null
        if (host.isEmpty() || host.endsWith(".")) return null
        if (uri.port != -1 && uri.port != 443) return null
        if (!hostAllowed(host, redirect)) return null
        val path = uri.rawPath ?: return null
        if (!path.startsWith("/")) return null

        return buildString(upgraded.length) {
            append(HTTPS).append(host).append(path)
            uri.rawQuery?.let { query -> append('?').append(query) }
        }
    }

    /**
     * Resolves one redirect hop, keeping the whitelist for the new target.
     *
     * Relative locations are resolved against [baseUrl] first, so a redirect can never
     * leave the media hosts by way of a scheme-relative or absolute value.
     */
    fun normalizeRedirect(baseUrl: String, location: String?): String? {
        if (location == null) return null
        val trimmed = location.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_ADDRESS_LENGTH) return null
        val resolved = runCatching { URI(baseUrl).resolve(trimmed).toString() }.getOrNull() ?: return null
        return normalize(resolved, redirect = true)
    }

    private fun hostAllowed(host: String, redirect: Boolean): Boolean {
        val suffixes = if (redirect) ALLOWED_HOST_SUFFIXES + ALLOWED_REDIRECT_SUFFIXES else ALLOWED_HOST_SUFFIXES
        return suffixes.any { suffix -> host == suffix || host.endsWith(".$suffix") }
    }

    /** Normalises in order and drops duplicates while keeping the first occurrence. */
    fun normalizeAll(baseUrl: String?, backupUrls: List<String>): List<String> {
        val result = LinkedHashSet<String>(minOf(backupUrls.size + 1, MAX_ADDRESSES))
        normalize(baseUrl)?.let(result::add)
        for (backup in backupUrls) {
            if (result.size >= MAX_ADDRESSES) break
            normalize(backup)?.let(result::add)
        }
        return result.toList()
    }

    fun isAllowedHost(host: String): Boolean = hostAllowed(host.lowercase(Locale.US), redirect = false)
}
