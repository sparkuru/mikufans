package im.majo.mikufans.feats.hook

import android.content.Context
import android.net.Uri
import android.os.Build
import im.majo.mikufans.ModuleSettings
import im.majo.mikufans.feats.BaseRoamingHook
import im.majo.mikufans.feats.RoamingEnv
import im.majo.mikufans.feats.hookBefore
import java.lang.reflect.Modifier

/** Route ordinary story cards before BLRouter selects StoryVideoActivity. */
class VerticalVideoHook(env: RoamingEnv) : BaseRoamingHook(env) {
    @Suppress("DEPRECATION")
    override fun startHook() {
        if (env.packageName != "com.bilibili.app.in" || env.processName != env.packageName) return
        val info = env.hostContext.packageManager.getPackageInfo(env.packageName, 0)
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        if (info.versionName != "3.20.4" || code != 8_230_800L) return unsupported()

        val prefix = "com.bilibili.lib.blrouter"
        val request = classLoader.loadClass("$prefix.RouteRequest")
        val mode = classLoader.loadClass("$prefix.RequestMode")
        val open = mode.getField("OPEN").get(null)
        val route = classLoader.loadClass("$prefix.c").getDeclaredMethod(
            "h", request, Context::class.java, classLoader.loadClass("androidx.fragment.app.Fragment"),
            mode, Boolean::class.javaPrimitiveType,
        )
        val target = request.getDeclaredMethod("G0")
        val newBuilder = request.getDeclaredMethod("I0")
        val setTarget = newBuilder.returnType.getDeclaredMethod("c0", Uri::class.java)
        val build = newBuilder.returnType.getDeclaredMethod("l")
        check(Modifier.isStatic(route.modifiers) && target.returnType == Uri::class.java &&
            setTarget.returnType == Void.TYPE && build.returnType == request)

        env.hookBefore(route) { param ->
            if (param.args[3] !== open) return@hookBefore
            runCatching {
                val original = param.args[0] ?: return@runCatching
                val uri = target.invoke(original) as? Uri ?: return@runCatching
                if (uri.scheme != "bilibili" || uri.encodedAuthority != "story") return@runCatching
                if (!isVerticalVideoPath(uri.encodedPath)) return@runCatching
                if (!ModuleSettings.isHomeRecommendVerticalAvDetailEnabled(prefs)) return@runCatching

                // Clone the request so extras, query parameters and callbacks stay with the video.
                val builder = newBuilder.invoke(original)
                setTarget.invoke(builder, uri.buildUpon().authority("video").build())
                param.args[0] = build.invoke(builder)
                log("VerticalVideo redirected story to detail")
            }.onFailure { log("VerticalVideo kept original route: ${it.javaClass.simpleName}") }
        }
        log("VerticalVideo route installed")
    }
}

internal fun isVerticalVideoPath(path: String?): Boolean {
    if (path == null || !path.startsWith('/')) return false
    val aid = path.substring(1)
    return aid.isNotEmpty() && aid.all { it in '0'..'9' } && (aid.toLongOrNull() ?: 0L) > 0
}
