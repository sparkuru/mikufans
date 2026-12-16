package im.majo.mikufans.feats.hook

import android.text.Selection
import android.text.Spannable
import android.text.Spanned
import android.text.style.ClickableSpan
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.TextView
import java.util.WeakHashMap

/** One instance per host touch handler. All callbacks run on the view's UI thread. */
internal class LinkLongPress(
    private val target: (ClickableSpan) -> String?,
    private val copy: (TextView, String) -> Boolean,
) {
    private val pending = WeakHashMap<TextView, Press>()
    private val consumed = WeakHashMap<TextView, Long>()

    private inner class Press(
        val view: TextView,
        val span: ClickableSpan,
        val url: String,
        val x: Float,
        val y: Float,
        val downTime: Long,
    ) : Runnable, View.OnAttachStateChangeListener {
        val slop = ViewConfiguration.get(view.context).scaledTouchSlop

        override fun onViewAttachedToWindow(v: View) = Unit

        override fun onViewDetachedFromWindow(v: View) = cancel()

        fun cancel() {
            pending.remove(view)
            view.removeCallbacks(this)
            view.removeOnAttachStateChangeListener(this)
        }

        override fun run() {
            if (pending[view] !== this) return
            cancel()
            runCatching {
                if (!view.isShown || !view.hasWindowFocus() || !view.isEnabled ||
                    spanAt(view, x, y, ClickableSpan::class.java) !== span || target(span) != url || !copy(view, url)
                ) return
                consumed[view] = downTime
                view.cancelLongPress()
                (view.text as? Spannable)?.let(Selection::removeSelection)
            }
        }
    }

    fun handle(view: TextView, event: MotionEvent): Boolean {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            consumed.remove(view)
            pending[view]?.cancel()
            if (!view.isEnabled || !view.isAttachedToWindow) return false
            val span = spanAt(view, event.x, event.y, ClickableSpan::class.java) ?: return false
            val url = target(span) ?: return false
            val press = Press(view, span, url, event.x, event.y, event.downTime)
            if (view.postDelayed(press, ViewConfiguration.getLongPressTimeout().toLong())) {
                pending[view] = press
                view.addOnAttachStateChangeListener(press)
            }
            return false
        }
        if (consumed[view] == event.downTime) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) consumed.remove(view)
            return action == MotionEvent.ACTION_UP
        }
        val press = pending[view] ?: return false
        val dx = event.x - press.x
        val dy = event.y - press.y
        if (action != MotionEvent.ACTION_MOVE || event.pointerCount != 1 ||
            dx * dx + dy * dy > press.slop * press.slop || spanAt(view, event.x, event.y, ClickableSpan::class.java) !== press.span
        ) {
            press.cancel()
        }
        return false
    }
}

internal fun <T : Any> spanAt(view: TextView, touchX: Float, touchY: Float, type: Class<T>): T? {
    val text = view.text as? Spanned ?: return null
    val layout = view.layout ?: return null
    val x = touchX - view.totalPaddingLeft + view.scrollX
    val y = touchY - view.totalPaddingTop + view.scrollY
    if (!x.isFinite() || !y.isFinite() || y < 0 || y >= layout.height) return null
    val line = layout.getLineForVertical(y.toInt())
    if (x < layout.getLineLeft(line) || x >= layout.getLineRight(line)) return null
    val offset = layout.getOffsetForHorizontal(line, x)
    // Layout returns the nearest caret, which can be just past the last glyph.
    return text.getSpans(offset, offset, type).singleOrNull { span ->
        val start = maxOf(text.getSpanStart(span), layout.getLineStart(line))
        val end = minOf(text.getSpanEnd(span), layout.getLineVisibleEnd(line))
        val left = layout.getPrimaryHorizontal(start)
        val right = if (end == layout.getLineEnd(line)) layout.getLineRight(line)
            else layout.getPrimaryHorizontal(end)
        start < end && x >= left && x < right
    }
}
