package tv.danmaku.biliplayerv2.service.interact.biz.model

class AdDanmakuBean(
    private val floatView: Boolean = false,
    private val activities: Boolean = false,
    private val permanent: Boolean = false,
    private val fail: Boolean = false,
) {
    fun isFloatView(): Boolean {
        check(!fail) { "fixture failure" }
        return floatView
    }

    fun isFloatViewActivities(): Boolean = activities
    fun isFloatViewPermanent(): Boolean = permanent
}
