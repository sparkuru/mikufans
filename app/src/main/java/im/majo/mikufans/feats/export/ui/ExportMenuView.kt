package im.majo.mikufans.feats.export.ui

import android.app.Activity
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import im.majo.mikufans.R

/** Light/dark colours derived from the final opaque dialog background. */
internal data class ExportMenuPalette(
    val background: Int,
    val title: Int,
    val subtitle: Int,
    val accent: Int,
    val badge: Int,
    val divider: Int,
) {
    companion object {
        fun resolve(activity: Activity): ExportMenuPalette {
            val background = resolveThemeColor(activity, android.R.attr.colorBackgroundFloating)
                ?.takeIf { Color.alpha(it) == 255 }
                ?: defaultBackground(activity)
            val dark = luminance(background) < 0.5f
            val title = if (dark) Color.rgb(244, 244, 247) else Color.rgb(27, 27, 32)
            val accent = if (dark) Color.rgb(255, 139, 175) else Color.rgb(224, 85, 130)
            return ExportMenuPalette(
                background = background,
                title = title,
                subtitle = mix(title, background, 0.62f),
                accent = accent,
                badge = mix(accent, background, if (dark) 0.16f else 0.10f),
                divider = mix(title, background, 0.10f),
            )
        }
    }
}

internal fun exportMenuBackground(activity: Activity, palette: ExportMenuPalette): GradientDrawable =
    GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(activity, 24).toFloat()
        setColor(palette.background)
    }

/**
 * Centered native action menu for the two export sources: a semibold heading, two
 * full-width ripple rows with pink outline icons and one-line hints, a thin divider,
 * and a separate centered cancel action inside a scrolling rounded container.
 *
 * Every row is a single accessibility focus with its combined label; children are
 * hidden from accessibility so an icon is never announced twice.
 */
internal fun buildExportMenuView(
    activity: Activity,
    resources: Resources?,
    palette: ExportMenuPalette,
    onDownload: () -> Unit,
    onExport: () -> Unit,
    onCancel: () -> Unit,
): View {
    val inset = dp(activity, 10)
    val content = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(inset + dp(activity, 2), dp(activity, 8), inset + dp(activity, 2), dp(activity, 8))
    }
    fun addFullWidth(view: View) {
        content.addView(view, fullWidth())
    }
    fun addDivider() {
        content.addView(
            View(activity).apply {
                setBackgroundColor(palette.divider)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 1)).apply {
                leftMargin = inset
                rightMargin = inset
            },
        )
    }

    content.addView(
        TextView(activity).apply {
            text = ExportMessages.DIALOG_TITLE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTypeface(semiboldTypeface())
            setTextColor(palette.title)
            includeFontPadding = false
            gravity = Gravity.CENTER_VERTICAL
            setPadding(inset, dp(activity, 14), inset, dp(activity, 12))
        },
        fullWidth(),
    )

    val actions = listOf(
        MenuAction(
            menuIcon(resources, activity, R.drawable.ic_export_download_outline, android.R.drawable.stat_sys_download),
            ExportMessages.OPTION_DOWNLOAD_PART,
            ExportMessages.OPTION_DOWNLOAD_PART_HINT,
            onDownload,
        ),
        MenuAction(
            menuIcon(resources, activity, R.drawable.ic_export_folder_outline, android.R.drawable.ic_dialog_info),
            ExportMessages.OPTION_EXPORT_CACHE,
            ExportMessages.OPTION_EXPORT_CACHE_HINT,
            onExport,
        ),
    )
    actions.forEachIndexed { index, action ->
        if (index > 0) addDivider()
        addFullWidth(actionRow(activity, palette, action))
    }
    addDivider()
    addFullWidth(
        TextView(activity).apply {
            text = ExportMessages.CANCEL
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(palette.subtitle)
            includeFontPadding = false
            gravity = Gravity.CENTER
            minimumHeight = dp(activity, 48)
            isClickable = true
            isFocusable = true
            background = rowBackground(activity, palette)
            setOnClickListener { onCancel() }
        },
    )

    val radius = dp(activity, 24).toFloat()
    return ScrollView(activity).apply {
        isVerticalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                if (view.width > 0 && view.height > 0) {
                    val safeRadius = radius.coerceAtMost(minOf(view.width, view.height) / 2f)
                    outline.setRoundRect(0, 0, view.width, view.height, safeRadius)
                } else {
                    outline.setEmpty()
                }
            }
        }
        addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
}

private data class MenuAction(
    val icon: Drawable?,
    val title: String,
    val hint: String,
    val onClick: () -> Unit,
)

private fun fullWidth() = LinearLayout.LayoutParams(
    ViewGroup.LayoutParams.MATCH_PARENT,
    ViewGroup.LayoutParams.WRAP_CONTENT,
)

private fun actionRow(activity: Activity, palette: ExportMenuPalette, action: MenuAction): LinearLayout {
    val inset = dp(activity, 10)
    val badgeSize = dp(activity, 40)
    val badge = FrameLayout(activity).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(activity, 12).toFloat()
            setColor(palette.badge)
        }
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    badge.addView(
        ImageView(activity).apply {
            setImageDrawable(action.icon)
            imageTintList = ColorStateList.valueOf(palette.accent)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(activity, 9), dp(activity, 9), dp(activity, 9), dp(activity, 9))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        },
        FrameLayout.LayoutParams(badgeSize, badgeSize),
    )

    val textColumn = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    textColumn.addView(
        TextView(activity).apply {
            text = action.title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(palette.title)
            includeFontPadding = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        },
        fullWidth(),
    )
    textColumn.addView(
        TextView(activity).apply {
            text = action.hint
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(palette.subtitle)
            includeFontPadding = false
            setPadding(0, dp(activity, 3), 0, 0)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        },
        fullWidth(),
    )

    return LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(activity, 72)
        setPadding(inset, dp(activity, 12), inset, dp(activity, 12))
        isClickable = true
        isFocusable = true
        background = rowBackground(activity, palette)
        contentDescription = "${action.title}，${action.hint}"
        addView(badge, LinearLayout.LayoutParams(badgeSize, badgeSize).apply { rightMargin = dp(activity, 14) })
        addView(textColumn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        setOnClickListener { action.onClick() }
    }
}

private fun rowBackground(activity: Activity, palette: ExportMenuPalette): Drawable {
    val value = TypedValue()
    val resolved = runCatching {
        activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, value, true)
    }.getOrDefault(false)
    if (resolved && value.resourceId != 0) {
        val drawable = runCatching { activity.getDrawable(value.resourceId) }.getOrNull()
        if (drawable != null) return drawable
    }
    val ripple = Color.argb(
        30,
        Color.red(palette.accent),
        Color.green(palette.accent),
        Color.blue(palette.accent),
    )
    return RippleDrawable(ColorStateList.valueOf(ripple), null, null)
}

private fun menuIcon(resources: Resources?, activity: Activity, id: Int, fallback: Int): Drawable? =
    resources?.let { current ->
        runCatching { current.getDrawable(id, activity.theme) }.getOrNull()
    } ?: runCatching { activity.getDrawable(fallback) }.getOrNull()

private fun resolveThemeColor(activity: Activity, attr: Int): Int? {
    val value = TypedValue()
    val resolved = runCatching { activity.theme.resolveAttribute(attr, value, true) }.getOrDefault(false)
    if (!resolved) return null
    if (value.resourceId != 0) {
        val color = runCatching { activity.getColorStateList(value.resourceId)?.defaultColor }.getOrNull()
        if (color != null && color != 0) return color
    }
    return if (value.type >= TypedValue.TYPE_FIRST_COLOR_INT &&
        value.type <= TypedValue.TYPE_LAST_COLOR_INT &&
        value.data != 0
    ) {
        value.data
    } else {
        null
    }
}

private fun defaultBackground(activity: Activity): Int {
    val night = activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
        Configuration.UI_MODE_NIGHT_YES
    return if (night) Color.rgb(35, 35, 40) else Color.WHITE
}

private fun luminance(color: Int): Float =
    (Color.red(color) * 299 + Color.green(color) * 587 + Color.blue(color) * 114) / (255f * 1000f)

private fun mix(foreground: Int, background: Int, ratio: Float): Int {
    val keep = 1f - ratio
    return Color.rgb(
        (Color.red(foreground) * ratio + Color.red(background) * keep).toInt().coerceIn(0, 255),
        (Color.green(foreground) * ratio + Color.green(background) * keep).toInt().coerceIn(0, 255),
        (Color.blue(foreground) * ratio + Color.blue(background) * keep).toInt().coerceIn(0, 255),
    )
}

private fun semiboldTypeface(): Typeface =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        Typeface.create(Typeface.DEFAULT, 600, false)
    } else {
        Typeface.DEFAULT_BOLD
    }
