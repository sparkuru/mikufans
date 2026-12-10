package im.majo.mikufans.feats.export.ui

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import im.majo.mikufans.R
import im.majo.mikufans.feats.RoamingEnv

internal const val EXPORT_ENTRY_TAG = "mikufans:video-export-entry"

/**
 * Builds the module-owned toolbar action.
 *
 * The icon comes from the module's own resources. If those resources cannot be loaded
 * a same-sized text button is used instead, so the entry never disappears silently.
 * Both variants are 48 dp, carry their own content description and use the host
 * theme's primary text colour so the action stays readable in light and dark themes.
 */
internal fun buildExportEntryView(activity: Activity, env: RoamingEnv, onClick: () -> Unit): View? {
    val resources = moduleResources(env)
    val description = moduleString(
        resources,
        R.string.video_export_entry_description,
        ExportMessages.ENTRY_DESCRIPTION,
    )
    val color = themeTextColor(activity)
    val background = selectableBackground(activity)
    val drawable = resources?.let { current ->
        runCatching { current.getDrawable(R.drawable.ic_export_video, activity.theme) }.getOrNull()
    }

    val view: View = if (drawable != null) {
        ImageButton(activity).apply {
            setImageDrawable(drawable)
            imageTintList = ColorStateList.valueOf(color)
            scaleType = ImageView.ScaleType.FIT_CENTER
            val inset = dp(activity, ICON_INSET_DP)
            setPadding(inset, inset, inset, inset)
            this.background = background
        }
    } else {
        TextView(activity).apply {
            text = moduleString(resources, R.string.video_export_entry_text, ExportMessages.ENTRY_TEXT)
            gravity = Gravity.CENTER
            setTextColor(color)
            textSize = 13f
            this.background = background
        }
    }
    view.tag = EXPORT_ENTRY_TAG
    view.contentDescription = description
    view.isClickable = true
    view.isFocusable = true
    view.setOnClickListener { onClick() }
    return view
}

private fun themeTextColor(activity: Activity): Int {
    val value = TypedValue()
    val resolved = runCatching {
        activity.theme.resolveAttribute(android.R.attr.textColorPrimary, value, true)
    }.getOrDefault(false)
    if (!resolved) return Color.DKGRAY
    if (value.resourceId != 0) {
        val fromStateList = runCatching {
            activity.getColorStateList(value.resourceId)?.defaultColor
        }.getOrNull()
        if (fromStateList != null && fromStateList != 0) return fromStateList
    }
    if (value.type >= TypedValue.TYPE_FIRST_COLOR_INT && value.type <= TypedValue.TYPE_LAST_COLOR_INT) {
        if (value.data != 0) return value.data
    }
    return Color.DKGRAY
}

private fun selectableBackground(activity: Activity): Drawable? {
    val value = TypedValue()
    val resolved = runCatching {
        activity.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, value, true)
    }.getOrDefault(false)
    if (!resolved) return null
    return when {
        value.resourceId != 0 -> runCatching { activity.getDrawable(value.resourceId) }.getOrNull()
        value.type >= TypedValue.TYPE_FIRST_COLOR_INT && value.type <= TypedValue.TYPE_LAST_COLOR_INT ->
            ColorDrawable(value.data)

        else -> null
    }
}

private const val ICON_INSET_DP = 12
