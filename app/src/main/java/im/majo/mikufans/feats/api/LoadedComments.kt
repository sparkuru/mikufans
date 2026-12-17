package im.majo.mikufans.feats.api

import android.app.Activity
import android.app.Application
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import im.majo.mikufans.feats.callMethod
import im.majo.mikufans.feats.export.ui.PageLifecycleCallbacks
import org.json.JSONArray
import org.json.JSONObject

/** Only top-level video replies from the active details screen. No account or request objects retained. */
internal object LoadedComments : PageLifecycleCallbacks() {
    private const val DETAILS = "com.bilibili.ship.theseus.detail.UnitedBizDetailsActivity"
    private const val REPLY = "com.bapis.bilibili.main.community.reply.v1.MainListReply"
    private const val TTL = 120_000L
    private val handler by lazy { Handler(Looper.getMainLooper()) }
    private val expire = Runnable { synchronized(this) { clearRows() } }
    private const val SIZE = 20
    private const val LIMIT = 500
    private var active = false
    private var aid = 0L
    private var mode = -1
    private var end = false
    private var updatedAt = 0L
    private val rows = linkedMapOf<Long, String>()

    fun register(application: Application) = application.registerActivityLifecycleCallbacks(this)

    @Synchronized
    override fun onActivityResumed(activity: Activity) {
        active = activity.javaClass.name == DETAILS
    }

    @Synchronized
    override fun onActivityPaused(activity: Activity) {
        active = false
        handler.removeCallbacks(expire)
        clearRows()
    }

    private fun clearRows() {
        rows.clear()
        aid = 0L
    }

    @Synchronized
    fun capture(reply: Any) {
        if (!active || reply.javaClass.name != REPLY) return
        val cursor = reply.callMethod("getCursor") ?: return
        val last = cursor.callMethod("getIsEnd") == true
        val order = reply.callMethod("getModeValue") as Int
        val replies = reply.callMethod("getRepliesList") as List<*>
        if (replies.isEmpty()) {
            if (last) end = true
            return
        }
        val incoming = replies.firstOrNull()?.callMethod("getOid") as? Long ?: return
        if (incoming <= 0L || replies.size > 100) return
        val batch = linkedMapOf<Long, String>()
        for (item in replies) {
            if (item == null || item.callMethod("getType") != 1L || item.callMethod("getOid") != incoming) return
            val id = item.callMethod("getId") as Long
            val message = item.callMethod("getContent")?.callMethod("getMessage") as? String ?: return
            if (id <= 0L || message.length > 8192) return
            batch[id] = message
        }
        // On 3.20.4 isBegin can stay true on subsequent batches. Retain the
        // loaded window in encounter order and deduplicate by reply id.
        if (incoming != aid || order != mode || SystemClock.elapsedRealtime() - updatedAt > TTL) clearRows()
        aid = incoming
        mode = order
        end = last
        for ((id, message) in batch) {
            if (rows.size >= LIMIT && id !in rows) {
                end = false
                break
            }
            rows[id] = message
        }
        updatedAt = SystemClock.elapsedRealtime()
        handler.removeCallbacks(expire)
        handler.postDelayed(expire, TTL)
    }

    @Synchronized
    fun read(expectedAid: Long, page: Int, data: JSONObject): Boolean {
        if (!active || expectedAid != aid || rows.isEmpty() || SystemClock.elapsedRealtime() - updatedAt > TTL) return false
        val offset = (page - 1) * SIZE
        if (offset >= rows.size) return false
        val items = JSONArray()
        rows.entries.drop(offset).take(SIZE).forEach { (id, message) ->
            items.put(JSONObject().put("rpid", id.toString()).put("message", message))
        }
        data.put("source", "host").put("page", page).put("size", SIZE).put("loaded", rows.size)
            .put("has_more", offset + SIZE < rows.size).put("host_end", end).put("replies", items)
        return true
    }
}
