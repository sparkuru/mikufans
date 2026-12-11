package im.majo.mikufans.feats.export.ui

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import im.majo.mikufans.R
import im.majo.mikufans.feats.RoamingEnv

internal const val EXPORT_ENTRY_TAG = "mikufans:video-export-entry"

/**
 * Builds the module-owned toolbar action as a sibling of the host's own action.
 *
 * Every visual property is copied from [neighbor], the host's overflow button: layout
 * parameters (size, weight, gravity, margins), padding, background through its constant
 * state (so the pressed/ripple states stay intact), image tint and scale type. Only a
 * property the neighbour does not expose falls back to the host theme. The module icon
 * keeps its 24 dp intrinsic size and is placed by the host's own scale type (CENTER),
 * so the entry matches the native button instead of deriving its own size.
 *
 * A 40 dp button is below the usual 48 dp touch-target guidance; matching the host
 * toolbar was the approved trade-off, and the action keeps a content description and
 * click/focus semantics. If the module resources cannot be loaded, a text button with
 * the same parameters is used instead so the entry never disappears silently.
 */
internal fun buildExportEntryView(
    activity: Activity,
    env: RoamingEnv,
    neighbor: View,
    onClick: () -> Unit,
): View? {
    val resources = moduleResources(env)
    val description = moduleString(
        resources,
        R.string.video_export_entry_description,
        ExportMessages.ENTRY_DESCRIPTION,
    )
    val drawable = resources?.let { current ->
        runCatching { current.getDrawable(R.drawable.ic_export_video, activity.theme) }.getOrNull()
    }
    val neighborImage = neighbor as? ImageView
    val tint = neighborImage?.imageTintList ?: ColorStateList.valueOf(themeTextColor(activity))
    val background = neighbor.background?.constantState?.newDrawable()?.mutate()
        ?: selectableBackground(activity)
    val scaleType = neighborImage?.scaleType ?: ImageView.ScaleType.CENTER

    val view: View = if (drawable != null) {
        ImageView(activity).apply {
            setImageDrawable(drawable)
            imageTintList = tint
            this.scaleType = scaleType
            setPadding(neighbor.paddingLeft, neighbor.paddingTop, neighbor.paddingRight, neighbor.paddingBottom)
            this.background = background
        }
    } else {
        TextView(activity).apply {
            text = moduleString(resources, R.string.video_export_entry_text, ExportMessages.ENTRY_TEXT)
            gravity = Gravity.CENTER
            setTextColor(tint)
            textSize = 13f
            setPadding(neighbor.paddingLeft, neighbor.paddingTop, neighbor.paddingRight, neighbor.paddingBottom)
            this.background = background
        }
    }
    view.layoutParams = copyNeighborLayoutParams(neighbor)
    view.tag = EXPORT_ENTRY_TAG
    view.contentDescription = description
    view.isClickable = true
    view.isFocusable = true
    view.setOnClickListener { onClick() }
    return view
}

/**
 * Clones [neighbor]'s layout parameters, preserving margins and linear-layout weight.
 *
 * The host toolbar action sits in a horizontal `LinearLayout`, but a generic margin
 * copy keeps the entry usable if the host moves it into another container.
 */
internal fun copyNeighborLayoutParams(neighbor: View): ViewGroup.LayoutParams {
    val source = neighbor.layoutParams
        ?: return ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    return when (source) {
        is LinearLayout.LayoutParams -> LinearLayout.LayoutParams(source)
        is ViewGroup.MarginLayoutParams -> ViewGroup.MarginLayoutParams(source)
        else -> ViewGroup.LayoutParams(source)
    }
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
