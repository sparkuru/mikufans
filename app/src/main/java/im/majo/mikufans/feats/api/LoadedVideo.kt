package im.majo.mikufans.feats.api

import im.majo.mikufans.feats.callMethod
import org.json.JSONObject

/** Read only fields used by the ordinary 3.20.4 video page. No network fallback. */
internal object LoadedVideo {
    fun read(reply: Any, method: String, bvid: String, page: Int): JSONObject? {
        if (reply.javaClass.name != "com.bapis.bilibili.app.viewunite.v1.ViewReply") return null
        val arc = reply.callMethod("getArc") ?: return null
        val aid = arc.callMethod("getAid") as? Long ?: return null
        if (aid <= 0L || arc.callMethod("getBvid") != bvid) return null
        val data = JSONObject().put("bvid", bvid).put("source", "host")
        if (method == "loaded_comments") return data.takeIf { LoadedComments.read(aid, page, it) }

        val stat = if (arc.callMethod("hasStat") == true) arc.callMethod("getStat") else null
        val share = stat?.count("getShare")
        if (method == "loaded_reposts") return share?.let { data.put("share", it) }
        if (method != "loaded_video") return null
        val views = if (stat?.callMethod("hasVt") == true) stat.callMethod("getVt")?.count("getValue") else null
        return data.put("title", arc.callMethod("getTitle") as? String ?: JSONObject.NULL)
            .put("desc", description(reply) ?: JSONObject.NULL)
            .put("like", stat?.count("getLike") ?: JSONObject.NULL)
            .put("favorite", stat?.count("getFav") ?: JSONObject.NULL)
            .put("reply", stat?.count("getReply") ?: JSONObject.NULL)
            .put("share", share ?: JSONObject.NULL)
            .put("view", views ?: JSONObject.NULL)
    }

    private fun Any.count(name: String) = (callMethod(name) as? Long)?.takeIf { it >= 0 }

    private fun description(reply: Any): String? {
        val tabs = reply.callMethod("getTab")?.callMethod("getTabModuleList") as? List<*> ?: return null
        val tab = tabs.firstOrNull { it?.callMethod("hasIntroduction") == true } ?: return null
        val modules = tab.callMethod("getIntroduction")?.callMethod("getModulesList") as? List<*> ?: return null
        val intro = modules.firstOrNull { it?.callMethod("hasUgcIntroduction") == true } ?: return null
        val parts = intro.callMethod("getUgcIntroduction")?.callMethod("getDescList") as? List<*> ?: return null
        return parts.joinToString("") { it?.callMethod("getText") as? String ?: "" }
    }
}
