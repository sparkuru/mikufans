package im.majo.mikufans.feats.hook

import java.net.URI

internal const val RELATION_HOST_PACKAGE = "com.bilibili.app.in"
internal const val RELATION_WEB_ACTIVITY = "tv.danmaku.bili.ui.webview.MWebActivity"
internal const val RELATION_MAIN_WEB_ACTIVITY = "tv.danmaku.bili.ui.webview.MWebActivityInMainProcess"
internal const val RELATION_CONTENT_PARENT = "androidx.appcompat.widget.ContentFrameLayout"

internal fun isSupportedRelationHost(
    packageName: String,
    processName: String,
    versionName: String?,
    versionCode: Long,
): Boolean = packageName == RELATION_HOST_PACKAGE &&
    processName == RELATION_HOST_PACKAGE && versionName == "3.20.4" && versionCode == 8_230_800L

internal fun isRelationWebIntent(componentPackage: String?, componentClass: String?, url: String?): Boolean {
    if (componentPackage != RELATION_HOST_PACKAGE || componentClass != RELATION_WEB_ACTIVITY) {
        return false
    }
    return isRelationPageUrl(url)
}

internal fun isRelationMainActivity(
    activityClass: String?,
    componentPackage: String?,
    componentClass: String?,
    url: String?,
): Boolean = activityClass == RELATION_MAIN_WEB_ACTIVITY && componentPackage == RELATION_HOST_PACKAGE &&
    componentClass == RELATION_MAIN_WEB_ACTIVITY && isRelationPageUrl(url)

internal fun isRelationPageUrl(url: String?): Boolean {
    if (url == null) return false
    return runCatching {
        val uri = URI(url)
        uri.scheme.equals("https", ignoreCase = true) &&
            uri.host.equals("space.bilibili.com", ignoreCase = true) &&
            (uri.port == -1 || uri.port == 443) && uri.rawUserInfo == null &&
            uri.rawPath == "/h5/follow"
    }.getOrDefault(false)
}
