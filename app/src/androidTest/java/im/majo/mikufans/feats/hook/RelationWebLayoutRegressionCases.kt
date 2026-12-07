package im.majo.mikufans.feats.hook

import android.app.Instrumentation
import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout

internal object RelationWebLayoutRegressionCases {
    fun cases(instrumentation: Instrumentation): List<Pair<String, () -> Unit>> = listOf(
        "relation layout corrects one exact inset and is idempotent" to {
            onMain(instrumentation) {
                val fixture = LayoutFixture(instrumentation.targetContext)
                fixture.layout()
                val correction = RelationWebLayoutCorrection()
                check(correction.apply(fixture.toolbar, fixture.content, 20))
                check(fixture.margin == 80)
                fixture.layout()
                check(fixture.content.top == fixture.toolbar.bottom)
                check(!correction.apply(fixture.toolbar, fixture.content, 20))
                check(fixture.margin == 80)
            }
        },
        "relation layout restores an owned correction before evaluating new insets" to {
            onMain(instrumentation) {
                val fixture = LayoutFixture(instrumentation.targetContext)
                fixture.layout()
                val correction = RelationWebLayoutCorrection()
                check(correction.apply(fixture.toolbar, fixture.content, 20))
                fixture.layout()
                check(correction.apply(fixture.toolbar, fixture.content, 30))
                check(fixture.margin == 100)
                fixture.layout()
                check(!correction.apply(fixture.toolbar, fixture.content, 30))
                check(fixture.margin == 100)
                fixture.margin = 110
                fixture.layout()
                check(correction.apply(fixture.toolbar, fixture.content, 30))
                check(fixture.margin == 80)
            }
        },
        "relation layout ignores missing inset, mismatched geometry and unsafe parents" to {
            onMain(instrumentation) {
                val fixture = LayoutFixture(instrumentation.targetContext)
                fixture.layout()
                val correction = RelationWebLayoutCorrection()
                check(!correction.apply(fixture.toolbar, fixture.content, 0))
                check(!correction.apply(fixture.toolbar, fixture.content, 19))
                check(!correction.apply(View(instrumentation.targetContext), fixture.content, 20))
                check(fixture.margin == 100)
                val params = fixture.content.layoutParams as FrameLayout.LayoutParams
                params.gravity = Gravity.BOTTOM
                fixture.content.layoutParams = params
                fixture.layout()
                check(!correction.apply(fixture.toolbar, fixture.content, 20))
                check(fixture.margin == 100)
            }
        },
        "relation layout restores only margins it still owns" to {
            onMain(instrumentation) {
                val fixture = LayoutFixture(instrumentation.targetContext)
                fixture.layout()
                val correction = RelationWebLayoutCorrection()
                check(correction.apply(fixture.toolbar, fixture.content, 20))
                check(!correction.apply(fixture.toolbar, fixture.content, 20))
                fixture.layout()
                check(correction.restoreOwned())
                check(fixture.margin == 100)
                check(!correction.restoreOwned())
                fixture.layout()
                check(correction.apply(fixture.toolbar, fixture.content, 20))
                fixture.layout()
                fixture.margin = 120
                fixture.layout()
                check(!correction.restoreOwned())
                check(fixture.margin == 120)
            }
        },
        "relation layout does not repeatedly retry an ineffective adjustment" to {
            onMain(instrumentation) {
                val fixture = LayoutFixture(instrumentation.targetContext)
                val correction = RelationWebLayoutCorrection()
                rejectAdjustment(fixture, correction)
                check(!correction.apply(fixture.toolbar, fixture.content, 20))
                check(!correction.stopTracking())
                check(correction.apply(fixture.toolbar, fixture.content, 20))
            }
        },
        "relation layout drops a rejection when a target view is replaced" to {
            onMain(instrumentation) {
                for (replaceToolbar in listOf(true, false)) {
                    val fixture = LayoutFixture(instrumentation.targetContext)
                    val correction = RelationWebLayoutCorrection()
                    rejectAdjustment(fixture, correction)
                    val replacement = View(instrumentation.targetContext)
                    correction.observeViews(
                        if (replaceToolbar) replacement else fixture.toolbar,
                        if (replaceToolbar) fixture.content else replacement,
                    )
                    check(correction.apply(fixture.toolbar, fixture.content, 20))
                }
            }
        },
        "relation layout drops a rejection when layout parameter objects change" to {
            onMain(instrumentation) {
                for (replaceToolbarParams in listOf(true, false)) {
                    val fixture = LayoutFixture(instrumentation.targetContext)
                    val correction = RelationWebLayoutCorrection()
                    rejectAdjustment(fixture, correction)
                    val view = if (replaceToolbarParams) fixture.toolbar else fixture.content
                    val original = view.layoutParams
                    view.layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        if (replaceToolbarParams) 80 else ViewGroup.LayoutParams.MATCH_PARENT,
                    ).apply { if (!replaceToolbarParams) topMargin = 100 }
                    fixture.layout()
                    check(!correction.apply(fixture.toolbar, fixture.content, 0))
                    view.layoutParams = original
                    fixture.layout()
                    check(correction.apply(fixture.toolbar, fixture.content, 20))
                }
            }
        },
        "relation layout drops a rejection when the parent container changes" to {
            onMain(instrumentation) {
                val fixture = LayoutFixture(instrumentation.targetContext)
                val correction = RelationWebLayoutCorrection()
                rejectAdjustment(fixture, correction)
                val toolbarParams = fixture.toolbar.layoutParams
                val contentParams = fixture.content.layoutParams
                fixture.parent.removeView(fixture.toolbar)
                fixture.parent.removeView(fixture.content)
                val replacementParent = FrameLayout(instrumentation.targetContext)
                replacementParent.addView(fixture.toolbar, toolbarParams)
                replacementParent.addView(fixture.content, contentParams)
                layoutParent(replacementParent)
                check(!correction.apply(fixture.toolbar, fixture.content, 0))
                replacementParent.removeView(fixture.toolbar)
                replacementParent.removeView(fixture.content)
                fixture.parent.addView(fixture.toolbar, toolbarParams)
                fixture.parent.addView(fixture.content, contentParams)
                fixture.layout()
                check(correction.apply(fixture.toolbar, fixture.content, 20))
            }
        },
        "relation view search rejects nested and sibling matches" to {
            onMain(instrumentation) {
                val root = FrameLayout(instrumentation.targetContext)
                val outer = FrameLayout(instrumentation.targetContext)
                val inner = View(instrumentation.targetContext)
                root.addView(outer)
                outer.addView(inner)
                check(findOnlyMatchingView(root) { it === outer || it === inner } == null)
                check(findOnlyMatchingView(root) { it === inner } === inner)
                val sibling = View(instrumentation.targetContext)
                root.addView(sibling)
                check(findOnlyMatchingView(root) { it === inner || it === sibling } == null)
            }
        },
        "relation view search rejects trees beyond the traversal limit" to {
            onMain(instrumentation) {
                val root = FrameLayout(instrumentation.targetContext)
                val match = View(instrumentation.targetContext)
                root.addView(match)
                repeat(126) { root.addView(View(instrumentation.targetContext)) }
                check(findOnlyMatchingView(root) { it === match } === match)
                root.addView(View(instrumentation.targetContext))
                check(findOnlyMatchingView(root) { it === match } == null)
            }
        },
    )

    private fun rejectAdjustment(fixture: LayoutFixture, correction: RelationWebLayoutCorrection) {
        fixture.layout()
        check(correction.apply(fixture.toolbar, fixture.content, 20))
        fixture.layout()
        fixture.content.layout(0, 100, 320, 640)
        check(correction.apply(fixture.toolbar, fixture.content, 20))
        check(fixture.margin == 100)
        fixture.layout()
        check(!correction.apply(fixture.toolbar, fixture.content, 20))
    }

    private fun layoutParent(parent: FrameLayout) {
        val width = View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY)
        val height = View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY)
        parent.measure(width, height)
        parent.layout(0, 0, 320, 640)
    }

    private fun onMain(instrumentation: Instrumentation, action: () -> Unit) {
        var failure: Throwable? = null
        instrumentation.runOnMainSync { failure = runCatching(action).exceptionOrNull() }
        failure?.let { throw it }
    }

    private class LayoutFixture(context: Context) {
        val parent = FrameLayout(context)
        val toolbar = View(context)
        val content = FrameLayout(context)

        var margin: Int
            get() = (content.layoutParams as FrameLayout.LayoutParams).topMargin
            set(value) {
                val params = content.layoutParams as FrameLayout.LayoutParams
                params.topMargin = value
                content.layoutParams = params
            }

        init {
            parent.addView(toolbar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 80))
            parent.addView(
                content,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    .apply { topMargin = 100 },
            )
        }

        fun layout() {
            layoutParent(parent)
        }
    }
}
