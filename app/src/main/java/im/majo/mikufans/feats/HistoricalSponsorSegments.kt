package im.majo.mikufans.feats

import android.text.Editable
import android.text.Html
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import org.json.JSONObject
import org.xml.sax.XMLReader
import java.util.concurrent.TimeUnit

/** BSB Browser exposes a snapshot without the original segment CID. */
internal class HistoricalSponsorSegments(
    client: OkHttpClient,
    private val metadataUrl: String = "https://api.bilibili.com/x/web-interface/view",
    private val browserUrl: String = "https://browser.bsbsb.top/video/",
    private val requestAllowed: () -> Boolean = { true },
) {
    private val client = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .callTimeout(10, TimeUnit.SECONDS)
        .build()

    fun fetch(bvid: String, cid: String): BilibiliSponsorBlock.FetchResult {
        if (!requestAllowed() || !BVID.matches(bvid) || cid.toLongOrNull()?.let { it > 0 } != true) return failed()
        return try {
            when (checkCurrentVideo(bvid, cid)) {
                Eligibility.INELIGIBLE -> empty()
                Eligibility.FAILED -> failed()
                Eligibility.ELIGIBLE -> fetchPages(bvid)
            }
        } catch (_: Exception) {
            failed()
        }
    }

    private fun checkCurrentVideo(bvid: String, cid: String): Eligibility {
        val body = get("$metadataUrl?bvid=$bvid", MAX_METADATA_BYTES) ?: return Eligibility.FAILED
        val payload = JSONObject(body)
        if (payload.optInt("code", -1) != 0) return Eligibility.FAILED
        val video = payload.optJSONObject("data") ?: return Eligibility.FAILED
        if (video.optString("bvid") != bvid) return Eligibility.FAILED
        val pages = video.optJSONArray("pages") ?: return Eligibility.FAILED
        val count = video.optInt("videos", -1)
        if (count <= 0 || pages.length() != count) return Eligibility.FAILED
        if (count != 1) return Eligibility.INELIGIBLE
        val page = pages.optJSONObject(0) ?: return Eligibility.FAILED
        if (page.optInt("page", -1) != 1) return Eligibility.FAILED
        val activeCid = cid.toLong()
        val videoCid = video.optLong("cid", -1)
        val pageCid = page.optLong("cid", -1)
        if (videoCid <= 0 || pageCid <= 0) return Eligibility.FAILED
        return if (videoCid == activeCid && pageCid == activeCid) Eligibility.ELIGIBLE else Eligibility.INELIGIBLE
    }

    private fun fetchPages(bvid: String): BilibiliSponsorBlock.FetchResult {
        val segments = mutableListOf<BilibiliSponsorBlock.Segment>()
        val uuids = mutableSetOf<String>()
        var total = -1
        var pageNumber = 1
        var pageCount = 1
        while (pageNumber <= pageCount) {
            if (!requestAllowed()) return failed()
            val url = "$browserUrl$bvid/?actiontype=skip&votes_min=0&sort=uuid&page=$pageNumber"
            val html = get(url, MAX_PAGE_BYTES) ?: return failed()
            val page = parsePage(html, bvid) ?: return failed()
            if (total == -1) {
                total = page.total
                if (total > PAGE_SIZE * MAX_PAGES) return failed()
                pageCount = maxOf(1, (total + PAGE_SIZE - 1) / PAGE_SIZE)
            }
            val expectedRows = minOf(PAGE_SIZE, (total - (pageNumber - 1) * PAGE_SIZE).coerceAtLeast(0))
            if (page.total != total || page.rows.size != expectedRows) return failed()
            for (row in page.rows) {
                val uuid = UUID.find(row[8].trim())?.value ?: return failed()
                if (!uuids.add(uuid.lowercase())) return failed()
                row.toSegment(uuid)?.let(segments::add)
            }
            pageNumber++
        }
        if (uuids.size != total) return failed()
        return if (segments.isEmpty()) empty() else BilibiliSponsorBlock.FetchResult(
            BilibiliSponsorBlock.FetchStatus.SUCCESS,
            segments.sortedBy { it.segment[0] },
        )
    }

    private fun get(url: String, maxBytes: Long): String? {
        val request = Request.Builder()
            .url(url)
            .header("user-agent", USER_AGENT)
            .header("accept-language", "zh-CN")
            .build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful || response.body.contentLength() > maxBytes) return null
            val source = response.body.source()
            val buffer = Buffer()
            while (buffer.size <= maxBytes) {
                val read = source.read(buffer, minOf(8192, maxBytes + 1 - buffer.size))
                if (read == -1L) break
            }
            if (buffer.size > maxBytes) null else buffer.readUtf8()
        }
    }

    private fun parsePage(html: String, bvid: String): Page? {
        val identity = Regex.escape(bvid)
        val title = Regex("(?i:<title>)\\s*$identity\\s*\\|\\s*(?i:BSB Browser)\\s*(?i:</title>)")
        val heading = Regex("(?i:<h1)\\b[^>]*>\\s*(?i:<span>)\\s*$identity\\s*(?i:</span>)")
        if (!title.containsMatchIn(html) || !heading.containsMatchIn(html)) return null

        val table = TableHandler()
        val text = Html.fromHtml(html, Html.FROM_HTML_MODE_COMPACT, null, table).toString()
        val counts = RESULT_COUNT.findAll(text).toList()
        if (counts.size != 1 || !table.complete || table.headers != HEADERS) return null
        val count = counts.single().groupValues[1].toIntOrNull() ?: return null
        if (table.rows.any { it.size != HEADERS.size }) return null
        return Page(count, table.rows)
    }

    private fun List<String>.toSegment(uuid: String): BilibiliSponsorBlock.Segment? {
        if (this[7].trim() != "—" || this[11].trim() != "—") return null
        val votes = this[4].replace("🔒", "").replace("👑", "").trim().toIntOrNull() ?: return null
        if (votes < 0 || this[10].trim().replace("\uFE0F", "") != "⏭") return null
        val category = CATEGORIES[this[6].trim()] ?: return null
        val start = parseTime(this[1]) ?: return null
        val end = parseTime(this[2]) ?: return null
        if (end <= start) return null
        return BilibiliSponsorBlock.Segment(
            segment = floatArrayOf(start, end),
            cid = "",
            uuid = uuid,
            category = category,
            actionType = "skip",
            videoDuration = 0,
            locked = 0,
            votes = votes,
            source = BilibiliSponsorBlock.SegmentSource.HISTORICAL_UNVERIFIED,
        )
    }

    private fun parseTime(value: String): Float? {
        val match = TIME.matchEntire(value.trim()) ?: return null
        val hours = match.groupValues[1].ifEmpty { "0" }.toLongOrNull() ?: return null
        val minutes = match.groupValues[2].toLongOrNull() ?: return null
        val seconds = match.groupValues[3].toLongOrNull() ?: return null
        if (seconds >= 60 || (match.groupValues[1].isNotEmpty() && minutes >= 60)) return null
        val fraction = ("0." + match.groupValues[4]).toDoubleOrNull() ?: return null
        val result = (hours * 3600.0 + minutes * 60.0 + seconds + fraction).toFloat()
        return result.takeIf { it.isFinite() && it >= 0f }
    }

    private class TableHandler : Html.TagHandler {
        val headers = mutableListOf<String>()
        val rows = mutableListOf<List<String>>()
        var complete = false
            private set
        private var depth = 0
        private var tables = 0
        private var row: MutableList<String>? = null
        private var cellStart = -1
        private var headerRow = false
        private var valid = true

        override fun handleTag(opening: Boolean, tag: String, output: Editable, xmlReader: XMLReader) {
            when (tag.lowercase()) {
                "table" -> if (opening) {
                    if (depth++ == 0) tables++
                } else {
                    depth--
                    if (depth == 0) complete = valid && tables == 1 && row == null
                }
                "tr" -> if (depth == 1) {
                    if (opening) {
                        if (row != null) valid = false
                        row = mutableListOf()
                        headerRow = false
                    } else {
                        val cells = row
                        if (cells == null || cellStart != -1) valid = false
                        else if (headerRow) {
                            if (headers.isNotEmpty()) valid = false else headers.addAll(cells)
                        } else rows.add(cells)
                        row = null
                    }
                }
                "th", "td" -> if (depth == 1 && row != null) {
                    if (opening) {
                        if (cellStart != -1) valid = false
                        cellStart = output.length
                        if (tag.equals("th", ignoreCase = true)) headerRow = true
                    } else {
                        if (cellStart < 0 || cellStart > output.length) valid = false
                        else row?.add(output.subSequence(cellStart, output.length).toString().trim())
                        cellStart = -1
                    }
                }
            }
        }
    }

    private data class Page(val total: Int, val rows: List<List<String>>)
    private enum class Eligibility { ELIGIBLE, INELIGIBLE, FAILED }

    private fun failed() = BilibiliSponsorBlock.FetchResult(BilibiliSponsorBlock.FetchStatus.FAILED, emptyList())
    private fun empty() = BilibiliSponsorBlock.FetchResult(BilibiliSponsorBlock.FetchStatus.EMPTY, emptyList())

    private companion object {
        const val PAGE_SIZE = 25
        const val MAX_PAGES = 8
        const val MAX_PAGE_BYTES = 512 * 1024L
        const val MAX_METADATA_BYTES = 256 * 1024L
        const val USER_AGENT = "Mozilla/5.0 (Linux; Android; Xposed; NkBe) BBZQ/1.0"
        val BVID = Regex("BV[A-Za-z0-9]{10}")
        val UUID = Regex("^[0-9a-f]{64,65}(?=\\s|$)", RegexOption.IGNORE_CASE)
        val TIME = Regex("^(?:(\\d{1,6}):)?(\\d{1,6}):(\\d{2})\\.(\\d{1,3})$")
        val RESULT_COUNT = Regex("Query results:\\s*(\\d+)")
        val HEADERS = listOf("提交时间", "开始", "结束", "时长", "投票", "观看", "类型", "伪隐藏", "UUID", "用户名", "操作", "隐藏", "用户公开ID")
        val CATEGORIES = mapOf(
            "赞助/恰饭" to "sponsor",
            "无偿/自我推广" to "selfpromo",
            "独家访问/抢先体验" to "exclusive_access",
            "三连/互动提醒" to "interaction",
            "精彩时刻/重点" to "poi_highlight",
            "过场/开场动画" to "intro",
            "鸣谢/结束画面" to "outro",
            "回顾/概要" to "preview",
            "离题闲聊/玩笑" to "filler",
            "音乐:非音乐部分" to "music_offtopic",
        )
    }
}
