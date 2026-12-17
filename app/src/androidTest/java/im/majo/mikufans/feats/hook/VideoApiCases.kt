package im.majo.mikufans.feats.hook

import im.majo.mikufans.feats.api.VideoQueries
import org.json.JSONObject

internal fun videoApiCases(): List<Pair<String, () -> Unit>> {
    val bv = "BV1GJ411x7h7"
    val video = """{"code":0,"data":{"aid":42,"bvid":"$bv","stat":{"share":0,"like":0},
        "pages":[{"cid":12,"page":1,"part":"A"},{"cid":9007199254740993,"page":2,"part":"B"}]}}"""
    fun comments(page: Int, response: String) = VideoQueries { path ->
        if (path.startsWith("x/web-interface/view?")) JSONObject(video)
        else {
            check(path.contains("oid=42&pn=$page&"))
            JSONObject(response)
        }
    }.query("comments", bv, page)
    fun page(num: Int, count: Int, replies: String) =
        """{"code":0,"data":{"page":{"size":20,"num":$num,"count":$count},"replies":$replies}}"""
    val one = """[{"rpid":23,"content":{"message":"OK"}}]"""
    return listOf(
        "invisible share counts never become zero" to {
            for (stat in listOf("{}", """{"share":null}""", """{"share":-1}""")) {
                val queries = VideoQueries { JSONObject("""{"code":0,"data":{"bvid":"$bv","stat":$stat}}""") }
                val info = queries.query("video", bv, 1).getJSONObject("data")
                check(info.has("share") && info.isNull("share"))
                check(queries.query("reposts", bv, 1).getString("error") == "no_data")
            }
        },
        "large share counts retain integer precision" to {
            val queries = VideoQueries { JSONObject(video.replace("\"share\":0", "\"share\":4294967296")) }
            for (method in listOf("video", "reposts")) {
                val data = queries.query(method, bv, 1).getJSONObject("data")
                check(data.getLong("share") == 4294967296L && data.getString("bvid") == bv)
            }
        },
        "visibility and transport errors keep distinct outcomes across methods" to {
            for (method in listOf("video", "comments", "reposts")) {
                for ((code, reason) in listOf(0 to "no_data", -403 to "restricted", 62004 to "restricted",
                    -404 to "not_found", 62002 to "not_found", -500 to "unavailable")) {
                    val queries = VideoQueries { path ->
                        check(path == "x/web-interface/view?bvid=$bv")
                        JSONObject().put("code", code).put("data", JSONObject.NULL)
                    }
                    val result = queries.query(method, bv, 1)
                    check(!result.getBoolean("ok") && result.getString("error") == reason && !result.has("data"))
                }
                val offline = VideoQueries { throw java.io.IOException() }
                check(offline.query(method, bv, 1).getString("error") == "unavailable")
                val mismatch = VideoQueries { JSONObject(video.replace(bv, "BV1MW411H79p")) }
                check(mismatch.query(method, bv, 1).getString("error") == "invalid_response")
            }
        },
        "malformed share fields cannot masquerade as missing or valid counts" to {
            for (raw in listOf("0.5", "true", "\"0\"", "[]")) {
                val queries = VideoQueries { JSONObject(video.replace("\"share\":0", "\"share\":$raw")) }
                check(queries.query("reposts", bv, 1).getString("error") == "invalid_response")
            }
        },
        "empty public comments" to {
            val data = comments(1, page(1, 0, "null")).getJSONObject("data")
            check(data.getJSONArray("replies").length() == 0 && !data.getBoolean("has_more"))
        },
        "closed comments differ from empty" to {
            check(comments(1, """{"code":12002}""").getString("error") == "comments_closed")
        },
        "last public page" to {
            val data = comments(2, page(2, 21, one)).getJSONObject("data")
            check(!data.getBoolean("has_more") && !data.getBoolean("partial"))
            check(data.getJSONArray("replies").getJSONObject(0).getString("message") == "OK")
        },
        "limited public page" to {
            val data = comments(1, page(1, 21, one)).getJSONObject("data")
            check(data.getBoolean("partial") && data.getBoolean("has_more"))
            check(comments(2, page(0, 0, "null")).getString("error") == "unavailable")
        },
        "malformed replies cannot look empty" to {
            check(comments(1, page(1, 0, "{}")).getString("error") == "invalid_response")
        },
        "part identity and missing versus zero statistics" to {
            val queries = VideoQueries { JSONObject(video) }
            val info = queries.query("video", bv, 1).getJSONObject("data")
            val second = info.getJSONArray("parts").getJSONObject(1)
            check(second.get("cid") == "9007199254740993" && second.getInt("page") == 2)
            check(info.getInt("like") == 0 && info.has("favorite") && info.isNull("favorite"))
            check(queries.query("reposts", bv, 1).getJSONObject("data").getInt("share") == 0)
        },
    )
}
