package im.majo.mikufans.feats.hook

import android.os.Build
import im.majo.mikufans.feats.BaseRoamingHook
import im.majo.mikufans.feats.RoamingEnv
import im.majo.mikufans.feats.hookBefore
import org.json.JSONArray

/** Reuse the host's own video categories only when its directory request fails. */
class RegionDirectoryHook(env: RoamingEnv) : BaseRoamingHook(env) {
    @Suppress("DEPRECATION")
    override fun startHook() {
        if (env.packageName != "com.bilibili.app.in" || env.processName != env.packageName) return
        val info = env.hostContext.packageManager.getPackageInfo(env.packageName, 0)
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        if (info.versionName != "3.20.4" || code != 8_230_800L) return unsupported()

        val model = classLoader.loadClass("a12.a")
        val error = model.getDeclaredMethod("m3", Throwable::class.java)
        val success = model.getDeclaredMethod("p3", List::class.java).apply { isAccessible = true }
        val teenager = model.getDeclaredField("c").apply { isAccessible = true }
        check(teenager.type == Int::class.javaPrimitiveType && error.returnType == Void.TYPE)
        val category = classLoader.loadClass("tv.danmaku.bili.category.CategoryMeta")
        val parse = classLoader.loadClass("com.alibaba.fastjson.JSON")
            .getMethod("parseArray", String::class.java, Class::class.java)

        env.hookBefore(error) { param ->
            runCatching {
                val instance = param.thisObject ?: return@runCatching
                if (teenager.getInt(instance) != 0) return@runCatching
                val raw = env.hostContext.assets.open("data/region3.json").bufferedReader().use { it.readText() }
                val all = JSONArray(raw)
                val videos = JSONArray()
                for (index in 0 until all.length()) {
                    val item = all.optJSONObject(index) ?: continue
                    val id = item.optInt("tid")
                    if (id <= 0 || item.optString("uri") != "bilibili://region/$id") continue
                    // 3.20.4 bundles the former label for region 36. The live page
                    // and its science, humanities and lecture tabs now belong to 知识.
                    if (id == 36 && item.optString("name") == "科技") item.put("name", "知识")
                    videos.put(item)
                }
                if (videos.length() == 0) return@runCatching
                val items = parse.invoke(null, videos.toString(), category) as? List<*> ?: return@runCatching
                if (items.isEmpty() || !items.all(category::isInstance)) return@runCatching
                success.invoke(instance, items)
                param.result = null
                log("Region directory restored: ${items.size}")
            }.onFailure { log("Region directory unavailable, retaining host error", it) }
        }
    }
}
