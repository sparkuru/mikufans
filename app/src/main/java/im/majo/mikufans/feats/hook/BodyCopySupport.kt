package im.majo.mikufans.feats.hook

import java.net.URI
import java.util.Locale

/**
 * Text helpers shared by the body-copy entry points. They never rewrite the
 * displayed text: the dialog shows and copies the host's complete original.
 */
internal fun shouldBypassBodyCopy(text: CharSequence): Boolean {
    val value = text.toString().trim()
    if (value.isEmpty()) return true
    if (BV_ID_REGEX.matches(value)) return true
    if (isTitledBilibiliShare(value)) return true
    if (SINGLE_URI_REGEX.matches(value)) return true
    return (value.startsWith("http://") || value.startsWith("https://")) &&
        SHARE_LINK_HOSTS.any { value.contains(it, ignoreCase = true) }
}

internal fun selectedText(text: CharSequence, start: Int, end: Int): String? {
    val from = minOf(start, end)
    val to = maxOf(start, end)
    if (from < 0 || to > text.length || from >= to) return null
    return text.subSequence(from, to).toString()
}

internal fun isTitledBilibiliShare(text: String): Boolean {
    val url = TITLED_SHARE_LINK.find(text)?.groupValues?.get(1) ?: return false
    val host = runCatching { URI(url).host?.lowercase(Locale.ROOT) }.getOrNull() ?: return false
    return host == "b23.tv" || host == "bili2233.cn" ||
        host == "bilibili.com" || host.endsWith(".bilibili.com")
}

private val TITLED_SHARE_LINK = Regex("""^【[^\n]*】\s+(https?://\S+)\s*$""")
private val BV_ID_REGEX = Regex("""BV[a-zA-Z0-9]{10}""")
private val SINGLE_URI_REGEX =
    Regex("""(?:https?|bilibili|bili|abiliav|bilibili\.oauth)://\S+""")
private val SHARE_LINK_HOSTS = listOf("bilibili.com", "b23.tv", "bili2233.cn")
