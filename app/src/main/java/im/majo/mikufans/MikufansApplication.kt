package im.majo.mikufans

import android.app.Application

class MikufansApplication : Application() {
    internal val settingsBackupController by lazy { SettingsBackupController(this) }

    override fun onCreate() {
        super.onCreate()
        ModuleRemotePreferences.init(this)
        applyDesktopIconSetting()
    }

    private fun applyDesktopIconSetting() {
        val prefs = getSharedPreferences(ModuleSettings.PREFS_NAME, MODE_PRIVATE)
        val hideIcon = ModuleSettings.isHideDesktopIconEnabled(prefs)
        DesktopIconHelper.applySetting(this, hideIcon)
    }
}
