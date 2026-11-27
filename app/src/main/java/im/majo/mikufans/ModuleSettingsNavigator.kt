package im.majo.mikufans

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast

object ModuleSettingsNavigator {
    fun open(
        context: Context,
        runtimeValues: Bundle? = null,
        page: String = SettingsActivity.PAGE_ROOT,
    ) {
        val intent = Intent().apply {
            component = ComponentName(MODULE_PACKAGE, SETTINGS_ACTIVITY)
            runtimeValues?.let { putExtra(RuntimeEnvironmentInfo.EXTRA_RUNTIME_VALUES, it) }
            putExtra(SettingsActivity.EXTRA_PAGE, page)
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }

        runCatching { context.startActivity(intent) }
            .onFailure {
                Toast.makeText(context, "无法打开 mikufans 设置", Toast.LENGTH_SHORT).show()
            }
    }

    private const val MODULE_PACKAGE = "im.majo.mikufans"
    private const val SETTINGS_ACTIVITY = "im.majo.mikufans.SettingsActivity"
}
