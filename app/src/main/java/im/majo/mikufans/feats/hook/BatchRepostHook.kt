package im.majo.mikufans.feats.hook

import android.app.Activity
import android.app.AlertDialog
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Toast
import im.majo.mikufans.ModuleSettings
import im.majo.mikufans.feats.BaseRoamingHook
import im.majo.mikufans.feats.RoamingEnv
import im.majo.mikufans.feats.export.ExportTask
import im.majo.mikufans.feats.export.ui.dp
import im.majo.mikufans.feats.export.ui.hostDialog
import im.majo.mikufans.feats.export.ui.isActivityAlive
import im.majo.mikufans.feats.hookAfter

class BatchRepostHook(env: RoamingEnv) : BaseRoamingHook(env) {
    @Suppress("DEPRECATION")
    override fun startHook() {
        if (env.packageName != "com.bilibili.app.in" || env.processName != env.packageName) return
        if (!prefs.getBoolean(ModuleSettings.KEY_BATCH_REPOST_ENABLED, false)) return disabled()
        val info = env.hostContext.packageManager.getPackageInfo(env.packageName, 0)
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        if (info.versionName != "3.20.4" || code != 8_230_800L) return unsupported()

        FriendForward.install(env, classLoader)
        val space = "com.bilibili.app.authorspace"
        val page = classLoader.loadClass("$space.ui.pages.AuthorVideosFragmentV2")
        val header = page.getDeclaredField("p0").apply { isAccessible = true }
        val getActivity = page.getMethod("getActivity")
        val items = page.superclass!!.getDeclaredMethod("Qx").apply { isAccessible = true }
        val wrapper = classLoader.loadClass("zc.a")
        val unwrap = wrapper.getMethod("a")
        val video = classLoader.loadClass("$space.api.BiliSpaceVideo")
        val bvid = video.getField("bvid")
        val title = video.getField("title")
        val created = page.getDeclaredMethod(
            "onViewCreated", classLoader.loadClass("androidx.recyclerview.widget.RecyclerView"), Bundle::class.java,
        )
        // The first data load and subsequent sort changes replace every child of p0.
        val updated = page.getDeclaredMethod("Oy", classLoader.loadClass("$space.api.BiliSpaceVideoListV2"))
        for (method in listOf(created, updated)) {
            env.hookAfter(method) { param ->
                runCatching {
                    val fragment = param.thisObject ?: return@runCatching
                    val container = header.get(fragment) as? LinearLayout ?: return@runCatching
                    if (container.findViewWithTag<Button>(TAG) != null) return@runCatching
                    val activity = getActivity.invoke(fragment) as? Activity ?: return@runCatching
                    val button = Button(activity, null, android.R.attr.borderlessButtonStyle).apply {
                        tag = TAG
                        text = "批量转发"
                        minHeight = dp(activity, 48)
                        isAllCaps = false
                        setOnClickListener {
                            if (!isActivityAlive(activity)) return@setOnClickListener
                            runCatching {
                                val rows = items.invoke(fragment) as List<*>
                                val choices = rows.filter(wrapper::isInstance).mapNotNull { row ->
                                    val item = unwrap.invoke(row) ?: return@mapNotNull null
                                    val id = bvid.get(item) as? String ?: return@mapNotNull null
                                    val name = (title.get(item) as? String)?.trim().orEmpty()
                                    if (!ExportTask.BVID_PATTERN.matches(id) || name.isBlank()) return@mapNotNull null
                                    Video(id, name.replace(LINE_BREAKS, " "))
                                }.distinctBy { it.id }
                                if (choices.isEmpty()) notifyUser(activity, "请先加载要转发的视频")
                                else choose(activity, choices)
                            }.onFailure { notifyUser(activity, "无法读取当前投稿，请重新打开投稿页") }
                        }
                    }
                    container.addView(button, LinearLayout.LayoutParams(-1, -2))
                }.onFailure { log("BatchRepost header unavailable: ${it.javaClass.simpleName}") }
            }
        }
        log("BatchRepost installed, methods=2")
    }

    private fun choose(activity: Activity, choices: List<Video>) {
        val selected = BooleanArray(choices.size)
        val picker = hostDialog(activity)
            .setTitle("选择已加载的视频")
            .setMultiChoiceItems(choices.map { it.title }.toTypedArray(), selected) { _, index, checked ->
                selected[index] = checked
            }
            .setNegativeButton("取消", null)
            .setPositiveButton("预览", null)
            .show()
        picker.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val positions = choices.indices.filter { selected[it] }
            val videos = positions.map(choices::get)
            if (videos.isEmpty()) {
                notifyUser(activity, "请至少选择一个视频")
                return@setOnClickListener
            }
            val text = videos.joinToString("\n") { "${it.title} https://www.bilibili.com/video/${it.id}" }
            if (text.length > 450) {
                notifyUser(activity, "消息共 ${text.length} 字符，最多 450 字符，请减少选择")
                return@setOnClickListener
            }
            val preview = hostDialog(activity)
                .setTitle("预览一条私信（${videos.size} 个视频）")
                .setMessage(text)
                .setNegativeButton("返回修改", null)
                .setNeutralButton("取消") { _, _ -> picker.dismiss() }
                .setPositiveButton("选择站内好友", null)
                .show()
            preview.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { action ->
                action.isEnabled = false
                preview.dismiss()
                // Keep the selection dialog under the native picker so Back restores the draft.
                if (isActivityAlive(activity) &&
                    !runCatching { FriendForward.open(activity, text, picker, positions) }.getOrDefault(false)
                ) {
                    notifyUser(activity, "无法打开好友选择，未发送消息")
                }
            }
        }
    }

    private fun notifyUser(activity: Activity, message: String) {
        Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
    }

    private data class Video(val id: String, val title: String)

    private companion object {
        const val TAG = "im.majo.mikufans.batch_repost"
        val LINE_BREAKS = Regex("[\\r\\n\\u2028\\u2029]+")
    }
}
