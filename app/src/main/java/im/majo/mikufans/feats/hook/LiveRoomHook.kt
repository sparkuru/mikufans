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
        if (info.versionName != "3.20.4" || code != 8_230_800L) return unsupported()

        var enabled = false
        if (ModuleSettings.isBlockLiveSwipeEnabled(prefs)) {
            enabled = true
            installPart { blockSwipe() }.onFailure { log("Live swipe unavailable", it) }
        }
        if (prefs.getBoolean(ModuleSettings.KEY_BLOCK_LIVE_POPUPS_ENABLED, false)) {
            enabled = true
            installPart { blockCards() }.onFailure { log("Live cards unavailable", it) }
            installPart { blockAutomaticReservation() }.onFailure { log("Live reservation popup unavailable", it) }
            installPart { blockUserResearch() }.onFailure { log("Live survey popup unavailable", it) }
        }
        if (prefs.getBoolean(ModuleSettings.KEY_BLOCK_LIVE_CART_ENABLED, false)) {
            enabled = true
            installPart { blockShopping() }.onFailure { log("Live shopping unavailable", it) }
        }
        if (!enabled) disabled()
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

    private fun blockAutomaticReservation() {
        val viewModel = "com.bilibili.bililive.room.biz.reverse.viewmodel.LiveRoomReverseViewModel"
        val response = classLoader.loadClass("$viewModel\$getReserveInfo\$1")
        val reportType = classLoader.loadClass("$viewModel\$ReportType")
        val info = classLoader.loadClass("com.bilibili.bililive.room.biz.reverse.bean.LiveRoomReserveInfo")
        val onSuccess = response.getDeclaredMethod("n", info)
        val report = response.getDeclaredField("c").apply { isAccessible = true }
        val manual = response.getDeclaredField("d").apply { isAccessible = true }
        val showDetail = info.getDeclaredField("showReserveDetail").apply { isAccessible = true }
        check(onSuccess.returnType == Void.TYPE && report.type == reportType && reportType.isEnum)
        check(manual.type == Boolean::class.javaPrimitiveType && showDetail.type == Boolean::class.javaPrimitiveType)

        // The same event reaches both the vertical entrance and landscape widget. The
        // callback carries the request's own origin even when responses arrive out of order.
        env.hookBefore(onSuccess) { param ->
            runCatching {
                val callback = param.thisObject ?: return@runCatching false
                val data = param.args.firstOrNull() ?: return@runCatching false
                isAutomaticReservationPopup(
                    report.get(callback) as? Enum<*>,
                    manual.getBoolean(callback),
                    showDetail.getBoolean(data),
                )
            }.onSuccess { suppress ->
                if (suppress) {
                    param.result = null
                    log("Live automatic reservation event suppressed")
                }
            }.onFailure { log("Live reservation event unchanged", it) }
        }
        log("Live reservation popup filter installed")
    }

    private fun blockUserResearch() {
        val callback = classLoader.loadClass(
            "com.bilibili.bililive.room.ui.matchcard.LiveRoomMatchCardViewModel\$addUserResearchCallback\$1",
        )
        val data = classLoader.loadClass(
            "com.bilibili.bililive.videoliveplayer.net.beans.gateway.userinfo.LiveRoomUserResearch",
        )
        val card = classLoader.loadClass(
            "com.bilibili.bililive.videoliveplayer.net.beans.gateway.roominfo.LiveRoomUserResearchCardInfo",
        )
        val enqueue = callback.getDeclaredMethod("invoke", data)
        val show = data.getDeclaredField("show").apply { isAccessible = true }
        val cardInfo = data.getDeclaredField("qoeInfo").apply { isAccessible = true }
        check(enqueue.returnType == Void.TYPE && show.type == java.lang.Boolean::class.java && cardInfo.type == card)

        // Keep the service dispatch and other observers intact; this callback only
        // schedules the survey card, before it enters the shared match-card queue.
        env.hookBefore(enqueue) { param ->
            runCatching {
                val research = param.args.firstOrNull() ?: return@runCatching false
                show.get(research) == true && cardInfo.get(research) != null
            }.onSuccess { suppress ->
                if (suppress) {
                    param.result = null
                    log("Live survey event suppressed")
                }
            }.onFailure { log("Live survey event unchanged", it) }
        }
        log("Live survey popup filter installed")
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

internal fun isAutomaticReservationPopup(reportType: Enum<*>?, manual: Boolean, showDetail: Boolean): Boolean {
    if (manual || !showDetail) return false
    return when (reportType?.name) {
        "WATCH_TIME_REACH", "ATTENTION_ANCHOR", "JOIN_ROOM", "BROADCAST" -> true
        else -> false
    }
}
