package im.majo.mikufans.feats.hook

internal object ShareBranding {
    const val SIGNATURE = "由 mikufans 分享"
    private const val LEGACY_SIGNATURE = "由 BBZQ 分享"
    private const val WATCHED_PREFIX = "已观看"

    fun brandWatchedContent(content: String): String {
        if (!content.startsWith(WATCHED_PREFIX)) return content
        if (content.endsWith("\n$SIGNATURE")) return content
        if (content.endsWith("\n$LEGACY_SIGNATURE")) {
            return content.dropLast(LEGACY_SIGNATURE.length) + SIGNATURE
        }
        return "$content\n$SIGNATURE"
    }
}
