package im.majo.mikufans.health

import java.lang.ref.WeakReference

internal enum class HookId {
    ShareHook,
    RewardAdHook,
    DownloadThreadHook,
    SettingHook,
    SplashAdHook,
    BlockUpdateHook,
    RelationWebHook,
    RegionDirectoryHook,
    LiveRoomHook,
    BatchRepostHook,
    MultiRecipientShareHook,
    FreeCopyHook,
    DynamicExternalLinkHook,
    PaidEmoticonHook,
    TelemetryHook,
    BottomBarHook,
    HomeComponentHideHook,
    HomeRecommendAdHook,
    VerticalVideoHook,
    HomeRecommendAutoRefreshHook,
    HomeTopBarPurifyHook,
    StoryPlayerAdHook,
    VideoDetailBannerAdHook,
    TryFreeQualityHook,
    ChronosPromotionHook,
    SkipVideoAdHook,
    SkipVideoAdProgressHook,
    AutoLikeHook,
    AccessKeyHook,
    TeenagersModeHook,
    VideoCommentHook,
    CommentPictureHook,
    MineProfileHook,
    VideoExportHook,
    LocalVideoApi,
    PlaybackReplyHook,
}

internal enum class Skip { NONE, DISABLED, UNSUPPORTED }
internal enum class Phase { INSTALL, BEFORE, AFTER, REPLACE }
internal enum class Fault { REFLECTION, LINKAGE, ARGUMENT, STATE, SECURITY, NULL, OTHER }
internal data class Incident(val time: Long, val phase: Phase, val kind: Fault)
internal data class Reading(
    val id: HookId, val skip: Skip, val installed: Int, val failed: Int,
    val calls: Long, val last: Long, val errors: Long, val recent: List<Incident>,
) {
    val status get() = when {
        failed > 0 -> if (installed > 0) "部分成功" else "安装失败"
        installed > 0 -> if (calls > 0) "已触发" else "已安装未触发"
        skip == Skip.DISABLED -> "已关闭"
        skip == Skip.UNSUPPORTED -> "当前版本不支持"
        else -> "未确认"
    }
}

// A registration closure keeps this owner even when registration is deferred.
internal class HookStats(private val id: HookId) {
    private var skip = Skip.NONE
    private var installed = 0
    private var failed = 0
    private var generation = 0L
    private var calls = 0L
    private var last = 0L
    private var errors = 0L
    private val recent = ArrayDeque<Incident>()
    private var registrationError: WeakReference<Throwable>? = null

    @Synchronized fun skip(reason: Skip) { skip = reason }
    @Synchronized fun registered() { installed++ }
    @Synchronized fun hit(): Long {
        calls++
        last = System.currentTimeMillis()
        return generation
    }

    @Synchronized fun failure(error: Throwable, phase: Phase, registration: Boolean = false) {
        if (phase == Phase.INSTALL) {
            // The same throw can cross intercept(), installPart() and startHook().
            if (!registration && registrationError?.get() === error) return
            registrationError = WeakReference(error)
            failed++
        }
        val kind = when (error) {
            is ReflectiveOperationException -> Fault.REFLECTION
            is LinkageError -> Fault.LINKAGE
            is IllegalArgumentException -> Fault.ARGUMENT
            is IllegalStateException -> Fault.STATE
            is SecurityException -> Fault.SECURITY
            is NullPointerException -> Fault.NULL
            else -> Fault.OTHER
        }
        errors++
        if (recent.size == 5) recent.removeFirst()
        recent.addLast(Incident(System.currentTimeMillis(), phase, kind))
    }

    @Synchronized fun read() = Reading(id, skip, installed, failed, calls, last, errors, recent.toList())

    @Synchronized fun callbackFailure(epoch: Long?, error: Throwable, phase: Phase) {
        if (generation == epoch) failure(error, phase)
    }

    @Synchronized fun reset() {
        generation++
        calls = 0
        errors = 0
        last = 0
        failed = 0
        registrationError = null
        recent.clear()
    }
}

internal inline fun HookStats?.installing(registration: Boolean = false, block: () -> Unit) {
    try {
        block()
    } catch (error: Throwable) {
        runCatching { this?.failure(error, Phase.INSTALL, registration) }
        throw error
    }
    if (registration) runCatching { this?.registered() }
}

internal inline fun <T> HookStats?.callback(phase: Phase, original: () -> Throwable?, block: () -> T): T {
    val epoch = runCatching { this?.hit() }.getOrNull()
    try {
        return block()
    } catch (error: Throwable) {
        runCatching { if (error !== original()) this?.callbackFailure(epoch, error, phase) }
        throw error
    }
}
