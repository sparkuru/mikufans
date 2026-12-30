package im.majo.mikufans.feats.hook

import android.os.Build
import im.majo.mikufans.feats.BaseRoamingHook
import im.majo.mikufans.feats.RoamingEnv
import im.majo.mikufans.feats.export.DirectPlaybackReplies
import im.majo.mikufans.feats.export.DirectPlaybackReply
import im.majo.mikufans.feats.from
import im.majo.mikufans.feats.hookAfter
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Captures the host player's unified play reply for the video export entry.
 *
 * Only the observed 3.20.4 target is accepted: `TheseusPlayableKt.r` is a private static
 * 17-argument method whose 14th (index 13) argument is the `PlayViewUniteReply`. The exact
 * class, method and parameter position are re-validated before hooking; a different build
 * leaves the player untouched.
 *
 * The hook runs after the host method returned and only reads a bounded copy of the reply
 * (identity, content kind, DRM/preview flags, DASH representation counts and addresses)
 * into a small in-memory cache. The original call, its result and its exceptions are not
 * changed, and no address, title or object string is logged.
 */
class PlaybackReplyHook(env: RoamingEnv) : BaseRoamingHook(env) {
    private val captured = AtomicBoolean(false)

    override fun startHook() {
        if (env.packageName != HOST_PACKAGE || env.processName != env.packageName) return
        if (!isSupportedVersion()) {
            log("VideoExport reply hook skipped: unsupported host version")
            return unsupported()
        }
        val facade = FACADE.from(classLoader)
        val replyType = REPLY.from(classLoader)
        if (facade == null || replyType == null) {
            log("VideoExport reply hook skipped: host classes unavailable")
            return
        }
        val method = resolveMethod(facade, replyType)
        if (method == null) {
            log("VideoExport reply hook skipped: playable signature unavailable")
            return
        }
        runCatching {
            method.isAccessible = true
            env.hookAfter(method) { param ->
                runCatching { onReply(param.args.getOrNull(REPLY_ARGUMENT_INDEX)) }
                    .onFailure { error ->
                        log("VideoExport reply capture failed: ${error.javaClass.simpleName}", null)
                    }
            }
        }.onFailure { error ->
            log("VideoExport reply hook failed", error)
            return
        }
        log("startHook: VideoExport reply, methods=1")
    }

    private fun onReply(reply: Any?) {
        val capturedReply = DirectPlaybackReply.capture(reply, System.currentTimeMillis()) ?: return
        DirectPlaybackReplies.process.put(capturedReply)
        if (captured.compareAndSet(false, true)) {
            log("VideoExport reply captured")
        }
    }

    private fun resolveMethod(facade: Class<*>, replyType: Class<*>): Method? {
        val matches = facade.declaredMethods.filter { method ->
            method.name == METHOD_NAME &&
                method.parameterCount == PARAMETER_COUNT &&
                Modifier.isStatic(method.modifiers) &&
                Modifier.isPrivate(method.modifiers) &&
                method.returnType == Any::class.java &&
                method.parameterTypes[REPLY_ARGUMENT_INDEX] == replyType
        }
        return matches.singleOrNull()
    }

    private fun isSupportedVersion(): Boolean {
        val info = runCatching {
            env.hostContext.packageManager.getPackageInfo(env.packageName, 0)
        }.getOrNull() ?: return false
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
        return info.versionName == HOST_VERSION_NAME && versionCode == HOST_VERSION_CODE
    }

    private companion object {
        const val HOST_PACKAGE = "com.bilibili.app.in"
        const val HOST_VERSION_NAME = "3.20.4"
        const val HOST_VERSION_CODE = 8_230_800L
        const val FACADE = "com.bilibili.ship.theseus.keel.player.TheseusPlayableKt"
        const val REPLY = "com.bapis.bilibili.app.playerunite.v1.PlayViewUniteReply"
        const val METHOD_NAME = "r"
        const val PARAMETER_COUNT = 17
        const val REPLY_ARGUMENT_INDEX = 13
    }
}
