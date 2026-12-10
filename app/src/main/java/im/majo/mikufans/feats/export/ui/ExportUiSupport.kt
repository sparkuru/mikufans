package im.majo.mikufans.feats.export.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.res.Resources
import im.majo.mikufans.feats.RoamingEnv

/** Host-styled dialog builder, falling back to the platform dialog theme. */
internal fun hostDialog(activity: Activity): AlertDialog.Builder {
    val themeId = activity.resources.getIdentifier("AppTheme.Dialog.Alert", "style", activity.packageName)
    return if (themeId != 0) {
        AlertDialog.Builder(activity, themeId)
    } else {
        AlertDialog.Builder(activity)
    }
}

internal fun isActivityAlive(activity: Activity): Boolean = !activity.isFinishing && !activity.isDestroyed

internal fun dp(activity: Activity, value: Int): Int =
    (value * activity.resources.displayMetrics.density).toInt().coerceAtLeast(1)

/** Module resources are loaded through libxposed's application information. */
internal fun moduleResources(env: RoamingEnv): Resources? = runCatching {
    env.hostContext.packageManager.getResourcesForApplication(env.xposed.moduleApplicationInfo)
}.getOrNull()

internal fun moduleString(resources: Resources?, id: Int, fallback: String): String =
    resources?.let { current -> runCatching { current.getString(id) }.getOrNull() } ?: fallback
