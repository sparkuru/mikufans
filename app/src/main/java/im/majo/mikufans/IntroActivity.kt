package im.majo.mikufans

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class IntroActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)

        val versionName = runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrDefault("unknown")
        val backgroundColor = Color.parseColor("#F6F7F8")

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(backgroundColor)
            setPadding(dp(20), dp(24), dp(20), dp(24))
            addView(createTitle())
            addView(createCard(getString(R.string.intro_module_title), getString(R.string.intro_module_body, versionName)))
            addView(
                createCard(
                    getString(R.string.intro_desc_title),
                    getString(R.string.intro_desc_body),
                ),
            )
            addView(
                createCard(
                    getString(R.string.intro_entry_title),
                    getString(R.string.intro_entry_body),
                ),
            )
            addView(
                createCard(
                    getString(R.string.intro_features_title),
                    getString(R.string.intro_features_body),
                ),
            )
            addView(
                createCard(
                    getString(R.string.intro_open_settings_title),
                    getString(R.string.intro_open_settings_body),
                ) {
                    startActivity(Intent(this@IntroActivity, SettingsActivity::class.java))
                },
            )
            addView(
                createCard(
                    getString(R.string.intro_launcher_title),
                    getString(R.string.intro_launcher_body),
                ),
            )
        }

        val scrollView = ScrollView(this).apply {
            setBackgroundColor(backgroundColor)
            addView(
                content,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        setContentView(scrollView)
        configureSystemBarAppearance(backgroundColor, backgroundColor)
        applyWindowInsets(scrollView)
    }

    @Suppress("DEPRECATION")
    private fun applyWindowInsets(root: ScrollView) {
        val paddingLeft = root.paddingLeft
        val paddingTop = root.paddingTop
        val paddingRight = root.paddingRight
        val paddingBottom = root.paddingBottom
        root.setOnApplyWindowInsetsListener { _, insets ->
            val safeInsets = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val safe = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                intArrayOf(safe.left, safe.top, safe.right, safe.bottom)
            } else {
                val left = insets.systemWindowInsetLeft
                val top = insets.systemWindowInsetTop
                val right = insets.systemWindowInsetRight
                val bottom = insets.systemWindowInsetBottom
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val cutout = insets.displayCutout
                    intArrayOf(
                        maxOf(left, cutout?.safeInsetLeft ?: 0),
                        maxOf(top, cutout?.safeInsetTop ?: 0),
                        maxOf(right, cutout?.safeInsetRight ?: 0),
                        maxOf(bottom, cutout?.safeInsetBottom ?: 0),
                    )
                } else {
                    intArrayOf(left, top, right, bottom)
                }
            }
            root.setPadding(
                paddingLeft + safeInsets[0],
                paddingTop + safeInsets[1],
                paddingRight + safeInsets[2],
                paddingBottom + safeInsets[3],
            )
            insets
        }
        root.requestApplyInsets()
    }

    private fun createTitle(): TextView {
        return TextView(this).apply {
            text = getString(R.string.intro_title)
            textSize = 28f
            setTextColor(Color.parseColor("#111111"))
            setPadding(0, 0, 0, dp(16))
        }
    }

    private fun createCard(title: String, body: String, onClick: (() -> Unit)? = null): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.WHITE)
            setPadding(dp(16), dp(16), dp(16), dp(16))
            if (onClick != null) {
                isClickable = true
                isFocusable = true
                val attrs = context.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
                foreground = attrs.getDrawable(0)
                attrs.recycle()
                setOnClickListener { onClick() }
            }
            layoutParams = ViewGroup.MarginLayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = dp(12)
            }

            addView(TextView(this@IntroActivity).apply {
                text = title
                textSize = 15f
                setTextColor(Color.parseColor("#C52E60"))
            })
            addView(TextView(this@IntroActivity).apply {
                text = body
                textSize = 16f
                setTextColor(Color.parseColor("#222222"))
                setPadding(0, dp(8), 0, 0)
            })
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
