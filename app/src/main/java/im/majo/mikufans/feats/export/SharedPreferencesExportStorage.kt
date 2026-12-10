package im.majo.mikufans.feats.export

import android.content.Context

internal class SharedPreferencesExportStorage(context: Context) : ExportStateStorage {
    private val preferences = context.getSharedPreferences(
        ExportStateStore.PREFERENCES_NAME,
        Context.MODE_PRIVATE,
    )

    override fun get(key: String): String? = runCatching {
        preferences.getString(key, null)
    }.getOrNull()

    override fun put(values: Map<String, String?>): Boolean = runCatching {
        val editor = preferences.edit()
        values.forEach { (key, value) ->
            if (value == null) editor.remove(key) else editor.putString(key, value)
        }
        editor.commit()
    }.getOrDefault(false)
}
