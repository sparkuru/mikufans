package im.majo.mikufans.feats.hook

import java.net.URI
import java.util.HashMap

internal fun isSupportedPaidEmoticonVersion(versionName: String?, versionCode: Long): Boolean =
    versionName == "3.20.4" && versionCode == 8_230_800L

internal fun isPaidEmoticonPanelRequest(url: String?, method: String?): Boolean {
    if (!method.equals("GET", ignoreCase = true) || url == null || !url.contains("/x/emote/user/panel")) return false
    return runCatching {
        val uri = URI(url)
        uri.scheme.equals("https", ignoreCase = true) &&
            uri.host.equals("api.bilibili.com", ignoreCase = true) &&
            (uri.port == -1 || uri.port == 443) && uri.rawUserInfo == null && uri.rawFragment == null &&
            uri.rawPath == "/x/emote/user/panel"
    }.getOrDefault(false)
}

internal fun applyPaidEmoticonIdentity(parameters: Any?, compatibleAppKey: String?): Boolean {
    if (parameters == null || parameters.javaClass != HashMap::class.java || compatibleAppKey.isNullOrBlank()) {
        return false
    }
    @Suppress("UNCHECKED_CAST")
    val values = parameters as MutableMap<Any?, Any?>
    val previousApp = values["mobi_app"] as? String ?: return false
    val previousKey = values["appkey"] as? String ?: return false
    val accessKey = values["access_key"] as? String ?: return false
    if (previousApp.isBlank() || previousKey.isBlank() || accessKey.isBlank()) return false

    return try {
        values["mobi_app"] = "android"
        values["appkey"] = compatibleAppKey
        true
    } catch (_: RuntimeException) {
        values["mobi_app"] = previousApp
        values["appkey"] = previousKey
        false
    }
}

internal class PaidEmoticonRequestScope {
    private val current = ThreadLocal<Boolean>()

    fun isActive(): Boolean = current.get() == true

    fun <T> withValue(active: Boolean, block: () -> T): T {
        val previous = current.get()
        current.set(active)
        return try {
            block()
        } finally {
            if (previous == null) current.remove() else current.set(previous)
        }
    }
}
