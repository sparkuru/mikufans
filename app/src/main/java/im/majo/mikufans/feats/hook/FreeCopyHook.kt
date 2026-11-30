package im.majo.mikufans.feats.hook

import android.app.Activity
import android.app.AlertDialog
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.os.Looper
import android.widget.TextView
import im.majo.mikufans.ModuleSettings
import im.majo.mikufans.R
import im.majo.mikufans.feats.BaseRoamingHook
import im.majo.mikufans.feats.RoamingEnv
import im.majo.mikufans.feats.hookBefore
import java.lang.ref.WeakReference
import java.net.URI
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

class FreeCopyHook(env: RoamingEnv) : BaseRoamingHook(env) {
    override fun startHook() {
        ensureActivityTracking()
        val method = ClipboardManager::class.java.getDeclaredMethod("setPrimaryClip", ClipData::class.java)
        env.hookBefore(method) { param ->
            runCatching {
                if (!isRemoveDirectCopyEnabled()) return@runCatching
                if (allowOriginalCopy.get() == true) return@runCatching

                val clip = param.args.firstOrNull() as? ClipData ?: return@runCatching
                val text = extractText(clip) ?: return@runCatching
                if (isDialogSelectionCopy(text) || shouldBypassCopy(text)) return@runCatching

                if (isEnhancedCopyEnabled() && !showCopyDialog(text, clip)) return@runCatching
                param.result = null
            }.onFailure { throwable ->
                log("FreeCopy hook error", throwable)
            }
        }
        log("startHook: FreeCopy, methods=1")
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

    private fun isRemoveDirectCopyEnabled(): Boolean =
        ModuleSettings.isDisableLongPressCopyEnabled(prefs)

    private fun isEnhancedCopyEnabled(): Boolean =
        isRemoveDirectCopyEnabled() && ModuleSettings.isEnhanceLongPressCopyEnabled(prefs)

    private fun extractText(clip: ClipData): CharSequence? =
        clip.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)
            ?.coerceToText(env.hostContext)
            ?.takeIf { it.isNotBlank() }

    private fun shouldBypassCopy(text: CharSequence): Boolean {
        val value = text.toString().trim()
        if (value.matches(BV_ID_REGEX)) return true
        if (isLikelyShareText(value)) return true
        return false
    }

    private fun isLikelyShareText(value: String): Boolean =
        isTitledBilibiliShare(value) ||
            ((value.startsWith("http://") || value.startsWith("https://")) &&
                SHARE_LINK_HOSTS.any { value.contains(it, ignoreCase = true) })

    private fun isDialogSelectionCopy(text: CharSequence): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper()) return false
        val dialog = activeCopyDialog.get()?.get()?.takeIf { it.isShowing } ?: return false
        val message = dialog.findViewById<TextView>(android.R.id.message) ?: return false
        val start = minOf(message.selectionStart, message.selectionEnd)
        val end = maxOf(message.selectionStart, message.selectionEnd)
        if (start < 0 || end <= start || end > message.text.length) return false
        return message.text.subSequence(start, end).toString() == text.toString()
    }

    private fun showCopyDialog(text: CharSequence, clip: ClipData): Boolean {
        val activity = topActivity?.get()
        if (activity == null || activity.isFinishing || activity.isDestroyed) {
            log("FreeCopy skipped dialog because no foreground activity is available")
            return false
        }

        val labels = runCatching {
            val resources = env.hostContext.packageManager.getResourcesForApplication(xposed.moduleApplicationInfo)
            resources.getString(R.string.free_copy_title) to resources.getString(R.string.free_copy_original_button)
        }.onFailure { throwable ->
            log("FreeCopy could not load module resources", throwable)
        }.getOrNull() ?: return false

        activity.runOnUiThread {
            val shown = runCatching {
                if (activity.isFinishing || activity.isDestroyed) return@runCatching false
                if (activeCopyDialog.get()?.get()?.isShowing == true) return@runCatching false
                val themeId = activity.resources.getIdentifier("AppTheme.Dialog.Alert", "style", activity.packageName)
                val builder = if (themeId != 0) {
                    AlertDialog.Builder(activity, themeId)
                } else {
                    AlertDialog.Builder(activity)
                }

                val dialog = builder
                    .setTitle(labels.first)
                    .setMessage(text)
                    .setPositiveButton(labels.second) { _, _ ->
                        val clipboard = activity.getSystemService(ClipboardManager::class.java)
                        runWithOriginalCopy {
                            clipboard.setPrimaryClip(clip)
                        }
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()

                val dialogReference = WeakReference(dialog)
                activeCopyDialog.set(dialogReference)
                dialog.setOnDismissListener { activeCopyDialog.compareAndSet(dialogReference, null) }
                dialog.findViewById<TextView>(android.R.id.message)?.setTextIsSelectable(true)
                true
            }.onFailure { throwable ->
                log("FreeCopy dialog error", throwable)
            }.getOrDefault(false)
            if (!shown) {
                runCatching {
                    val clipboard = env.hostContext.getSystemService(ClipboardManager::class.java)
                    runWithOriginalCopy { clipboard.setPrimaryClip(clip) }
                }.onFailure { throwable ->
                    log("FreeCopy could not restore original copy", throwable)
                }
            }
        }
        return true
    }

    private fun runWithOriginalCopy(block: () -> Unit) {
        allowOriginalCopy.set(true)
        try {
            block()
        } finally {
            allowOriginalCopy.remove()
        }
    }

    private companion object {
        private val callbacksRegistered = AtomicBoolean(false)
        private val allowOriginalCopy = ThreadLocal<Boolean>()
        private val activeCopyDialog = AtomicReference<WeakReference<AlertDialog>?>()
        private val BV_ID_REGEX = Regex("""BV[a-zA-Z0-9]{10}""")
        private val SHARE_LINK_HOSTS = listOf("bilibili.com", "b23.tv", "bili2233.cn")

        @Volatile
        private var topActivity: WeakReference<Activity>? = null
    }
}

internal fun isTitledBilibiliShare(text: String): Boolean {
    val url = TITLED_SHARE_LINK.find(text)?.groupValues?.get(1) ?: return false
    val host = runCatching { URI(url).host?.lowercase(Locale.ROOT) }.getOrNull() ?: return false
    return host == "b23.tv" || host == "bili2233.cn" ||
        host == "bilibili.com" || host.endsWith(".bilibili.com")
}

private val TITLED_SHARE_LINK = Regex("""^【[^\n]*】\s+(https?://\S+)\s*$""")

