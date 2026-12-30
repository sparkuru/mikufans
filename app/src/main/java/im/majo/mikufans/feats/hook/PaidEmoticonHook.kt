package im.majo.mikufans.feats.hook

import android.os.Build
import im.majo.mikufans.ModuleSettings
import im.majo.mikufans.ModuleSettingsBridge
import im.majo.mikufans.feats.BaseRoamingHook
import im.majo.mikufans.feats.RoamingEnv
import im.majo.mikufans.feats.from
import im.majo.mikufans.feats.hookAfter
import im.majo.mikufans.feats.replace
import java.lang.reflect.Modifier

class PaidEmoticonHook(env: RoamingEnv) : BaseRoamingHook(env) {
    private val requestScope = PaidEmoticonRequestScope()
    private val enabled = RestartScopedBooleanSetting {
        ModuleSettingsBridge.instance.getBooleanFromAvailableSources(
            ModuleSettings.KEY_PAID_EMOTICON_FIX_ENABLED,
            ModuleSettings.DEFAULT_PAID_EMOTICON_FIX_ENABLED,
        )
    }

    override fun startHook() {
        if (env.packageName != TARGET_PACKAGE || env.processName != TARGET_PACKAGE || !isSupportedVersion()) return unsupported()

        val interceptor = INTERCEPTOR_CLASS.from(classLoader)
        val request = REQUEST_CLASS.from(classLoader)
        val url = URL_CLASS.from(classLoader)
        val nativeApi = NATIVE_CLASS.from(classLoader)
        if (interceptor == null || request == null || url == null || nativeApi == null) {
            log("PaidEmoticon skipped: target classes unavailable")
            return
        }

        val intercept = runCatching { interceptor.getDeclaredMethod("intercept", request) }.getOrNull()
        val common = runCatching { interceptor.getDeclaredMethod("addCommonParam", Map::class.java) }.getOrNull()
        val requestUrl = runCatching { request.getDeclaredMethod("l") }.getOrNull()
        val requestMethod = runCatching { request.getDeclaredMethod("h") }.getOrNull()
        val appKey = runCatching { nativeApi.getDeclaredMethod("f", String::class.java) }.getOrNull()
        if (intercept == null || common == null || requestUrl == null || requestMethod == null || appKey == null ||
            intercept.returnType != request || Modifier.isStatic(intercept.modifiers) ||
            common.returnType != Void.TYPE || Modifier.isStatic(common.modifiers) ||
            requestUrl.returnType != url || Modifier.isStatic(requestUrl.modifiers) ||
            requestMethod.returnType != String::class.java || Modifier.isStatic(requestMethod.modifiers) ||
            appKey.returnType != String::class.java || !Modifier.isStatic(appKey.modifiers)
        ) {
            log("PaidEmoticon skipped: target signatures unavailable")
            return
        }
        if (runCatching {
                listOf(requestUrl, requestMethod, appKey).forEach { it.isAccessible = true }
            }.isFailure
        ) {
            log("PaidEmoticon skipped: target methods inaccessible")
            return
        }

        val deoptimized = runCatching { xposed.deoptimize(intercept) }.getOrDefault(false)
        if (!deoptimized) log("PaidEmoticon: interceptor deoptimization unavailable")

        var installed = 0
        runCatching {
            env.hookAfter(common) { param ->
                if (!requestScope.isActive()) return@hookAfter
                val compatibleAppKey = runCatching { appKey.invoke(null, "android") as? String }.getOrNull()
                if (!applyPaidEmoticonIdentity(param.args.firstOrNull(), compatibleAppKey)) {
                    log("PaidEmoticon: compatible request identity unavailable")
                }
            }
            installed++
            env.replace(intercept) { param ->
                val target = runCatching {
                    val value = param.args.firstOrNull() ?: return@runCatching false
                    val rawUrl = requestUrl.invoke(value)?.toString()
                    val verb = requestMethod.invoke(value) as? String
                    isPaidEmoticonPanelRequest(rawUrl, verb) && enabled.isEnabled()
                }.getOrDefault(false)
                if (!target && !requestScope.isActive()) return@replace param.invokeOriginalMethod()
                requestScope.withValue(target) { param.invokeOriginalMethod() }
            }
            installed++
        }.onFailure { log("PaidEmoticon hook registration failed, installed=$installed") }
        if (installed == 2) log("PaidEmoticon installed, methods=$installed")
    }

    @Suppress("DEPRECATION")
    private fun isSupportedVersion(): Boolean {
        val info = runCatching { env.hostContext.packageManager.getPackageInfo(TARGET_PACKAGE, 0) }.getOrNull()
            ?: return false
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else info.versionCode.toLong()
        return isSupportedPaidEmoticonVersion(info.versionName, code)
    }

    private companion object {
        const val TARGET_PACKAGE = "com.bilibili.app.in"
        const val INTERCEPTOR_CLASS = "com.bilibili.okretro.interceptor.a"
        const val REQUEST_CLASS = "okhttp3.a0"
        const val URL_CLASS = "okhttp3.t"
        const val NATIVE_CLASS = "com.bilibili.nativelibrary.LibBili"
    }
}
