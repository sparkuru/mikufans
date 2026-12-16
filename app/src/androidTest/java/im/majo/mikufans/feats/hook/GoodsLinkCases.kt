package im.majo.mikufans.feats.hook

import android.app.Instrumentation
import android.text.SpannableString
import android.text.Spanned
import android.text.style.URLSpan
import android.widget.TextView

internal fun Instrumentation.goodsCases(): List<Pair<String, () -> Unit>> = listOf(
    "adjacent goods, continuation line and trailing whitespace" to {
        var result: Result<Unit>? = null
        runOnMainSync {
            result = runCatching {
                val first = URLSpan("https://example.org/1")
                val second = URLSpan("https://example.org/2")
                val text = SpannableString("【淘】【京东】\n第二行  正文")
                text.setSpan(first, 0, 3, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                text.setSpan(second, 3, 11, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                val view = TextView(targetContext).apply {
                    setPadding(16, 12, 16, 12)
                    this.text = text
                    measure(0, 0)
                    layout(0, 0, measuredWidth, measuredHeight)
                }
                val layout = view.layout
                fun hit(offset: Int, fraction: Float): URLSpan? {
                    val start = layout.getPrimaryHorizontal(offset)
                    val x = start + (layout.getPrimaryHorizontal(offset + 1) - start) * fraction
                    val line = layout.getLineForOffset(offset)
                    val y = (layout.getLineTop(line) + layout.getLineBottom(line)) / 2f
                    return spanAt(view, x + view.totalPaddingLeft, y + view.totalPaddingTop, URLSpan::class.java)
                }
                check(hit(2, .9f) === first)
                check(hit(3, .1f) === second)
                check(hit(10, .9f) === second)
                check(hit(11, .1f) == null)
                check(hit(13, .5f) == null)
                check(spanAt(view, -1f, 15f, URLSpan::class.java) == null)
            }
        }
        checkNotNull(result).getOrThrow()
    },
)
