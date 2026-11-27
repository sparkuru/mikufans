package im.majo.mikufans

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.util.Log
import android.view.View
import android.view.WindowInsetsController

@Suppress("DEPRECATION")
internal fun Activity.configureSystemBarAppearance(statusBarColor: Int, navigationBarColor: Int) {
    val darkNavigationBar = Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM &&
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
        window.statusBarColor = statusBarColor
        window.navigationBarColor = if (darkNavigationBar) Color.BLACK else navigationBarColor
    }
    val decor = window.decorView
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
        decor.configureSystemBarIcons(darkNavigationBar)
    } else if (decor.isAttachedToWindow) {
        decor.configureSystemBarIcons(darkNavigationBar)
    } else {
        decor.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) {
                view.removeOnAttachStateChangeListener(this)
                view.configureSystemBarIcons(darkNavigationBar)
            }

            override fun onViewDetachedFromWindow(view: View) = Unit
        })
    }
}

@Suppress("DEPRECATION")
private fun View.configureSystemBarIcons(darkNavigationBar: Boolean) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val controller = windowInsetsController
        if (controller != null) {
            val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            val appearance = if (darkNavigationBar) {
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            } else {
                mask
            }
            controller.setSystemBarsAppearance(appearance, mask)
            return
        }
        Log.w("mikufans", "System bar controller unavailable after attachment; using legacy flags")
    }
    val statusAppearance = systemUiVisibility or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
    systemUiVisibility = if (darkNavigationBar) {
        statusAppearance and View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv()
    } else {
        statusAppearance or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
    }
}
