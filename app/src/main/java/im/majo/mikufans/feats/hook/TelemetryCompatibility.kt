package im.majo.mikufans.feats.hook

import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal const val TELEMETRY_TARGET_PACKAGE = "com.bilibili.app.in"

internal fun isSupportedTelemetryHost(
    packageName: String,
    processName: String,
    versionName: String?,
    versionCode: Long,
): Boolean = packageName == TELEMETRY_TARGET_PACKAGE &&
    processName == TELEMETRY_TARGET_PACKAGE && versionName == "3.20.4" && versionCode == 8_230_800L

internal fun findTelemetryMethod(owner: Class<*>?, name: String, vararg parameters: Class<*>): Method? {
    val method = runCatching { owner?.getDeclaredMethod(name, *parameters) }.getOrNull() ?: return null
    return method.takeIf { it.returnType == Void.TYPE && !Modifier.isStatic(it.modifiers) }
}

internal inline fun invokeUnlessTelemetryBlocked(enabled: Boolean, original: () -> Any?): Any? =
    if (enabled) null else original()
