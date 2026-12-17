package im.majo.mikufans.feats.api

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Public video metadata only. Never inherit the host's cookies or interceptors. */
internal class VideoQueries(private val fetch: ((String) -> JSONObject)? = null) {
    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .callTimeout(8, TimeUnit.SECONDS)
        .build()

    fun query(method: String, bvid: String, page: Int): JSONObject {
        return try {
            val video = get("x/web-interface/view?bvid=$bvid")
            if (video.optString("bvid") != bvid) return error("invalid_response")
            val data = JSONObject().put("bvid", bvid)
            val stat = if (video.isNull("stat")) null else video.getJSONObject("stat")
            when (method) {
                "video" -> {
                    data.put("title", video.opt("title") as? String ?: JSONObject.NULL)
                    data.put("desc", video.opt("desc") as? String ?: JSONObject.NULL)
                    val pages = video.optJSONArray("pages")
                    if (pages != null) {
                        val parts = JSONArray()
                        for (index in 0 until pages.length()) {
                            val part = pages.getJSONObject(index)
                            val cid = part.getLong("cid")
                            val number = part.getInt("page")
                            if (cid <= 0 || number <= 0) return error("invalid_response")
                            parts.put(JSONObject().put("cid", cid.toString()).put("page", number)
                                .put("title", part.opt("part") as? String ?: JSONObject.NULL))
                        }
                        data.put("parts", parts)
                    }
                    for (key in listOf("like", "view", "favorite", "reply", "share")) {
                        data.put(key, stat?.counter(key) ?: JSONObject.NULL)
                    }
                }
                "reposts" -> {
                    val shares = stat?.counter("share") ?: return error("no_data")
                    data.put("share", shares)
                }
                "comments" -> {
                    val aid = video.getLong("aid")
                    if (aid <= 0) return error("invalid_response")
                    val result = get("x/v2/reply?type=1&oid=$aid&pn=$page&ps=20&sort=2")
                    val info = result.getJSONObject("page")
                    val size = info.getInt("size")
                    val count = info.getLong("count")
                    // Anonymous access can return code 0 and a synthetic page 0 for a restricted page.
                    if (info.getInt("num") != page || size !in 1..20 || count < 0) return error("unavailable")
                    if (!result.has("replies")) return error("invalid_response")
                    val replies = if (result.isNull("replies")) null else result.getJSONArray("replies")
                    val items = JSONArray()
                    if (replies != null) {
                        if (replies.length() > size) return error("invalid_response")
                        for (index in 0 until replies.length()) {
                            val reply = replies.getJSONObject(index)
                            items.put(
                                JSONObject().put("rpid", reply.getString("rpid"))
                                    .put("message", reply.getJSONObject("content").getString("message")),
                            )
                        }
                    }
                    val remaining = count - (page - 1L) * size
                    if (items.length() == 0 && remaining > 0) return error("unavailable")
                    if (items.length() > remaining.coerceAtLeast(0)) return error("invalid_response")
                    data.put("partial", items.length().toLong() < minOf(size.toLong(), remaining))
                    data.put("page", page).put("size", size).put("count", count)
                        .put("has_more", page.toLong() * size < count).put("replies", items)
                }
                else -> return error("invalid_method")
            }
            JSONObject().put("ok", true).put("data", data)
        } catch (failure: QueryFailure) {
            error(failure.reason)
        } catch (_: IOException) {
            error("unavailable")
        } catch (_: JSONException) {
            error("invalid_response")
        }
    }

    // Keep a missing or hidden counter distinct from zero. Android JSON numeric
    // getters also coerce strings and truncate fractions, which can invent counts.
    private fun JSONObject.counter(key: String): Long? {
        if (isNull(key)) return null
        val value = when (val raw = get(key)) {
            is Int -> raw.toLong()
            is Long -> raw
            else -> throw QueryFailure("invalid_response")
        }
        return value.takeIf { it >= 0 }
    }

    private fun get(path: String): JSONObject {
        val root = fetch?.invoke(path) ?: requestJson(path)
        return when (root.opt("code") as? Int ?: throw QueryFailure("invalid_response")) {
            0 -> if (root.isNull("data")) throw QueryFailure("no_data") else root.getJSONObject("data")
            12002 -> throw QueryFailure("comments_closed")
            -404, 62002 -> throw QueryFailure("not_found")
            -101, -102, -403, -352, 62004 -> throw QueryFailure("restricted")
            else -> throw QueryFailure("unavailable")
        }
    }

    private fun requestJson(path: String): JSONObject {
        val request = Request.Builder().url("https://api.bilibili.com/$path")
            .header("User-Agent", "mikufans/1.0 (Android)").build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw QueryFailure(
                when (response.code) {
                    401, 403 -> "restricted"
                    404 -> "not_found"
                    else -> "unavailable"
                },
            )
            val source = response.body.source()
            if (source.request(2L * 1024 * 1024 + 1)) throw QueryFailure("response_too_large")
            JSONObject(source.readUtf8())
        }
    }

    private class QueryFailure(val reason: String) : Exception()

    private fun error(code: String) = JSONObject().put("ok", false).put("error", code)
}
