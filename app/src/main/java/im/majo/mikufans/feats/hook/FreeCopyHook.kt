package im.majo.mikufans.feats.hook

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.view.View
import im.majo.mikufans.ModuleSettings
import im.majo.mikufans.feats.BaseRoamingHook
import im.majo.mikufans.feats.RoamingEnv
import im.majo.mikufans.feats.callMethod
import im.majo.mikufans.feats.hookBefore
import im.majo.mikufans.feats.methodsNamed
import java.lang.ref.WeakReference
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Body-text long press in comments, dynamics and the video introduction.
 * Each entry is hooked individually so no global clipboard interception is
 * needed, and link long presses keep their own earlier handlers.
 */
class FreeCopyHook(env: RoamingEnv) : BaseRoamingHook(env) {
    override fun startHook() {
        if (!isSupportedHost()) return unsupported()
        ensureActivityTracking()
        val dialog = BodyCopyDialog(env, { topActivity?.get() })
        var count = 0
        count += hookCommentCopy(
            "com.bilibili.app.comment3.ui.holder.handle.CommentContentRichTextHandler",
            "comment3",
            dialog,
        )
        count += hookCommentCopy(
            "com.bilibili.app.comment3.ui.nextholder.handle.CommentNextContentRichTextHandler",
            "comment3.next",
            dialog,
        )
        count += hookVideoIntroduction(dialog)
        count += hookDynamicDescCopy(
            "com.bilibili.bplus.followinglist.module.item.desc.b",
            "dynamic.desc",
            dialog,
        )
        count += hookDynamicOpusDescCopy(dialog)
        count += hookOpusTextCopy(dialog)
        log("startHook: FreeCopy, methods=$count")
    }

    private fun hookCommentCopy(className: String, entry: String, dialog: BodyCopyDialog): Int {
        val type = loadClass(className) ?: return 0
        val itemType = loadClass("com.bilibili.app.comment3.data.model.CommentItem") ?: return 0
        val candidates = type.methodsNamed("t").filter { method ->
            Modifier.isStatic(method.modifiers) &&
                method.returnType == Boolean::class.javaPrimitiveType &&
                method.parameterCount == 6 &&
                method.parameterTypes[2] == itemType &&
                method.parameterTypes[5] == View::class.java
        }.toList()
        val method = candidates.singleOrNull()
        if (method == null) {
            log("FreeCopy skipped comment signature: $entry candidates=${candidates.size}")
            return 0
        }
        env.hookBefore(method) { param ->
            runCatching {
                if (!isContentCopyEnabled()) return@runCatching
                val item = param.args.getOrNull(2) ?: return@runCatching
                val raw = item.callMethod("l")?.callMethod("d") as? String ?: return@runCatching
                if (shouldBypassBodyCopy(raw)) return@runCatching
                if (dialog.show(raw)) param.result = true
            }.onFailure { throwable ->
                log("FreeCopy $entry failed: ${throwable.javaClass.simpleName}")
            }
        }
        return 1
    }

    private fun hookVideoIntroduction(dialog: BodyCopyDialog): Int {
        val type = loadClass("com.bilibili.ship.theseus.ugc.intro.ugcheadline.UgcHeadlineService\$c") ?: return 0
        val candidates = type.methodsNamed("x").filter { method ->
            !Modifier.isStatic(method.modifiers) &&
                method.returnType == Void.TYPE &&
                method.parameterCount == 2 &&
                method.parameterTypes[0] == Boolean::class.javaPrimitiveType &&
                method.parameterTypes[1] == String::class.java
        }.toList()
        val method = candidates.singleOrNull()
        if (method == null) {
            log("FreeCopy skipped video introduction signature candidates=${candidates.size}")
            return 0
        }
        env.hookBefore(method) { param ->
            runCatching {
                if (!isContentCopyEnabled()) return@runCatching
                // x(true, ...) copies the AV id; only the body-text path is x(false, ...).
                if (param.args.getOrNull(0) != false) return@runCatching
                val raw = param.args.getOrNull(1) as? String ?: return@runCatching
                if (shouldBypassBodyCopy(raw)) return@runCatching
                if (dialog.show(raw)) param.result = null
            }.onFailure { throwable ->
                log("FreeCopy video introduction failed: ${throwable.javaClass.simpleName}")
            }
        }
        return 1
    }

    private fun hookDynamicDescCopy(className: String, entry: String, dialog: BodyCopyDialog): Int {
        val type = loadClass(className) ?: return 0
        val candidates = type.methodsNamed("e").filter { method ->
            method.returnType == Void.TYPE &&
                method.parameterCount == 3 &&
                method.parameterTypes[0] == Context::class.java
        }.toList()
        val method = candidates.singleOrNull()
        if (method == null) {
            log("FreeCopy skipped $entry signature candidates=${candidates.size}")
            return 0
        }
        env.hookBefore(method) { param ->
            runCatching {
                if (!isContentCopyEnabled()) return@runCatching
                val module = param.args.getOrNull(1) ?: return@runCatching
                val manager = param.args.getOrNull(2) ?: return@runCatching
                val data = module.callMethod("m0") ?: return@runCatching
                val raw = manager.callMethod("z")?.callMethod("k", data) as? String ?: return@runCatching
                if (shouldBypassBodyCopy(raw)) return@runCatching
                if (dialog.show(raw)) param.result = null
            }.onFailure { throwable ->
                log("FreeCopy $entry failed: ${throwable.javaClass.simpleName}")
            }
        }
        return 1
    }

    private fun hookDynamicOpusDescCopy(dialog: BodyCopyDialog): Int {
        val type = loadClass("com.bilibili.bplus.followinglist.module.item.desc.d") ?: return 0
        val candidates = type.methodsNamed("e").filter { method ->
            method.returnType == Void.TYPE &&
                method.parameterCount == 2 &&
                method.parameterTypes[0] == Context::class.java
        }.toList()
        val method = candidates.singleOrNull()
        if (method == null) {
            log("FreeCopy skipped dynamic opus desc signature candidates=${candidates.size}")
            return 0
        }
        env.hookBefore(method) { param ->
            runCatching {
                if (!isContentCopyEnabled()) return@runCatching
                val raw = opusCopyText(param.args.getOrNull(1)) ?: return@runCatching
                if (shouldBypassBodyCopy(raw)) return@runCatching
                if (dialog.show(raw)) param.result = null
            }.onFailure { throwable ->
                log("FreeCopy dynamic opus desc failed: ${throwable.javaClass.simpleName}")
            }
        }
        return 1
    }

    private fun hookOpusTextCopy(dialog: BodyCopyDialog): Int {
        val type = loadClass("com.bilibili.bplus.followinglist.module.item.opustext.a") ?: return 0
        val candidates = type.methodsNamed("f").filter { method ->
            method.returnType == Boolean::class.javaPrimitiveType &&
                method.parameterCount == 3 &&
                method.parameterTypes[0] == Context::class.java
        }.toList()
        val method = candidates.singleOrNull()
        if (method == null) {
            log("FreeCopy skipped opus text signature candidates=${candidates.size}")
            return 0
        }
        env.hookBefore(method) { param ->
            runCatching {
                if (!isContentCopyEnabled()) return@runCatching
                val raw = opusCopyText(param.args.getOrNull(1)) ?: return@runCatching
                if (shouldBypassBodyCopy(raw)) return@runCatching
                if (dialog.show(raw)) param.result = true
            }.onFailure { throwable ->
                log("FreeCopy opus text failed: ${throwable.javaClass.simpleName}")
            }
        }
        return 1
    }

    private fun opusCopyText(data: Any?): String? {
        if (data == null) return null
        val serviceType = loadClass("com.bilibili.bplus.followinglist.opus.OpusSpanService") ?: return null
        val service = runCatching {
            serviceType.getDeclaredField("a").apply { isAccessible = true }.get(null)
        }.getOrNull() ?: return null
        return service.callMethod("e", data) as? String
    }

    private fun loadClass(name: String): Class<*>? =
        runCatching { classLoader.loadClass(name) }
            .onFailure { log("FreeCopy class unavailable: ${name.substringAfterLast('.')}") }
            .getOrNull()

    private fun isContentCopyEnabled(): Boolean =
        runCatching { ModuleSettings.isContentCopyEnabled(prefs) }.getOrDefault(false)

    @Suppress("DEPRECATION")
    private fun isSupportedHost(): Boolean {
        if (env.packageName != TARGET_PACKAGE || env.processName != TARGET_PACKAGE) return false
        val info = runCatching { env.hostContext.packageManager.getPackageInfo(TARGET_PACKAGE, 0) }
            .getOrElse {
                log("FreeCopy skipped: host version unavailable")
                return false
            }
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            info.versionCode.toLong()
        }
        if (info.versionName == TARGET_VERSION && code == TARGET_VERSION_CODE) return true
        log("FreeCopy skipped: unsupported host version")
        return false
    }

    private fun ensureActivityTracking() {
        val application = env.hostContext as? Application ?: return
        if (!callbacksRegistered.compareAndSet(false, true)) return
        application.registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {
                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

                override fun onActivityStarted(activity: Activity) = Unit

                override fun onActivityResumed(activity: Activity) {
                    topActivity = WeakReference(activity)
                }

                override fun onActivityPaused(activity: Activity) = Unit

                override fun onActivityStopped(activity: Activity) = Unit

                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

                override fun onActivityDestroyed(activity: Activity) {
                    if (topActivity?.get() === activity) {
                        topActivity = null
                    }
                }
            },
        )
    }

    private companion object {
        const val TARGET_PACKAGE = "com.bilibili.app.in"
        const val TARGET_VERSION = "3.20.4"
        const val TARGET_VERSION_CODE = 8230800L
        val callbacksRegistered = AtomicBoolean(false)

        @Volatile
        var topActivity: WeakReference<Activity>? = null
    }
}
