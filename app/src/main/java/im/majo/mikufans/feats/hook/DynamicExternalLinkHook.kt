package im.majo.mikufans.feats.hook

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.view.View
import android.widget.Toast
import im.majo.mikufans.ModuleSettings
import im.majo.mikufans.R
import im.majo.mikufans.feats.BaseRoamingHook
import im.majo.mikufans.feats.RoamingEnv
import im.majo.mikufans.feats.from
import im.majo.mikufans.feats.hookBefore
import java.lang.reflect.Modifier

class DynamicExternalLinkHook(env: RoamingEnv) : BaseRoamingHook(env) {
    override fun startHook() {
        if (env.packageName != TARGET_PACKAGE || env.processName != TARGET_PACKAGE || !isSupportedVersion()) return

        val spanType = SPAN_CLASS.from(classLoader)
        val descriptionType = DESCRIPTION_CLASS.from(classLoader)
        val goodsType = GOODS_CLASS.from(classLoader)
        val viewType = VIEW_CLASS.from(classLoader)
        if (spanType == null || descriptionType == null || goodsType == null || viewType == null) {
            log("DynamicExternalLink skipped: target classes unavailable")
            return
        }

        val click = runCatching { spanType.getDeclaredMethod("onClick", View::class.java) }.getOrNull()
        val description = runCatching { spanType.getDeclaredField("b") }.getOrNull()
        val target = runCatching { descriptionType.getDeclaredField("c") }.getOrNull()
        val nodeType = runCatching { descriptionType.getDeclaredField("b") }.getOrNull()
        val goods = runCatching { descriptionType.getDeclaredField("i") }.getOrNull()
        val goodsTarget = runCatching { goodsType.getDeclaredField("b") }.getOrNull()
        if (click == null || description == null || target == null || nodeType == null ||
            goods == null || goodsTarget == null || click.returnType != Void.TYPE || Modifier.isStatic(click.modifiers) ||
            description.type != descriptionType || target.type != String::class.java ||
            nodeType.type != Int::class.javaPrimitiveType || goods.type != goodsType ||
            goodsTarget.type != String::class.java ||
            listOf(description, target, nodeType, goods, goodsTarget).any { Modifier.isStatic(it.modifiers) }
        ) {
            log("DynamicExternalLink skipped: target signature unavailable")
            return
        }
        val fieldsAvailable = runCatching {
            listOf(description, target, nodeType, goods, goodsTarget).forEach { it.isAccessible = true }
        }.isSuccess
        if (!fieldsAvailable) {
            log("DynamicExternalLink skipped: target fields inaccessible")
            return
        }

        env.hookBefore(click) { param ->
            runCatching {
                val view = param.args.firstOrNull() as? View ?: return@runCatching
                if (!viewType.isInstance(view) || !ModuleSettings.isCopyDynamicExternalLinkEnabled(prefs)) return@runCatching
                val span = param.thisObject ?: return@runCatching
                val node = description.get(span) ?: return@runCatching
                val raw = readDynamicLinkTarget(
                    nodeType.getInt(node),
                    readDescriptionUri = { target.get(node) as? String },
                    readGoods = { goods.get(node) },
                    readGoodsUri = { item -> goodsTarget.get(item) as? String },
                ) ?: return@runCatching
                val copied = copyDynamicExternalLinkIfEligible(raw, true) { link -> copyLink(view.context, link) }
                if (!copied) return@runCatching
                param.result = null
                notifyCopied(view.context)
            }.onFailure { log("DynamicExternalLink failed: ${it.javaClass.simpleName}") }
        }
        log("DynamicExternalLink installed, methods=1")
    }

    @Suppress("DEPRECATION")
    private fun isSupportedVersion(): Boolean {
        val info = runCatching { env.hostContext.packageManager.getPackageInfo(TARGET_PACKAGE, 0) }.getOrElse {
            log("DynamicExternalLink skipped: host version unavailable")
            return false
        }
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else info.versionCode.toLong()
        if (info.versionName == TARGET_VERSION && code == TARGET_VERSION_CODE) return true
        log("DynamicExternalLink skipped: unsupported host version")
        return false
    }

    private fun copyLink(context: Context, link: String) {
        val clipboard = checkNotNull(context.getSystemService(ClipboardManager::class.java))
        OriginalCopyGuard.preserveDynamicLink { clipboard.setPrimaryClip(ClipData.newPlainText("", link)) }
    }

    private fun notifyCopied(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
        runCatching {
            val resources = context.packageManager.getResourcesForApplication(xposed.moduleApplicationInfo)
            Toast.makeText(context, resources.getString(R.string.copy_dynamic_external_link_done), Toast.LENGTH_SHORT).show()
        }.onFailure { log("DynamicExternalLink feedback unavailable: ${it.javaClass.simpleName}") }
    }

    private companion object {
        const val TARGET_PACKAGE = "com.bilibili.app.in"
        const val TARGET_VERSION = "3.20.4"
        const val TARGET_VERSION_CODE = 8230800L
        const val SPAN_CLASS = "com.bilibili.bplus.followinglist.widget.span.e"
        const val DESCRIPTION_CLASS = "com.bilibili.bplus.followinglist.model.Description"
        const val GOODS_CLASS = "com.bilibili.bplus.followinglist.model.t"
        const val VIEW_CLASS = "com.bilibili.bplus.followinglist.widget.span.DescTextView"
    }
}
