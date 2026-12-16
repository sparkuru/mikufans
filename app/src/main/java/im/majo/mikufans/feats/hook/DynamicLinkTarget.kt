package im.majo.mikufans.feats.hook

import java.net.IDN
import java.net.URI
import java.util.Locale

internal enum class DynamicLinkTarget {
    BILIBILI,
    EXTERNAL,
    UNKNOWN,
}

internal fun classifyDynamicLink(raw: String?): DynamicLinkTarget {
    if (raw.isNullOrEmpty()) return DynamicLinkTarget.UNKNOWN
    val uri = runCatching { URI(raw) }.getOrNull() ?: return DynamicLinkTarget.UNKNOWN
    val scheme = uri.scheme?.lowercase(Locale.ROOT)
    if (scheme == "bilibili" || scheme == "bili" || scheme == "abiliav" || scheme == "bilibili.oauth") {
        return DynamicLinkTarget.BILIBILI
    }
    if (scheme in AMBIGUOUS_BILIBILI_SCHEMES) return DynamicLinkTarget.UNKNOWN
    if (scheme == "intent") return classifyIntentLink(raw, uri)
    if (scheme == "android-app") return classifyAndroidAppLink(raw, uri)

    if (scheme == null && !raw.startsWith("//")) return DynamicLinkTarget.UNKNOWN
    if (scheme in AMBIGUOUS_SCHEMES) return DynamicLinkTarget.UNKNOWN

    if (scheme == null || scheme in NETWORK_SCHEMES) {
        val host = networkHost(uri) ?: return DynamicLinkTarget.UNKNOWN
        return if (
            BILIBILI_HOSTS.any { host == it || host.endsWith(".$it") } ||
            host in BILIBILI_EXACT_HOSTS ||
            (host in BILIBILI_VIDEO_HOSTS && uri.path?.startsWith("/video/") == true)
        ) {
            DynamicLinkTarget.BILIBILI
        } else {
            DynamicLinkTarget.EXTERNAL
        }
    }

    return if (uri.rawSchemeSpecificPart.isNullOrBlank()) DynamicLinkTarget.UNKNOWN else DynamicLinkTarget.EXTERNAL
}

// Follow the data URI reconstructed by Android's Intent.parseUri, without launching it.
// Unknown or conflicting intent fields remain with the host for normal handling.
private fun classifyIntentLink(raw: String, uri: URI): DynamicLinkTarget {
    if (!raw.startsWith("intent:")) return DynamicLinkTarget.UNKNOWN
    val fields = intentFields(uri.rawFragment) ?: return DynamicLinkTarget.UNKNOWN
    val scheme = fields.scheme ?: return DynamicLinkTarget.UNKNOWN
    val data = raw.substring(7, raw.lastIndexOf('#'))
    return classifyWrappedData(scheme, data)
}

private fun classifyAndroidAppLink(raw: String, uri: URI): DynamicLinkTarget {
    if (!raw.startsWith("android-app://")) return DynamicLinkTarget.UNKNOWN
    if (!PACKAGE_NAME.matches(uri.rawAuthority ?: return DynamicLinkTarget.UNKNOWN)) return DynamicLinkTarget.UNKNOWN
    val fragment = uri.rawFragment
    if (fragment != null && fragment.startsWith("Intent;")) {
        val fields = intentFields(fragment) ?: return DynamicLinkTarget.UNKNOWN
        if (fields.scheme != null) return DynamicLinkTarget.UNKNOWN
    }

    // AOSP extracts the authority only if a slash follows it. A package alone,
    // a scheme alone, or an authority without that slash is not a clear target.
    val parts = (uri.rawPath ?: return DynamicLinkTarget.UNKNOWN).split('/', limit = 4)
    if (parts.size != 4 || parts[0].isNotEmpty() || parts[2].isEmpty()) return DynamicLinkTarget.UNKNOWN
    if (!URI_SCHEME.matches(parts[1])) return DynamicLinkTarget.UNKNOWN
    return classifyWrappedData(parts[1], "//${parts[2]}/${parts[3]}")
}

private fun classifyWrappedData(scheme: String, data: String): DynamicLinkTarget {
    val normalized = scheme.lowercase(Locale.ROOT)
    if (normalized == "intent" || normalized == "android-app") return DynamicLinkTarget.UNKNOWN
    return classifyDynamicLink("$scheme:$data")
}

private data class IntentFields(val scheme: String?)

private fun intentFields(fragment: String?): IntentFields? {
    if (fragment == null || !fragment.startsWith("Intent;")) return null
    val body = when {
        fragment == "Intent;end" -> ""
        fragment.endsWith(";end") -> fragment.substring(7, fragment.length - 4)
        else -> return null
    }
    var scheme: String? = null
    val seen = mutableSetOf<String>()
    if (body.isEmpty()) return IntentFields(null)
    for (field in body.split(';')) {
        val separator = field.indexOf('=')
        if (separator <= 0) return null
        val key = field.substring(0, separator)
        val value = field.substring(separator + 1)
        if (key != "category" && !seen.add(key)) return null
        when {
            key == "scheme" -> {
                if (!URI_SCHEME.matches(value)) return null
                scheme = value
            }
            key == "package" -> if (!PACKAGE_NAME.matches(value)) return null
            key in STRING_INTENT_FIELDS -> if (value.isEmpty()) return null
            key == "launchFlags" -> if (runCatching { Integer.decode(value) }.isFailure) return null
            key.startsWith("S.") && key.length > 2 -> Unit
            else -> return null
        }
    }
    return IntentFields(scheme)
}

private fun networkHost(uri: URI): String? {
    val authority = uri.rawAuthority ?: return null
    if (authority.count { it == '@' } > 1) return null
    val hostAndPort = authority.substringAfterLast('@')
    val host: String
    val port: String?
    if (hostAndPort.startsWith("[")) {
        val end = hostAndPort.indexOf(']')
        if (end < 0) return null
        host = uri.host ?: return null
        val suffix = hostAndPort.substring(end + 1)
        if (suffix.isNotEmpty() && !suffix.startsWith(":")) return null
        port = suffix.takeIf { it.isNotEmpty() }?.substring(1)
    } else {
        if (hostAndPort.count { it == ':' } > 1) return null
        host = hostAndPort.substringBefore(':')
        port = if (':' in hostAndPort) hostAndPort.substringAfter(':') else null
    }
    if (port != null && (port.isEmpty() || port.any { !it.isDigit() } || port.toIntOrNull() !in 0..65535)) return null
    if (hostAndPort.startsWith("[")) return host.lowercase(Locale.ROOT)
    if (host.isEmpty() || '%' in host) return null
    val normalized = runCatching { IDN.toASCII(host, IDN.USE_STD3_ASCII_RULES).lowercase(Locale.ROOT) }
        .getOrNull() ?: return null
    if (normalized.endsWith("..")) return null
    return normalized.removeSuffix(".").takeIf { it.isNotEmpty() }
}

internal fun copyDynamicExternalLinkIfEligible(
    raw: String?,
    enabled: Boolean,
    copy: (String) -> Unit,
): Boolean {
    if (!enabled || raw == null || classifyDynamicLink(raw) != DynamicLinkTarget.EXTERNAL) return false
    return runCatching { copy(raw) }.isSuccess
}

internal fun <T : Any> readDynamicLinkTarget(
    nodeType: Int,
    readDescriptionUri: () -> String?,
    readGoods: () -> T?,
    readGoodsUri: (T) -> String?,
): String? = runCatching {
    if (nodeType == 6) {
        val goods = readGoods()
        if (goods == null) readDescriptionUri() else readGoodsUri(goods)
    } else {
        readDescriptionUri()
    }
}.getOrNull()

private val BILIBILI_HOSTS = setOf(
    "bilibili.com",
    "bilibili.tv",
    "b23.tv",
    "bili2233.cn",
)
private val BILIBILI_EXACT_HOSTS = setOf("bili22.cn", "bili23.cn", "bili33.cn")
private val BILIBILI_VIDEO_HOSTS = setOf(
    "bilibili.cn",
    "www.bilibili.cn",
    "m.acg.tv",
    "bilibili.kankanews.com",
    "bilibili.smgbb.cn",
)
private val NETWORK_SCHEMES = setOf("http", "https", "ftp")
private val AMBIGUOUS_SCHEMES = setOf("content", "data", "file", "javascript")
private val AMBIGUOUS_BILIBILI_SCHEMES = setOf("bilibiliapp", "bili-intl")
private val URI_SCHEME = Regex("[A-Za-z][A-Za-z0-9+.-]*")
private val PACKAGE_NAME = Regex("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+")
private val STRING_INTENT_FIELDS = setOf("action", "category", "type", "identifier", "component", "sourceBounds")

internal fun commentGoodsUrl(app: String?, web: String?, original: String?): String? {
    val candidates = listOfNotNull(web, app, original)
    return candidates.firstOrNull {
        (it.startsWith("https://") || it.startsWith("http://")) && classifyDynamicLink(it) == DynamicLinkTarget.EXTERNAL
    } ?: candidates.firstOrNull {
        (it.startsWith("https://") || it.startsWith("http://")) && classifyDynamicLink(it) == DynamicLinkTarget.BILIBILI
    } ?: candidates.firstOrNull { isMallRoute(runCatching { URI(it) }.getOrNull()) }
}

private fun isMallRoute(uri: URI?): Boolean =
    uri != null && uri.scheme.equals("bilibili", ignoreCase = true) && uri.rawAuthority.equals("mall", ignoreCase = true)

private val LONG_PRESS_WEB_HOSTS = BILIBILI_EXACT_HOSTS + setOf(
    "b23.tv", "bili2233.cn", "mall.bilibili.com", "show.bilibili.com", "gaoneng.bilibili.com",
)

// Keep short taps under the host's control. Never resolve a short link to guess its destination.
internal fun longPressTarget(vararg candidates: String?): String? {
    var mallRoute: String? = null
    for (candidate in candidates) {
        val raw = candidate ?: continue
        when (classifyDynamicLink(raw)) {
            DynamicLinkTarget.UNKNOWN -> continue
            DynamicLinkTarget.EXTERNAL -> return raw
            DynamicLinkTarget.BILIBILI -> {
                val uri = URI(raw)
                when (uri.scheme?.lowercase(Locale.ROOT)) {
                    "bilibili" -> if (isMallRoute(uri) && mallRoute == null) {
                        mallRoute = raw
                    }
                    null, "http", "https" -> if (networkHost(uri) in LONG_PRESS_WEB_HOSTS) return raw
                }
            }
        }
    }
    return mallRoute
}
