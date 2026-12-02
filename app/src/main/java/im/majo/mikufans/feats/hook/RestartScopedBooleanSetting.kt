package im.majo.mikufans.feats.hook

internal class RestartScopedBooleanSetting(private val readEnabled: () -> Boolean?) {
    private var disabledForProcess = false

    @Synchronized
    fun isEnabled(): Boolean {
        if (disabledForProcess) return false
        val enabled = runCatching(readEnabled).getOrNull() ?: return false
        if (!enabled) disabledForProcess = true
        return enabled
    }
}
