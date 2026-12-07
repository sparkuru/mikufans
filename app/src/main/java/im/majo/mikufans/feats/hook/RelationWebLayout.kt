package im.majo.mikufans.feats.hook

import android.app.Activity
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.webkit.WebView
import android.widget.FrameLayout
import java.lang.ref.WeakReference
import java.util.ArrayDeque

internal fun installRelationLayoutCorrection(activity: Activity, log: (String) -> Unit) {
    val resources = activity.resources
    val toolbarId = resources.getIdentifier("nav_top_bar", "id", RELATION_HOST_PACKAGE)
    val contentId = resources.getIdentifier("content_frame", "id", RELATION_HOST_PACKAGE)
    if (toolbarId == 0 || contentId == 0) {
        log("RelationWeb layout skipped: target views unavailable")
        return
    }

    val root = activity.window.decorView
    val activityRef = WeakReference(activity)
    val correction = RelationWebLayoutCorrection()
    var failureReported = false
    val listener = object : ViewTreeObserver.OnPreDrawListener {
        override fun onPreDraw(): Boolean {
            val current = activityRef.get()
            if (current == null || current.isDestroyed) {
                correction.dispose()
                root.viewTreeObserver.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
                return true
            }
            val changed = runCatching {
                val intent = current.intent
                val toolbar = root.findViewById<View>(toolbarId)
                val content = root.findViewById<View>(contentId)
                correction.observeViews(toolbar, content)
                val matchingActivity = isRelationMainActivity(
                    current.javaClass.name,
                    intent?.component?.packageName,
                    intent?.component?.className,
                    intent?.dataString,
                )
                val matchingParent = content?.parent?.javaClass?.name == RELATION_CONTENT_PARENT &&
                    toolbar?.parent === content?.parent
                val webView = content?.let(::findOnlyWebView)
                val currentUrl = webView?.url
                when {
                    !matchingActivity || !matchingParent -> correction.stopTracking()
                    currentUrl == null -> correction.restoreOwned()
                    !isRelationPageUrl(currentUrl) -> correction.stopTracking()
                    else -> correction.apply(toolbar, content, statusBarInset(root))
                }
            }.getOrElse {
                if (!failureReported) {
                    log("RelationWeb layout check failed; preserving host layout")
                    failureReported = true
                }
                runCatching { correction.restoreOwned() }.getOrDefault(false)
            }
            return !changed
        }
    }
    root.viewTreeObserver.addOnPreDrawListener(listener)
    log("RelationWeb layout listener installed")
}

@Suppress("DEPRECATION")
private fun statusBarInset(root: View): Int {
    val insets = root.rootWindowInsets ?: return 0
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        insets.getInsets(WindowInsets.Type.statusBars()).top
    } else {
        insets.systemWindowInsetTop
    }
}

private fun findOnlyWebView(root: View): WebView? =
    findOnlyMatchingView(root) { it is WebView } as? WebView

internal fun findOnlyMatchingView(root: View, matches: (View) -> Boolean): View? {
    val pending = ArrayDeque<View>()
    pending.add(root)
    var found: View? = null
    var visited = 0
    while (pending.isNotEmpty()) {
        if (++visited > 128) return null
        val view = pending.removeFirst()
        if (matches(view)) {
            if (found != null) return null
            found = view
        }
        if (view is ViewGroup) {
            if (view.childCount > 128 - visited - pending.size) return null
            for (index in 0 until view.childCount) pending.add(view.getChildAt(index))
        }
    }
    return found
}

internal class RelationWebLayoutCorrection {
    private var applied: AppliedCorrection? = null
    private var rejected: AppliedCorrection? = null

    fun observeViews(toolbar: View?, content: View?) {
        val previous = rejected ?: return
        if (toolbar !== previous.toolbar || content !== previous.content ||
            toolbar?.parent !== previous.parent || content?.parent !== previous.parent ||
            toolbar?.layoutParams !== previous.toolbarParams || content?.layoutParams !== previous.params
        ) rejected = null
    }

    fun stopTracking(): Boolean {
        rejected = null
        return restoreOwned()
    }

    fun dispose() {
        rejected = null
        applied = null
    }

    fun apply(toolbar: View?, content: View?, inset: Int): Boolean {
        observeViews(toolbar, content)
        val previous = applied
        if (previous != null) {
            val previousContent = previous.content
            val previousToolbar = previous.toolbar
            if (toolbar !== previousToolbar || content !== previousContent ||
                previousContent.parent !== previous.parent || previousContent.layoutParams !== previous.params ||
                previousToolbar.layoutParams !== previous.toolbarParams ||
                previous.params.topMargin != previous.adjustedMargin
            ) {
                if (restoreOwned()) return true
            } else {
                if (previousContent.isLayoutRequested || previousToolbar.isLayoutRequested) return false
                if (!hasSafeLayout(previousToolbar, previousContent, previous.parent, previous.params)) {
                    return restoreOwned()
                }
                if (inset == previous.inset && previousToolbar.bottom == previous.toolbarBottom &&
                    previousContent.top == previousToolbar.bottom
                ) return false
                if (inset == previous.inset && previousToolbar.bottom == previous.toolbarBottom) {
                    rejected = previous
                }
                return restoreOwned()
            }
        }

        if (toolbar == null || content == null || inset <= 0) return false
        val parent = content.parent as? FrameLayout ?: return false
        if (toolbar.parent !== parent) return false
        val toolbarParams = toolbar.layoutParams as? FrameLayout.LayoutParams ?: return false
        val params = content.layoutParams as? FrameLayout.LayoutParams ?: return false
        if (!hasSafeLayout(toolbar, content, parent, params)) return false

        val gap = content.top.toLong() - toolbar.bottom.toLong()
        if (gap != inset.toLong() || params.topMargin < inset) return false
        if (rejected?.matchesOriginal(toolbar, content, parent, params, inset) == true) return false
        rejected = null

        val originalMargin = params.topMargin
        val adjustedMargin = originalMargin - inset
        params.topMargin = adjustedMargin
        try {
            content.layoutParams = params
        } catch (error: Throwable) {
            params.topMargin = originalMargin
            throw error
        }
        applied = AppliedCorrection(
            toolbar,
            content,
            parent,
            toolbarParams,
            params,
            originalMargin,
            adjustedMargin,
            inset,
            toolbar.bottom,
            content.top,
        )
        return true
    }

    private fun hasSafeLayout(
        toolbar: View,
        content: View,
        parent: FrameLayout,
        params: FrameLayout.LayoutParams,
    ): Boolean {
        if (content.parent !== parent || toolbar.parent !== parent ||
            content.layoutParams !== params || toolbar.layoutParams !is FrameLayout.LayoutParams
        ) return false
        if (!toolbar.isLaidOut || !content.isLaidOut || toolbar.isLayoutRequested || content.isLayoutRequested ||
            toolbar.visibility != View.VISIBLE || content.visibility != View.VISIBLE ||
            toolbar.width <= 0 || toolbar.height <= 0 || content.width <= 0 || content.height <= 0 ||
            toolbar.left != content.left || toolbar.right != content.right ||
            toolbar.translationX != 0f || toolbar.translationY != 0f ||
            content.translationX != 0f || content.translationY != 0f ||
            toolbar.scaleX != 1f || toolbar.scaleY != 1f || content.scaleX != 1f || content.scaleY != 1f ||
            params.height != ViewGroup.LayoutParams.MATCH_PARENT || !hasTopGravity(params.gravity)
        ) return false
        return true
    }

    fun restoreOwned(): Boolean {
        val previous = applied ?: return false
        val content = previous.content
        val params = previous.params
        if (content.parent !== previous.parent || content.layoutParams !== params ||
            params.topMargin != previous.adjustedMargin
        ) {
            applied = null
            return false
        }
        params.topMargin = previous.originalMargin
        try {
            content.layoutParams = params
        } catch (error: Throwable) {
            params.topMargin = previous.adjustedMargin
            throw error
        }
        applied = null
        return true
    }

    private fun hasTopGravity(gravity: Int): Boolean {
        if (gravity == -1) return true
        val verticalGravity = gravity and Gravity.VERTICAL_GRAVITY_MASK
        return verticalGravity == Gravity.NO_GRAVITY || verticalGravity == Gravity.TOP
    }

    private data class AppliedCorrection(
        val toolbar: View,
        val content: View,
        val parent: FrameLayout,
        val toolbarParams: FrameLayout.LayoutParams,
        val params: FrameLayout.LayoutParams,
        val originalMargin: Int,
        val adjustedMargin: Int,
        val inset: Int,
        val toolbarBottom: Int,
        val originalContentTop: Int,
    ) {
        fun matchesOriginal(toolbar: View, content: View, parent: FrameLayout, params: FrameLayout.LayoutParams, inset: Int): Boolean =
            this.toolbar === toolbar && this.content === content && this.parent === parent && this.params === params &&
                this.toolbarParams === toolbar.layoutParams &&
                this.inset == inset && toolbar.bottom == toolbarBottom && content.top == originalContentTop &&
                params.topMargin == originalMargin
    }
}
