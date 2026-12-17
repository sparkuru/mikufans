package im.majo.mikufans.feats.hook

import android.net.Uri
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

internal object ShareLinkPurifier {
    fun purifyClipboardText(text: String, transformAv: Boolean): String =
        purifyClipboardText(text, transformAv, ::requestShortLinkRedirect)

    internal fun purifyClipboardText(
        text: String,
        transformAv: Boolean,
        redirect: (String) -> String?,
    ): String =
        if (OriginalCopyGuard.isDynamicLink()) text else purifyText(text, transformAv, redirect)

    fun purifyText(text: String, transformAv: Boolean): String =
        purifyText(text, transformAv, ::requestShortLinkRedirect)

    internal fun purifyText(
        text: String,
        transformAv: Boolean,
        redirect: (String) -> String?,
    ): String =
        URL_REGEX.replace(text) { match ->
            val raw = match.value
            val suffix = raw.takeLastWhile { it in TRAILING_PUNCTUATION }
            val url = raw.dropLast(suffix.length)
            purifyLink(url, transformAv, redirect) + suffix
        }

    fun purifyLink(url: String, transformAv: Boolean): String =
        purifyLink(url, transformAv, ::requestShortLinkRedirect)

    internal fun purifyLink(
        url: String,
        transformAv: Boolean,
        redirect: (String) -> String?,
    ): String {
        val normalized = url.trim()
        if (normalized.isEmpty()) return url
        if (!normalized.isBilibiliShortLink()) return transformUrl(normalized, transformAv)
        val resolved = resolveShortLink(normalized, redirect) ?: return url
        return transformUrl(resolved, transformAv, Uri.parse(normalized))
    }

    private fun resolveShortLink(url: String, redirect: (String) -> String?): String? {
        val requestUrl = url.withoutQueryAndFragment()
        return runCatching {
            val location = redirect(requestUrl)?.trim()?.takeIf { it.isNotEmpty() }
                ?: return@runCatching null
            val result = URL(URL(requestUrl), location)
            if (result.protocol !in setOf("http", "https") || result.host.isBlank()) {
                return@runCatching null
            }
            result.toString().takeUnless { it.isBilibiliShortLink() }
        }.getOrNull()
    }

    private fun requestShortLinkRedirect(requestUrl: String): String? {
        val conn = (URL(requestUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = false
            connectTimeout = REDIRECT_TIMEOUT_MS
            readTimeout = REDIRECT_TIMEOUT_MS
        }
        return try {
            conn.connect()
            if (conn.responseCode in REDIRECT_STATUS_CODES) conn.getHeaderField("Location") else null
        } finally {
            conn.disconnect()
        }
    }

    private fun transformUrl(url: String, transformAv: Boolean, shortLink: Uri? = null): String {
        val target = runCatching { Uri.parse(url) }.getOrNull() ?: return url
        val host = target.host?.lowercase(Locale.ROOT).orEmpty()
        if (!host.isBilibiliHost()) return url

        val bv = target.pathSegments.firstOrNull { it.isBvId() }
        val av = bv?.takeIf { transformAv }?.let { "av${bv2av(it)}" }
        val builder = target.buildUpon()
            .clearQuery()
            .fragment(null)

        if (av != null) {
            builder.encodedPath(target.encodedPath.orEmpty().replace(bv, av))
        }

        appendAllowedQuery(target, builder, shortLink)
        builder.appendQueryParameter(UNIQUE_KEY, SHARE_UNIQUE_KEY)
        return builder.build().toString()
    }

    private fun appendAllowedQuery(source: Uri, target: Uri.Builder, shortLink: Uri?) {
        fun Uri.parameter(key: String): String? = getQueryParameter(key)?.takeIf { it.isNotBlank() }

        val page = shortLink?.parameter(PAGE) ?: source.parameter(PAGE)
        val shortTime = shortLink?.parameter(TIME)
        val shortProgress = shortLink?.parameter(START_PROGRESS)
        val useShortTime = shortTime != null || shortProgress != null
        val time = if (useShortTime) shortTime else source.parameter(TIME)
        val progress = if (useShortTime) shortProgress else source.parameter(START_PROGRESS)

        page?.let { target.appendQueryParameter(PAGE, it) }
        time?.let { target.appendQueryParameter(TIME, it) }
        // International 3.20.4 ignores t alone on video deep links. Derive its
        // millisecond locator only from the selected time source, never a stale redirect.
        if (progress == null && time != null && VIDEO_PATH.matches(source.path.orEmpty())) {
            time.toLongOrNull()?.takeIf { it in 0L..(Int.MAX_VALUE / 1000L) }?.let { seconds ->
                target.appendQueryParameter(START_PROGRESS, (seconds * 1000L).toString())
            }
        }
        progress?.let {
            target.appendQueryParameter(START_PROGRESS, it)
            if (time == null) {
                it.toLongOrNull()?.let { milliseconds ->
                    target.appendQueryParameter(TIME, (milliseconds / 1000L).toString())
                }
            }
        }
    }

    private fun String.isBilibiliShortLink(): Boolean {
        val host = runCatching { Uri.parse(this).host?.lowercase(Locale.ROOT) }.getOrNull()
        return host == "b23.tv" || host == "bili2233.cn"
    }

    private fun String.withoutQueryAndFragment(): String =
        runCatching { Uri.parse(this).buildUpon().query(null).fragment(null).build().toString() }
            .getOrDefault(this)

    private fun String.isBilibiliHost(): Boolean =
        this == "bilibili.com" || endsWith(".bilibili.com")

    private fun String.isBvId(): Boolean =
        length == BV_ID_LENGTH && startsWith("BV") && all { it.isLetterOrDigit() }

    private fun bv2av(bv: String): Long {
        var result = 0L
        BV_POSITIONS.forEachIndexed { index, position ->
            result += (BV_TABLE[bv[position]] ?: 0) * pow58(index)
        }
        return result.and(BV_MASK).xor(BV_XOR)
    }

    private fun pow58(index: Int): Long {
        var result = 1L
        repeat(index) { result *= 58L }
        return result
    }

    private val VIDEO_PATH = Regex("/video/(?:BV[A-Za-z0-9]{10}|av[0-9]+)/?")
    private const val REDIRECT_TIMEOUT_MS = 5000
    private const val BV_ID_LENGTH = 12
    private const val BV_MASK = 2251799813685247L
    private const val BV_XOR = 23442827791579L
    private const val UNIQUE_KEY = "unique_k"
    private const val SHARE_UNIQUE_KEY = "2333"
    private const val PAGE = "p"
    private const val START_PROGRESS = "start_progress"
    private const val TIME = "t"

    private val URL_REGEX = Regex("""https?://\S+""")
    private val REDIRECT_STATUS_CODES = setOf(
        HttpURLConnection.HTTP_MOVED_PERM,
        HttpURLConnection.HTTP_MOVED_TEMP,
        HttpURLConnection.HTTP_SEE_OTHER,
        307,
        308,
    )
    private val TRAILING_PUNCTUATION = setOf(
        ')',
        ']',
        '}',
        '>',
        ',',
        '.',
        ';',
        ':',
        '!',
        '?',
        '，',
        '。',
        '；',
        '：',
        '！',
        '？',
        '、',
        '「',
        '」',
        '（',
        '）',
    )
    private val BV_POSITIONS = intArrayOf(11, 10, 3, 8, 4, 6, 5, 7, 9)
    private val BV_TABLE = HashMap<Char, Int>().apply {
        "FcwAPNKTMug3GV5Lj7EJnHpWsx4tb8haYeviqBz6rkCy12mUSDQX9RdoZf"
            .forEachIndexed { index, char -> this[char] = index }
    }
}

