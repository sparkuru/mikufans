package im.majo.mikufans

import android.content.Context
import android.content.SharedPreferences
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import java.io.StringReader
import java.io.StringWriter

internal enum class SettingsRestoreResult {
    SUCCESS,
    PENDING_REMOTE,
    ROLLED_BACK,
    UNCERTAIN,
}

internal class SettingsBackupData internal constructor(internal val values: Map<String, Any>)

internal object SettingsBackup {
    const val MAX_BYTES = 262_144
    private const val FORMAT = "mikufans-settings"
    private const val VERSION = 1
    private const val MAX_SET_ITEMS = 1_024
    private const val MAX_STRING_LENGTH = 4_096

    private val booleanKeys = setOf(
        ModuleSettings.KEY_MINI_PROGRAM_ENABLED,
        ModuleSettings.KEY_PURIFY_SHARE_ENABLED,
        ModuleSettings.KEY_BATCH_REPOST_ENABLED,
        ModuleSettings.KEY_MULTI_SHARE_ENABLED,
        ModuleSettings.KEY_SKIP_REWARD_AD_ENABLED,
        ModuleSettings.KEY_BLOCK_TEENAGERS_MODE_DIALOG_ENABLED,
        ModuleSettings.KEY_SKIP_SPLASH_AD_ENABLED,
        ModuleSettings.KEY_BLOCK_UPDATE_ENABLED,
        ModuleSettings.KEY_SKIP_VIDEO_AD_ENABLED,
        ModuleSettings.KEY_SKIP_VIDEO_AD_AUTO_LIKE_ENABLED,
        ModuleSettings.KEY_SKIP_VIDEO_AD_SETTINGS_VISIBLE,
        ModuleSettings.KEY_ACCESS_KEY_SETTINGS_VISIBLE,
        ModuleSettings.KEY_TRY_FREE_QUALITY_SETTINGS_VISIBLE,
        ModuleSettings.KEY_BLOCK_VIDEO_DETAIL_BANNER_AD_ENABLED,
        ModuleSettings.KEY_BLOCK_CHRONOS_PROMOTION_ENABLED,
        ModuleSettings.KEY_UNLOCK_VIDEO_FEATURES_ENABLED,
        ModuleSettings.KEY_AUTO_LIKE_VIDEO_DETAIL_ENABLED,
        ModuleSettings.KEY_FIX_LIVE_QUALITY_URL_ENABLED,
        ModuleSettings.KEY_PURIFY_HOME_RECOMMEND_AD_ENABLED,
        ModuleSettings.KEY_PURIFY_HOME_RECOMMEND_PICTURE_ENABLED,
        ModuleSettings.KEY_PURIFY_HOME_RECOMMEND_GAME_PROMO_ENABLED,
        ModuleSettings.KEY_HOME_RECOMMEND_VERTICAL_AV_DETAIL_ENABLED,
        ModuleSettings.KEY_BLOCK_LIVE_SWIPE_ENABLED,
        ModuleSettings.KEY_BLOCK_LIVE_POPUPS_ENABLED,
        ModuleSettings.KEY_BLOCK_LIVE_CART_ENABLED,
        ModuleSettings.KEY_BLOCK_HOME_RECOMMEND_AUTO_REFRESH_ENABLED,
        ModuleSettings.KEY_CUSTOM_HOME_RECOMMEND_FILTER_ENABLED,
        ModuleSettings.KEY_HIDE_ALL_HOME_COMPONENTS_ENABLED,
        ModuleSettings.KEY_CUSTOM_HOME_COMPONENT_HIDE_ENABLED,
        ModuleSettings.KEY_PURIFY_STORY_VIDEO_AD_ENABLED,
        ModuleSettings.KEY_CUSTOM_DOWNLOAD_THREAD_ENABLED,
        ModuleSettings.KEY_VIDEO_EXPORT_ENABLED,
        ModuleSettings.KEY_SKIP_MINI_GAME_REWARD_AD_ENABLED,
        ModuleSettings.KEY_BLOCK_LIVE_RESERVATION_ENABLED,
        ModuleSettings.KEY_BLOCK_LIVE_ROOM_QOE_POPUP_ENABLED,
        ModuleSettings.KEY_DISABLE_LONG_PRESS_COPY_ENABLED,
        ModuleSettings.KEY_ENHANCE_LONG_PRESS_COPY_ENABLED,
        ModuleSettings.KEY_CONTENT_COPY_ENABLED,
        ModuleSettings.KEY_COPY_DYNAMIC_EXTERNAL_LINK_ENABLED,
        ModuleSettings.KEY_CUSTOM_BOTTOM_BAR_ENABLED,
        ModuleSettings.KEY_HIDE_HOME_TOP_BAR_PROMOTION_ENABLED,
        ModuleSettings.KEY_HIDE_HOME_SEARCH_DEFAULT_WORD_ENABLED,
        ModuleSettings.KEY_FULL_NUMBER_FORMAT_ENABLED,
        ModuleSettings.KEY_UNLOCK_COMMENT_GIF_ENABLED,
        ModuleSettings.KEY_HIDE_DESKTOP_ICON,
        ModuleSettings.KEY_COMMENT_DISABLE,
        ModuleSettings.KEY_COMMENT_NO_QUICK_REPLY,
        ModuleSettings.KEY_COMMENT_NO_VOTE,
        ModuleSettings.KEY_COMMENT_NO_FOLLOW,
        ModuleSettings.KEY_COMMENT_NO_SEARCH,
        ModuleSettings.KEY_COMMENT_NO_EMPTY_PAGE,
        ModuleSettings.KEY_COMMENT_NO_QOE,
        ModuleSettings.KEY_COMMENT_NO_OPERATION,
        ModuleSettings.KEY_COMMENT_PICTURE_VIEW,
        ModuleSettings.KEY_PAID_EMOTICON_FIX_ENABLED,
        ModuleSettings.KEY_REDUCE_TELEMETRY_ENABLED,
        ModuleSettings.KEY_MINE_REMOVE_VIP,
        ModuleSettings.KEY_MINE_KEEP_VIP_SPACE,
    )

    private val setKeys = setOf(
        ModuleSettings.KEY_SKIP_VIDEO_AD_CATEGORIES,
        ModuleSettings.KEY_HIDDEN_HOME_RECOMMEND_ITEMS,
        ModuleSettings.KEY_HIDDEN_HOME_COMPONENTS,
        ModuleSettings.KEY_PURIFY_STORY_VIDEO_AD_TAGS,
        ModuleSettings.KEY_HIDDEN_BOTTOM_BAR_ITEMS,
    )

    private val modeKeys = ModuleSettings.skipVideoAdCategories.mapTo(mutableSetOf()) {
        ModuleSettings.KEY_SKIP_VIDEO_AD_MODE_PREFIX + it.key
    }

    internal val allowedKeys: Set<String> =
        booleanKeys + setKeys + modeKeys + ModuleSettings.KEY_CUSTOM_DOWNLOAD_CONCURRENCY

    internal val restartScopedDefaults = mapOf(
        ModuleSettings.KEY_BLOCK_UPDATE_ENABLED to ModuleSettings.DEFAULT_BLOCK_UPDATE_ENABLED,
        ModuleSettings.KEY_PAID_EMOTICON_FIX_ENABLED to ModuleSettings.DEFAULT_PAID_EMOTICON_FIX_ENABLED,
        ModuleSettings.KEY_REDUCE_TELEMETRY_ENABLED to ModuleSettings.DEFAULT_REDUCE_TELEMETRY_ENABLED,
        ModuleSettings.KEY_VIDEO_EXPORT_ENABLED to ModuleSettings.DEFAULT_VIDEO_EXPORT_ENABLED,
    )

    fun encode(prefs: SharedPreferences): String {
        val values = validate(snapshot(prefs))
        val output = StringWriter()
        JsonWriter(output).use { writer ->
            writer.beginObject()
            writer.name("format").value(FORMAT)
            writer.name("version").value(VERSION.toLong())
            writer.name("settings").beginObject()
            values.toSortedMap().forEach { (key, value) ->
                writer.name(key)
                when (value) {
                    is Boolean -> writer.value(value)
                    is Int -> writer.value(value.toLong())
                    is Set<*> -> {
                        writer.beginArray()
                        value.map { it as String }.sorted().forEach { writer.value(it) }
                        writer.endArray()
                    }
                    else -> error("Unsupported validated value")
                }
            }
            writer.endObject()
            writer.endObject()
        }
        return output.toString().also { require(it.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) }
    }

    fun decode(json: String): SettingsBackupData {
        require(json.length <= MAX_BYTES)
        require(json.toByteArray(Charsets.UTF_8).size <= MAX_BYTES)
        return JsonReader(StringReader(json)).use { reader ->
            reader.isLenient = false
            val fields = mutableSetOf<String>()
            var format: String? = null
            var version: Int? = null
            var settings: Map<String, Any>? = null
            reader.beginObject()
            while (reader.hasNext()) {
                val field = reader.nextName()
                require(fields.add(field))
                when (field) {
                    "format" -> {
                        require(reader.peek() == JsonToken.STRING)
                        format = reader.nextString()
                    }
                    "version" -> version = readInteger(reader)
                    "settings" -> settings = readSettings(reader)
                    else -> throw IllegalArgumentException("Unknown backup field")
                }
            }
            reader.endObject()
            require(reader.peek() == JsonToken.END_DOCUMENT)
            require(format == FORMAT && version == VERSION && settings != null)
            SettingsBackupData(validate(requireNotNull(settings)))
        }
    }

    fun restore(context: Context, backup: SettingsBackupData): SettingsRestoreResult =
        ModuleRemotePreferences.restoreSettings(context, validate(backup.values))

    internal fun snapshot(prefs: SharedPreferences): Map<String, Any> =
        prefs.all.entries.asSequence()
            .filter { it.key in allowedKeys }
            .associate { (key, value) -> key to copyPreferenceValue(value) }

    internal fun replacement(values: Map<String, Any>): Map<String, Any?> =
        allowedKeys.associateWith { values[it] }

    private fun readSettings(reader: JsonReader): Map<String, Any> {
        val values = mutableMapOf<String, Any>()
        reader.beginObject()
        while (reader.hasNext()) {
            val key = reader.nextName()
            require(key in allowedKeys && key !in values)
            values[key] = when (key) {
                in booleanKeys -> {
                    require(reader.peek() == JsonToken.BOOLEAN)
                    reader.nextBoolean()
                }
                in setKeys -> readStringSet(reader)
                else -> readInteger(reader)
            }
        }
        reader.endObject()
        return values
    }

    private fun readStringSet(reader: JsonReader): Set<String> {
        val values = mutableSetOf<String>()
        reader.beginArray()
        while (reader.hasNext()) {
            require(reader.peek() == JsonToken.STRING && values.size < MAX_SET_ITEMS)
            val value = reader.nextString()
            require(isValidPreferenceString(value) && values.add(value))
        }
        reader.endArray()
        return values.toSet()
    }

    private fun readInteger(reader: JsonReader): Int {
        require(reader.peek() == JsonToken.NUMBER)
        val text = reader.nextString()
        require(text.matches(Regex("-?(0|[1-9][0-9]*)")))
        return requireNotNull(text.toIntOrNull())
    }

    private fun validate(values: Map<String, Any>): Map<String, Any> {
        require(values.keys.all { it in allowedKeys })
        val result = values.mapValues { (key, value) ->
            when (key) {
                in booleanKeys -> requireNotNull(value as? Boolean)
                in setKeys -> {
                    val items = value as? Set<*> ?: throw IllegalArgumentException("Invalid set")
                    require(items.size <= MAX_SET_ITEMS)
                    items.map {
                        val item = it as? String ?: throw IllegalArgumentException("Invalid set item")
                        require(isValidPreferenceString(item))
                        item
                    }.toSet()
                }
                ModuleSettings.KEY_CUSTOM_DOWNLOAD_CONCURRENCY -> {
                    val number = value as? Int ?: throw IllegalArgumentException("Invalid integer")
                    require(number in 1..12)
                    number
                }
                in modeKeys -> {
                    val number = value as? Int ?: throw IllegalArgumentException("Invalid mode")
                    require(number in 0..3)
                    number
                }
                else -> throw IllegalArgumentException("Unknown setting")
            }
        }
        return result
    }

    private fun isValidPreferenceString(value: String): Boolean {
        if (value.length > MAX_STRING_LENGTH) return false
        var index = 0
        while (index < value.length) {
            val char = value[index]
            when {
                char == '\t' || char == '\n' || char == '\r' -> index++
                char < ' ' || char == '\uFFFE' || char == '\uFFFF' -> return false
                Character.isHighSurrogate(char) -> {
                    if (index + 1 >= value.length || !Character.isLowSurrogate(value[index + 1])) return false
                    index += 2
                }
                Character.isLowSurrogate(char) -> return false
                else -> index++
            }
        }
        return true
    }

    private fun copyPreferenceValue(value: Any?): Any = when (value) {
        is Boolean, is Int, is Long, is Float, is String -> value
        is Set<*> -> value.map { it as? String ?: throw IllegalArgumentException("Invalid set item") }.toSet()
        is List<*> -> value.map { it as? String ?: throw IllegalArgumentException("Invalid set item") }.toSet()
        else -> throw IllegalArgumentException("Invalid preference value")
    }
}
