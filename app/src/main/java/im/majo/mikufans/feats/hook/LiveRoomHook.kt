package im.majo.mikufans.feats.hook

import android.os.Build
import android.view.MotionEvent
import im.majo.mikufans.ModuleSettings
import im.majo.mikufans.feats.BaseRoamingHook
import im.majo.mikufans.feats.RoamingEnv
import im.majo.mikufans.feats.hookBefore

class LiveRoomHook(env: RoamingEnv) : BaseRoamingHook(env) {
    @Suppress("DEPRECATION")
    override fun startHook() {
        if (env.packageName != "com.bilibili.app.in" || env.processName != env.packageName) return
        val info = env.hostContext.packageManager.getPackageInfo(env.packageName, 0)
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        if (info.versionName != "3.20.4" || code != 8_230_800L) return

        if (ModuleSettings.isBlockLiveSwipeEnabled(prefs)) {
            runCatching { blockSwipe() }.onFailure { log("Live swipe unavailable", it) }
        }
        if (prefs.getBoolean(ModuleSettings.KEY_BLOCK_LIVE_POPUPS_ENABLED, false)) {
            runCatching { blockCards() }.onFailure { log("Live cards unavailable", it) }
        }
        if (prefs.getBoolean(ModuleSettings.KEY_BLOCK_LIVE_CART_ENABLED, false)) {
            runCatching { blockShopping() }.onFailure { log("Live shopping unavailable", it) }
        }
    }

    private fun blockCards() {
        val views = "com.bilibili.bililive.room.ui.matchcard.views"
        val data = classLoader.loadClass(
            "com.bilibili.bililive.videoliveplayer.net.beans.gateway.roominfo.LiveRoomMatchCardBaseCard",
        )
        // Use the host's own dismissal path to release the card and advance its queue.
        val dismiss = classLoader.loadClass("$views.a").getDeclaredMethod("l", Boolean::class.javaPrimitiveType)
            .apply { isAccessible = true }
        for (type in listOf("Follow", "Interaction", "DanmakuVote")) {
            val bind = classLoader.loadClass("${views}.LiveRoom${type}CardItemView").getDeclaredMethod("f", data)
            env.hookBefore(bind) { param ->
                runCatching {
                    dismiss.invoke(param.thisObject, true)
                    param.result = null
                    log("Live card dismissed: $type")
                }.onFailure { log("Live card dismissal failed", it) }
            }
        }
        log("Live cards installed")
    }

    private fun blockShopping() {
        val shopping = classLoader.loadClass("com.bilibili.bililive.room.biz.shopping.view.LiveRoomShoppingView")
        // NONE uses the host's own cleanup path for both product and recommendation cards.
        val type = classLoader.loadClass("${shopping.name}\$ShoppingViewType")
        val none = type.getDeclaredField("NONE").apply { isAccessible = true }.get(null)
        val show = shopping.declaredMethods.single {
            it.name == "Y4" && it.parameterCount == 5 && it.parameterTypes.first() == type
        }
        val panel = classLoader.loadClass(
            "com.bilibili.bililive.room.ui.roomv3.settinginteractionpanel.widget.LiveOuterPanelViewV2",
        )
        val update = panel.getDeclaredMethod("d", List::class.java)
        val entry = classLoader.loadClass("dh0.h")
        val status = entry.getDeclaredMethod("b")
        val cart = classLoader.loadClass("dh0.t") // Shopping entrance, business ID 33.
        env.hookBefore(update) { param ->
            val items = param.args[0] as? List<*> ?: return@hookBefore
            runCatching {
                val kept = items.filterNot { entry.isInstance(it) && cart.isInstance(status.invoke(it)) }
                if (kept.size != items.size) {
                    param.args[0] = kept
                }
            }.onFailure { log("Live shopping entrance unchanged", it) }
        }
        env.hookBefore(show) { param ->
            if (param.args[0] !== none) {
                param.args[0] = none
                log("Live shopping card hidden")
            }
        }
        log("Live shopping installed")
    }

    private fun blockSwipe() {
        // Only disable gesture handling on the room pager. Child views still receive touches.
        val pager = classLoader.loadClass("com.bilibili.bililive.room.ui.roomv3.vertical.widget.e")
        val handlers = listOf("onInterceptTouchEvent", "onTouchEvent").map { name ->
            pager.getDeclaredMethod(name, MotionEvent::class.java).also {
                check(it.returnType == Boolean::class.javaPrimitiveType)
            }
        }
        handlers.forEach { method -> env.hookBefore(method) { it.result = false } }
        log("LiveSwipe installed, methods=${handlers.size}")
    }
}
