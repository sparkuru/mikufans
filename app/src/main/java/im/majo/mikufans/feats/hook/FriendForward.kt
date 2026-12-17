package im.majo.mikufans.feats.hook

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.widget.Toast
import im.majo.mikufans.feats.RoamingEnv
import im.majo.mikufans.feats.hookAfter
import im.majo.mikufans.feats.export.ui.hostDialog
import im.majo.mikufans.feats.export.ui.isActivityAlive
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** One user-confirmed native IM message per selection. No recipient IDs or messages are retained. */
internal object FriendForward {
    private var nextRequest = 0x4d46
    private const val SPACE = "com.bilibili.app.authorspace.ui.AuthorSpaceActivity"
    private const val PICKER = "com.bilibili.bplus.im.share.IMShareEntryActivity"
    private class Pending(dialog: AlertDialog, val positions: List<Int>, val request: Int) {
        val picker = WeakReference(dialog)
    }

    private val pending = WeakHashMap<Activity, Pending>()

    fun install(env: RoamingEnv, classLoader: ClassLoader) {
        classLoader.loadClass(PICKER)
        val result = classLoader.loadClass(SPACE).getDeclaredMethod(
            "onActivityResult", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Intent::class.java,
        )
        env.hookAfter(result) { param ->
            val activity = param.thisObject as? Activity ?: return@hookAfter
            val batch = pending[activity] ?: return@hookAfter
            if (param.args[0] != batch.request) return@hookAfter
            pending.remove(activity)
            if (!isActivityAlive(activity)) return@hookAfter
            val picker = batch.picker.get()?.takeIf { it.isShowing }
            val reply = runCatching { (param.args[2] as? Intent)?.extras?.get("share_result") as? Int }
                .getOrElse { Int.MIN_VALUE }
            val outcome = ForwardOutcome.from(param.args[1] as? Int, reply)
            if (outcome == ForwardOutcome.CANCELLED) return@hookAfter
            runCatching {
                val sent = outcome == ForwardOutcome.SENT
                val label = if (sent) "已发送" else "未确认"
                val listing = batch.positions.joinToString("\n\n") { index ->
                    val title = picker?.listView?.getItemAtPosition(index) ?: "第 ${index + 1} 项"
                    "$label · $title"
                }
                picker?.dismiss()
                val message = if (sent) listing else "请先核对会话记录，避免重复发送。\n\n$listing"
                hostDialog(activity)
                    .setTitle("一条私信 · ${batch.positions.size} 个视频")
                    .setMessage(message)
                    .setPositiveButton("知道了", null)
                    .show()
            }.onFailure {
                picker?.dismiss()
                Toast.makeText(activity, "请核对会话记录，避免重复发送", Toast.LENGTH_LONG).show()
            }
        }
    }

    @Suppress("DEPRECATION")
    fun open(activity: Activity, text: String, picker: AlertDialog, positions: List<Int>): Boolean {
        if (activity.javaClass.name != SPACE || activity.isFinishing || activity.isDestroyed ||
            activity in pending || positions.isEmpty() || !picker.isShowing || text.isBlank() || text.length > 450
        ) return false
        // International 3.20.4 vt0.c builds a single TextMessage from share_title for type 3.
        // The host collects the recipient and requires its Send button to be tapped.
        val intent = Intent().setClassName(activity.packageName, PICKER)
            .putExtra("share_content_type", 3)
            .putExtra("share_title", text)
        // All calls run on the main thread. A late result from an earlier picker
        // must never consume the current selection.
        val request = nextRequest
        nextRequest = if (request == 0x4dff) 0x4d00 else request + 1
        pending[activity] = Pending(picker, positions, request)
        return try {
            activity.startActivityForResult(intent, request)
            true
        } catch (_: RuntimeException) {
            pending.remove(activity)
            false
        }
    }
}
