package im.majo.mikufans.feats.api

import android.app.Application
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.os.Build
import android.os.SystemClock
import im.majo.mikufans.ModuleSettings
import im.majo.mikufans.feats.BaseRoamingHook
import im.majo.mikufans.feats.RoamingEnv
import im.majo.mikufans.feats.export.ExportEngine
import im.majo.mikufans.feats.export.ExportTask
import im.majo.mikufans.feats.export.ui.VideoExportHook
import org.json.JSONObject
import java.io.IOException
import kotlin.concurrent.thread

/** A single, bounded request per local connection. No Internet listener or account credentials. */
internal class LocalVideoApi(env: RoamingEnv) : BaseRoamingHook(env) {
    private val queries by lazy { VideoQueries() }

    @Suppress("DEPRECATION")
    override fun startHook() {
        if (env.packageName != "com.bilibili.app.in" || env.processName != env.packageName) return
        if (!prefs.getBoolean(ModuleSettings.KEY_LOCAL_API_ENABLED, false)) return disabled()
        val info = env.hostContext.packageManager.getPackageInfo(env.packageName, 0)
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        if (info.versionName != "3.20.4" || code != 8_230_800L) return unsupported()
        thread(isDaemon = true, name = "mikufans-video-api") {
            try {
                val server = LocalServerSocket("im.majo.mikufans.video.v1")
                try {
                    (env.hostContext.applicationContext as? Application)?.let(LoadedComments::register)
                    log("Local video API ready")
                    while (true) {
                        val socket = server.accept()
                        try {
                            socket.use { serve(it) }
                        } catch (_: IOException) {
                            // A timed out or disconnected client must not stop the listener.
                        }
                    }
                } finally {
                    server.close() // LocalServerSocket only implements Closeable from API 28.
                }
            } catch (error: Exception) {
                log("Local video API stopped: ${error.javaClass.simpleName}")
            }
        }
    }

    private fun serve(socket: LocalSocket) {
        // Android assigns UID 2000 to the shell. Check kernel credentials, never request fields.
        if (socket.peerCredentials?.uid != 2000) return
        val deadline = SystemClock.elapsedRealtime() + 3000
        val input = socket.inputStream.buffered()
        val bytes = ByteArray(512)
        var length = 0
        while (length < bytes.size) {
            val remaining = deadline - SystemClock.elapsedRealtime()
            if (remaining <= 0) return
            if (input.available() == 0) socket.soTimeout = remaining.toInt()
            val next = input.read()
            if (next < 0) return
            if (next == 10) break
            bytes[length++] = next.toByte()
        }
        val result = try {
            if (length == bytes.size) errorResponse("request_too_large")
            else dispatch(JSONObject(String(bytes, 0, length, Charsets.UTF_8)))
        } catch (_: org.json.JSONException) {
            errorResponse("invalid_request")
        } catch (_: Exception) {
            errorResponse("unavailable")
        }
        socket.outputStream.write((result.toString() + "\n").toByteArray())
    }

    private fun dispatch(request: JSONObject): JSONObject {
        val method = request.opt("method") as? String ?: return errorResponse("invalid_method")
        val bvid = request.opt("bvid") as? String ?: return errorResponse("invalid_bvid")
        if (!ExportTask.BVID_PATTERN.matches(bvid)) return errorResponse("invalid_bvid")
        val paged = (method == "comments" || method == "loaded_comments") && request.has("page")
        if (request.length() != if (paged) 3 else 2) return errorResponse("invalid_request")
        val page = if (paged) request.opt("page") as? Int else 1
        if (page == null || page !in 1..10000) return errorResponse("invalid_page")
        return when (method) {
            "video", "comments", "reposts" -> queries.query(method, bvid, page)
            "loaded_video", "loaded_reposts", "loaded_comments" -> {
                val reply = VideoExportHook.foregroundReply(bvid) ?: return errorResponse("no_data")
                val data = LoadedVideo.read(reply, method, bvid, page) ?: return errorResponse("no_data")
                JSONObject().put("ok", true).put("data", data)
            }
            "export_status" -> {
                if (!ModuleSettings.isVideoExportEnabled(prefs)) return errorResponse("disabled")
                val store = ExportEngine.stateStore(env.hostContext)
                val task = store.loadInProgress()?.takeIf { it.bvid == bvid }
                    ?: store.loadLastResult()?.takeIf { it.bvid == bvid }
                    ?: return errorResponse("no_data")
                val data = JSONObject().put("bvid", bvid).put("state", task.status.name.lowercase())
                    .put("cid", task.cid.toString()).put("page", task.page.takeIf { it > 0 } ?: JSONObject.NULL)
                    .put("source", task.source.name.lowercase()).put("updated_at", task.updatedAt)
                    .put("created_at", task.createdAt).put("error_code", task.errorCode?.name ?: JSONObject.NULL)
                JSONObject().put("ok", true).put("data", data)
            }
            "export" -> {
                val state = VideoExportHook.requestExportMenu(bvid)
                if (state == "confirmation_required") {
                    JSONObject().put("ok", true).put("data", JSONObject().put("state", state))
                } else errorResponse(state)
            }
            else -> errorResponse("invalid_method")
        }
    }

    private fun errorResponse(code: String) = JSONObject().put("ok", false).put("error", code)
}
