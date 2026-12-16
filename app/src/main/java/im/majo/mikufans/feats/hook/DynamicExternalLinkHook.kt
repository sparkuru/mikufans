package im.majo.mikufans.feats.hook

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.text.Spannable
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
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

        runCatching { installRichCommentPress() }
            .onFailure { log("Rich comment links unavailable: ${it.javaClass.simpleName}") }
        runCatching { installCommentPress() }
            .onFailure { log("Comment links unavailable: ${it.javaClass.simpleName}") }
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
        val movement = classLoader.loadClass("com.bilibili.bplus.baseplus.widget.span.b")
        val touch = movement.getDeclaredMethod(
            "onTouchEvent", TextView::class.java, Spannable::class.java, MotionEvent::class.java,
        )
        val press = LinkLongPress({ span ->
            if (!spanType.isInstance(span)) return@LinkLongPress null
            val node = description.get(span) ?: return@LinkLongPress null
            val kind = nodeType.getInt(node)
            val url = readDynamicLinkTarget(
                kind, { target.get(node) as? String }, { goods.get(node) }, { goodsTarget.get(it) as? String },
            )
            if (kind == 6) url else externalTarget(url)
        }, ::copyLongPressedLink)
        env.hookBefore(touch) { param ->
            val view = param.args[0] as? TextView ?: return@hookBefore
            val event = param.args[2] as? MotionEvent ?: return@hookBefore
            if (!viewType.isInstance(view) || !runCatching { press.handle(view, event) }.getOrDefault(false)) return@hookBefore
            // Let the movement method release its pressed span without calling onClick.
            val cancel = MotionEvent.obtain(event)
            try {
                cancel.action = MotionEvent.ACTION_CANCEL
                param.args[2] = cancel
                param.invokeOriginalMethod()
                view.invalidate()
                param.result = true
            } finally {
                cancel.recycle()
            }
        }
    }

    private fun installRichCommentPress() {
        val prefix = "com.bilibili.app.comment3"
        val viewType = classLoader.loadClass("$prefix.ui.widget.RichTextView")
        val ad = classLoader.loadClass("$prefix.data.model.Ad")
        val web = ad.getDeclaredField("e").apply { isAccessible = true }
        val app = ad.getDeclaredField("d").apply { isAccessible = true }
        val raw = ad.getDeclaredField("a").apply { isAccessible = true }
        val goods = richSpanReader("b", "Ad", ad) { model ->
            commentGoodsUrl(app.get(model) as? String, web.get(model) as? String, raw.get(model) as? String)
        }
        val links = runCatching {
            val link = classLoader.loadClass("$prefix.data.model.Link")
            val jump = link.getDeclaredMethod("d")
            val originals = listOf("a", "b").associate { suffix ->
                val type = classLoader.loadClass("${link.name}\$$suffix")
                type to type.getDeclaredField("a").apply { isAccessible = true }
            }
            richSpanReader("j", "Link", link) { model ->
                externalTarget(jump.invoke(model) as? String, originals[model.javaClass]?.get(model) as? String)
            }
        }.onFailure { log("Comment link span unavailable: ${it.javaClass.simpleName}") }.getOrNull()
        val longClick = viewType.getDeclaredMethod("performLongClick", Float::class.javaPrimitiveType, Float::class.javaPrimitiveType)
        env.hookBefore(longClick) { param ->
            runCatching {
                val view = param.thisObject as? TextView ?: return@runCatching
                val x = param.args[0] as Float
                val y = param.args[1] as Float
                val url = goods(view, x, y) ?: links?.invoke(view, x, y) ?: return@runCatching
                if (copyLongPressedLink(view, url)) param.result = true
            }.onFailure { log("Comment links failed: ${it.javaClass.simpleName}") }
        }
    }

    // Comment3 stores the model in the click callback captured by the span.
    private fun richSpanReader(
        name: String,
        processor: String,
        model: Class<*>,
        read: (Any) -> String?,
    ): (TextView, Float, Float) -> String? {
        val prefix = "com.bilibili.app.comment3.ui"
        val spanType = classLoader.loadClass("$prefix.span.$name")
        val callbackType = classLoader.loadClass("$prefix.processor.${processor}Processor\$process\$1\$1")
        val callback = spanType.getDeclaredField("b").apply { isAccessible = true }
        val content = callbackType.getDeclaredField("\$content").apply {
            check(type == model)
            isAccessible = true
        }
        return reader@{ view, x, y ->
            val span = spanAt(view, x, y, spanType) ?: return@reader null
            val action = callback.get(span)
            if (!callbackType.isInstance(action)) return@reader null
            content.get(action)?.let(read)
        }
    }

    private fun installCommentPress() {
        val prefix = "com.bilibili.app.comm.comment2"
        val type = classLoader.loadClass("$prefix.comments.viewmodel.message.j0\$a")
        val info = classLoader.loadClass("$prefix.model.UrlInfo")
        val data = type.getDeclaredField("j").apply { check(this.type == info); isAccessible = true }
        val original = type.getDeclaredField("g").apply { check(this.type == String::class.java); isAccessible = true }
        val itemId = info.getMethod("itemId")
        val valid = info.getMethod("isValid")
        val app = info.getField("appUrl")
        val web = info.getField("pcUrl")
        val press = LinkLongPress({ span ->
            if (!type.isInstance(span)) return@LinkLongPress null
            val meta = data.get(span) ?: return@LinkLongPress null
            if (valid.invoke(meta) != true) return@LinkLongPress null
            val appUrl = app.get(meta) as? String
            val webUrl = web.get(meta) as? String
            val raw = original.get(span) as? String
            if ((itemId.invoke(meta) as Long) > 0) commentGoodsUrl(appUrl, webUrl, raw)
            else externalTarget(appUrl, webUrl, raw)
        }, ::copyLongPressedLink)
        val touch = classLoader.loadClass("df.d").getDeclaredMethod("onTouchEvent", MotionEvent::class.java)
        env.hookBefore(touch) { param ->
            val view = param.thisObject as? TextView ?: return@hookBefore
            val event = param.args[0] as? MotionEvent ?: return@hookBefore
            if (runCatching { press.handle(view, event) }.getOrDefault(false)) param.result = true
        }
    }

    private fun copyLongPressedLink(view: TextView, url: String): Boolean {
        if (classifyDynamicLink(url) == DynamicLinkTarget.UNKNOWN) return false
        copyLink(view.context, url)
        notifyCopied(view.context)
        return true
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
