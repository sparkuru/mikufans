package im.majo.mikufans.feats.hook

import android.content.Context
import android.os.Build
import im.majo.mikufans.ModuleSettings
import im.majo.mikufans.ModuleSettingsBridge
import im.majo.mikufans.feats.BaseRoamingHook
import im.majo.mikufans.feats.RoamingEnv
import im.majo.mikufans.feats.from
import im.majo.mikufans.feats.replace
import java.lang.reflect.Method

class TelemetryHook(env: RoamingEnv) : BaseRoamingHook(env) {
    private val enabled = RestartScopedBooleanSetting {
        ModuleSettingsBridge.instance.getBooleanFromAvailableSources(
            ModuleSettings.KEY_REDUCE_TELEMETRY_ENABLED,
            ModuleSettings.DEFAULT_REDUCE_TELEMETRY_ENABLED,
        )
    }

    @Suppress("DEPRECATION")
    override fun startHook() {
        if (env.packageName != TELEMETRY_TARGET_PACKAGE || env.processName != TELEMETRY_TARGET_PACKAGE) return
        val info = runCatching { env.hostContext.packageManager.getPackageInfo(TELEMETRY_TARGET_PACKAGE, 0) }.getOrNull()
            ?: return
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else info.versionCode.toLong()
        if (!isSupportedTelemetryHost(env.packageName, env.processName, info.versionName, code)) return unsupported()

        val crashConfig = "b91.a".from(classLoader)
        install(
            "bugly",
            if (crashConfig == null) null else findTelemetryMethod(
                "b91.d".from(classLoader), "f", Context::class.java, crashConfig,
            ),
            if (crashConfig == null) null else findTelemetryMethod(
                "b91.d".from(classLoader), "e", Context::class.java, crashConfig,
            ),
        )
        install(
            "apm",
            findTelemetryMethod(APM_RECORDER.from(classLoader), "g", ByteArray::class.java),
            findTelemetryMethod(APM_RECORDER.from(classLoader), "e", String::class.java),
        )
        install(
            "firebase-events",
            findTelemetryMethod("zz0.r".from(classLoader), "a", String::class.java),
            findTelemetryMethod("zz0.k".from(classLoader), "a", String::class.java),
        )
    }

    private fun install(label: String, target: Method?, caller: Method? = null) {
        if (target == null) {
            log("Telemetry skipped: $label signature unavailable")
            return
        }
        if (caller != null && !runCatching { xposed.deoptimize(caller) }.getOrDefault(false)) {
            log("Telemetry: $label caller deoptimization unavailable")
        }
        runCatching {
            env.replace(target) { param ->
                invokeUnlessTelemetryBlocked(enabled.isEnabled()) { param.invokeOriginalMethod() }
            }
        }.onSuccess {
            log("Telemetry installed: $label")
        }.onFailure {
            log("Telemetry hook failed: $label", it)
        }
    }

    private companion object {
        const val APM_RECORDER = "com.bilibili.opd.app.bizcommon.biliapm.APMRecorder"
    }
}
