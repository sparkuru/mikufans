package im.majo.mikufans.feats.hook

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import im.majo.mikufans.feats.BaseRoamingHook
import im.majo.mikufans.feats.RoamingEnv
import im.majo.mikufans.feats.from
import im.majo.mikufans.feats.hookAfterMethod
import im.majo.mikufans.feats.hookBeforeMethod

class RelationWebHook(env: RoamingEnv) : BaseRoamingHook(env) {
    override fun startHook() {
        if (env.packageName != RELATION_HOST_PACKAGE || env.processName != RELATION_HOST_PACKAGE) return
        if (!isSupportedHost()) return unsupported()

        val count = env.hookBeforeMethod(
            Activity::class.java,
            "startActivityForResult",
            Intent::class.java,
            Int::class.javaPrimitiveType!!,
            Bundle::class.java,
        ) { param ->
            val original = param.args.firstOrNull() as? Intent ?: return@hookBeforeMethod
            val redirected = runCatching { routeRelationIntent(original, ::isMainActivityAvailable) }
                .onFailure { log("RelationWeb routing failed; keeping original activity") }
                .getOrNull() ?: return@hookBeforeMethod
            if (redirected !== original) {
                log("RelationWeb routed to main process")
                param.args[0] = redirected
            }
        }
        if (count == 0) {
            log("RelationWeb skipped: Activity start signature unavailable")
        } else {
            log("RelationWeb hook installed, methods=$count")
        }
        installLayoutHook()
    }

    private fun installLayoutHook() {
        val activityClass = RELATION_MAIN_WEB_ACTIVITY.from(classLoader)
        if (activityClass == null) {
            log("RelationWeb layout skipped: main activity unavailable")
            return
        }
        val count = runCatching {
            env.hookAfterMethod(activityClass, "onCreate", Bundle::class.java) { param ->
                val activity = param.thisObject as? Activity ?: return@hookAfterMethod
                val intent = activity.intent
                if (!isRelationMainActivity(
                        activity.javaClass.name,
                        intent?.component?.packageName,
                        intent?.component?.className,
                        intent?.dataString,
                    )
                ) return@hookAfterMethod
                runCatching { installRelationLayoutCorrection(activity) { message -> log(message) } }
                    .onFailure { log("RelationWeb layout listener registration failed") }
            }
        }.onFailure { log("RelationWeb layout hook registration failed", it) }.getOrDefault(0)
        if (count == 0) {
            log("RelationWeb layout skipped: activity lifecycle signature unavailable")
        } else {
            log("RelationWeb layout hook installed, methods=$count")
        }
    }

    @Suppress("DEPRECATION")
    private fun isSupportedHost(): Boolean {
        val info = runCatching {
            env.hostContext.packageManager.getPackageInfo(RELATION_HOST_PACKAGE, 0)
        }.getOrElse {
            log("RelationWeb skipped: cannot read host version", it)
            return false
        }
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            info.versionCode.toLong()
        }
        if (isSupportedRelationHost(env.packageName, env.processName, info.versionName, versionCode)) return true
        log("RelationWeb skipped: unsupported host version")
        return false
    }

    @Suppress("DEPRECATION")
    private fun isMainActivityAvailable(): Boolean {
        val component = ComponentName(RELATION_HOST_PACKAGE, RELATION_MAIN_WEB_ACTIVITY)
        val packageManager = env.hostContext.packageManager
        val info = runCatching { packageManager.getActivityInfo(component, 0) }
            .onFailure { log("RelationWeb main activity unavailable; keeping original activity") }
            .getOrNull() ?: return false
        val enabledState = runCatching { packageManager.getComponentEnabledSetting(component) }
            .onFailure { log("RelationWeb main activity state unavailable; keeping original activity") }
            .getOrNull() ?: return false
        val disabled = enabledState == PackageManager.COMPONENT_ENABLED_STATE_DISABLED ||
            enabledState == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER ||
            enabledState == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED
        val available = info.packageName == RELATION_HOST_PACKAGE && info.name == RELATION_MAIN_WEB_ACTIVITY &&
            info.processName == RELATION_HOST_PACKAGE && info.enabled && info.applicationInfo.enabled && !disabled
        if (!available) log("RelationWeb main activity unavailable; keeping original activity")
        return available
    }
}

internal fun routeRelationIntent(original: Intent, isMainActivityAvailable: () -> Boolean): Intent {
    val component = original.component ?: return original
    if (original.selector != null || (original.`package` != null && original.`package` != RELATION_HOST_PACKAGE)) {
        return original
    }
    if (!isRelationWebIntent(component.packageName, component.className, original.dataString)) return original
    if (!isMainActivityAvailable()) return original
    return Intent(original).setComponent(ComponentName(RELATION_HOST_PACKAGE, RELATION_MAIN_WEB_ACTIVITY))
}
