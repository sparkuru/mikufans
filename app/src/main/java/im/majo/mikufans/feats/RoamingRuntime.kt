package im.majo.mikufans.feats

import im.majo.mikufans.health.*
import android.content.Context
import android.content.SharedPreferences
import im.majo.mikufans.ModuleSettingsBridge
import kotlin.LazyThreadSafetyMode
import im.majo.mikufans.feats.hook.BottomBarHook
import im.majo.mikufans.feats.hook.BatchRepostHook
import im.majo.mikufans.feats.hook.MultiRecipientShareHook
import im.majo.mikufans.feats.hook.BlockUpdateHook
import im.majo.mikufans.feats.hook.AutoLikeHook
import im.majo.mikufans.feats.hook.AccessKeyHook
import im.majo.mikufans.feats.hook.ChronosPromotionHook
import im.majo.mikufans.feats.hook.DownloadThreadHook
import im.majo.mikufans.feats.hook.DynamicExternalLinkHook
import im.majo.mikufans.feats.hook.PaidEmoticonHook
import im.majo.mikufans.feats.hook.PlaybackReplyHook
import im.majo.mikufans.feats.hook.RelationWebHook
import im.majo.mikufans.feats.hook.RegionDirectoryHook
import im.majo.mikufans.feats.api.LocalVideoApi
import im.majo.mikufans.feats.hook.LiveRoomHook
import im.majo.mikufans.feats.hook.TelemetryHook
import im.majo.mikufans.feats.hook.TeenagersModeHook
import im.majo.mikufans.feats.hook.TryFreeQualityHook
import im.majo.mikufans.feats.hook.FreeCopyHook
import im.majo.mikufans.feats.hook.HomeRecommendAdHook
import im.majo.mikufans.feats.hook.HomeRecommendAutoRefreshHook
import im.majo.mikufans.feats.hook.HomeComponentHideHook
import im.majo.mikufans.feats.hook.HomeTopBarPurifyHook
import im.majo.mikufans.feats.hook.RewardAdHook
import im.majo.mikufans.feats.hook.SettingHook
import im.majo.mikufans.feats.hook.ShareHook
import im.majo.mikufans.feats.hook.SkipVideoAdHook
import im.majo.mikufans.feats.hook.SkipVideoAdProgressHook
import im.majo.mikufans.feats.hook.SplashAdHook
import im.majo.mikufans.feats.hook.StoryPlayerAdHook
import im.majo.mikufans.feats.hook.VideoCommentHook
import im.majo.mikufans.feats.hook.CommentPictureHook
import im.majo.mikufans.feats.hook.VideoDetailBannerAdHook
import im.majo.mikufans.feats.hook.VerticalVideoHook
import im.majo.mikufans.feats.hook.MineProfileHook
import im.majo.mikufans.feats.export.ui.VideoExportHook
import io.github.libxposed.api.XposedInterface

object RoamingRuntime {
    fun isProcessSupported(packageName: String, processName: String): Boolean =
        resolveProcessScope(packageName, processName) != ProcessScope.UNSUPPORTED

    fun start(
        xposed: XposedInterface,
        packageName: String,
        processName: String,
        application: Context,
        classLoader: ClassLoader,
        log: (String, Throwable?) -> Unit,
    ) {
        val env = RoamingEnv(
            xposed = xposed,
            packageName = packageName,
            processName = processName,
            hostContext = application.applicationContext ?: application,
            classLoader = classLoader,
            logger = log,
        )
        val processScope = resolveProcessScope(packageName, processName)

        env.log("mikufans runtime starting for $packageName/$processName")
        if (processScope == ProcessScope.UNSUPPORTED) {
            env.log("mikufans runtime skipped for unsupported process $processName")
            return
        }

        ModuleSettingsBridge.attach(env.hostContext, xposed)

        val hooks = when (processScope) {
            ProcessScope.WEB -> listOf(
                HookId.ShareHook to ::ShareHook,
                HookId.RewardAdHook to ::RewardAdHook,
            )

            ProcessScope.DOWNLOAD -> listOf(
                HookId.DownloadThreadHook to ::DownloadThreadHook,
            )

            ProcessScope.MAIN -> listOf(
                HookId.SettingHook to ::SettingHook,
                HookId.SplashAdHook to ::SplashAdHook,
                HookId.BlockUpdateHook to ::BlockUpdateHook,
                HookId.RelationWebHook to ::RelationWebHook,
                HookId.RegionDirectoryHook to ::RegionDirectoryHook,
                HookId.LiveRoomHook to ::LiveRoomHook,
                HookId.ShareHook to ::ShareHook,
                HookId.BatchRepostHook to ::BatchRepostHook,
                HookId.MultiRecipientShareHook to ::MultiRecipientShareHook,
                HookId.FreeCopyHook to ::FreeCopyHook,
                HookId.DynamicExternalLinkHook to ::DynamicExternalLinkHook,
                HookId.PaidEmoticonHook to ::PaidEmoticonHook,
                HookId.TelemetryHook to ::TelemetryHook,
                HookId.BottomBarHook to ::BottomBarHook,
                HookId.HomeComponentHideHook to ::HomeComponentHideHook,
                HookId.HomeRecommendAdHook to ::HomeRecommendAdHook,
                HookId.VerticalVideoHook to ::VerticalVideoHook,
                HookId.HomeRecommendAutoRefreshHook to ::HomeRecommendAutoRefreshHook,
                HookId.HomeTopBarPurifyHook to ::HomeTopBarPurifyHook,
                HookId.StoryPlayerAdHook to ::StoryPlayerAdHook,
                HookId.VideoDetailBannerAdHook to ::VideoDetailBannerAdHook,
                HookId.TryFreeQualityHook to ::TryFreeQualityHook,
                HookId.ChronosPromotionHook to ::ChronosPromotionHook,
                HookId.SkipVideoAdHook to ::SkipVideoAdHook,
                HookId.SkipVideoAdProgressHook to ::SkipVideoAdProgressHook,
                HookId.RewardAdHook to ::RewardAdHook,
                HookId.AutoLikeHook to ::AutoLikeHook,
                HookId.AccessKeyHook to ::AccessKeyHook,
                HookId.TeenagersModeHook to ::TeenagersModeHook,
                HookId.VideoCommentHook to ::VideoCommentHook,
                HookId.CommentPictureHook to ::CommentPictureHook,
                HookId.MineProfileHook to ::MineProfileHook,
                HookId.VideoExportHook to ::VideoExportHook,
                HookId.LocalVideoApi to ::LocalVideoApi,
                HookId.PlaybackReplyHook to ::PlaybackReplyHook,
            )
            ProcessScope.UNSUPPORTED -> emptyList()
        }

        val stats = mutableListOf<HookStats>()
        val started = android.os.SystemClock.elapsedRealtimeNanos()
        hooks.forEach { (id, factory) ->
            val owner = runCatching { HookStats(id).also(stats::add) }.getOrNull()
            val scoped = RoamingEnv(xposed, packageName, processName, env.hostContext, classLoader, log)
            scoped.health = owner
            val hook = factory(scoped)
            runCatching { owner.installing { hook.startHook() } }
                .onFailure { env.log("Hook failed: ${hook.javaClass.simpleName}", it) }
        }

        runCatching { HealthPublisher.start(env, started, stats) }
        env.log("mikufans runtime started ${hooks.size} hook factories")
    }

    private fun resolveProcessScope(packageName: String, processName: String): ProcessScope {
        val normalizedProcessName = processName.ifBlank { packageName }
        return when {
            normalizedProcessName == packageName -> ProcessScope.MAIN
            normalizedProcessName.endsWith(":web") -> ProcessScope.WEB
            normalizedProcessName.endsWith(":download") -> ProcessScope.DOWNLOAD
            else -> ProcessScope.UNSUPPORTED
        }
    }

    private enum class ProcessScope {
        MAIN,
        WEB,
        DOWNLOAD,
        UNSUPPORTED,
    }
}

class RoamingEnv(
    val xposed: XposedInterface,
    val packageName: String,
    val processName: String,
    val hostContext: Context,
    val classLoader: ClassLoader,
    private val logger: (String, Throwable?) -> Unit,
) {
    internal var health: HookStats? = null

    val prefs: SharedPreferences
        get() = ModuleSettingsBridge.instance

    val moduleContext: Context? by lazy(LazyThreadSafetyMode.NONE) {
        runCatching {
            hostContext.createPackageContext(MODULE_PACKAGE, Context.CONTEXT_IGNORE_SECURITY)
        }
            .onFailure { throwable ->
                logger("Failed to create module context for $MODULE_PACKAGE", throwable)
            }
            .getOrNull()
    }

    fun log(message: String, throwable: Throwable? = null) {
        logger(message, throwable)
    }

    companion object
}

private const val MODULE_PACKAGE = "im.majo.mikufans"

abstract class BaseRoamingHook(
    protected val env: RoamingEnv,
) {
    protected val xposed: XposedInterface
        get() = env.xposed

    protected val classLoader: ClassLoader
        get() = env.classLoader

    protected val prefs: SharedPreferences
        get() = env.prefs

    protected fun log(message: String, throwable: Throwable? = null) {
        env.log(message, throwable)
    }

    protected fun disabled() = healthSkip(Skip.DISABLED)
    protected fun unsupported() = healthSkip(Skip.UNSUPPORTED)

    private fun healthSkip(reason: Skip) {
        runCatching { env.health?.skip(reason) }
    }

    protected fun installPart(block: () -> Unit) = runCatching { env.health.installing(block = block) }

    abstract fun startHook()
}

