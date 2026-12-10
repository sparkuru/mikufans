package im.majo.mikufans.feats.export.ui

import im.majo.mikufans.feats.export.ExportErrorCode
import im.majo.mikufans.feats.export.ExportResult
import im.majo.mikufans.feats.export.ExportStateWrite

/**
 * Fixed, user-visible export text.
 *
 * Nothing here is derived from an exception, a path, an address or a database value:
 * failures are mapped from [ExportErrorCode] only, so a toast can never leak private
 * media information. The text is plain Kotlin so the mapping stays unit-testable.
 */
internal object ExportMessages {
    const val ENTRY_DESCRIPTION = "导出视频"
    const val ENTRY_TEXT = "导出"

    const val DIALOG_TITLE = "导出视频"
    const val OPTION_DOWNLOAD_PART = "下载当前分 P"
    const val OPTION_EXPORT_CACHE = "导出已有缓存"
    const val DIRECT_UNAVAILABLE = "直接下载尚未启用"
    const val CACHE_EMPTY = "没有可导出的缓存"
    const val CACHE_UNREADABLE = "无法读取缓存列表。"
    const val PART_PICKER_TITLE = "选择要导出的分 P"
    const val CANCEL = "取消"
    const val CONFIRM = "确定"

    const val BUSY = "当前已有导出任务，请等待完成"
    const val LAST_UNFINISHED = "上次任务未完成，可重试"
    const val IDENTITY_UNAVAILABLE = "无法识别当前视频"
    const val TASK_INVALID = "导出失败：任务信息无效。"
    const val PICKER_FAILED = "无法打开系统文件选择器，请重试。"
    const val PICKER_INVALID = "所选文件不可用，请重新选择。"
    const val START_FAILED = "无法开始导出，请重试。"
    const val CANCELLED = "已取消。"

    const val PROGRESS_TITLE = "正在导出视频"
    const val PROGRESS_WAITING = "正在准备导出…"

    private const val SUCCESS = "导出完成。"
    private const val PARTIAL_WARNING = "目标文件可能不完整，请检查或删除。"
    private const val TEMP_LEFTOVER = "临时文件可能未清理。"
    private const val STATE_NOT_SAVED = "任务状态未保存，请检查。"
    private const val CANCELLED_PARTIAL = "已取消。目标文件可能不完整，请检查或删除。"

    fun progressText(percent: Int): String = "正在导出… ${percent.coerceIn(0, 100)}%"

    fun partLabel(page: Int, partTitle: String): String = "P$page · $partTitle"

    /** Maps a persisted failure to a fixed sentence; never includes diagnostics. */
    fun errorMessage(code: ExportErrorCode): String = when (code) {
        ExportErrorCode.TASK_INVALID -> TASK_INVALID
        ExportErrorCode.TASK_ALREADY_IN_PROGRESS -> "导出失败：已有导出任务未完成。"
        ExportErrorCode.SOURCE_UNSUPPORTED -> "导出失败：暂不支持此来源。"
        ExportErrorCode.STORAGE_UNAVAILABLE -> "导出失败：无法保存任务状态。"
        ExportErrorCode.TARGET_UNAVAILABLE -> "导出失败：无法写入所选文件。"
        ExportErrorCode.CACHE_DATABASE_MISSING -> "导出失败：未找到缓存数据库。"
        ExportErrorCode.CACHE_ENTRY_NOT_UNIQUE -> "导出失败：缓存记录不唯一。"
        ExportErrorCode.CACHE_IDENTITY_MISMATCH -> "导出失败：缓存内容与所选分 P 不一致。"
        ExportErrorCode.CACHE_NOT_COMPLETED -> "导出失败：该分 P 尚未缓存完成。"
        ExportErrorCode.CACHE_PATH_REJECTED -> "导出失败：拒绝访问该缓存路径。"
        ExportErrorCode.CACHE_TRACKS_MISSING -> "导出失败：缓存中的音视频轨道不完整。"
        ExportErrorCode.CACHE_ACCESS_FAILED -> "导出失败：无法读取缓存内容。"
        ExportErrorCode.SOURCE_UNREADABLE -> "导出失败：无法读取源视频。"
        ExportErrorCode.TRACK_UNSUPPORTED -> "导出失败：暂不支持该音视频格式。"
        ExportErrorCode.REMUX_FAILED -> "导出失败：封装视频时出错。"
        ExportErrorCode.OUTPUT_TOO_LARGE -> "导出失败：视频超出大小限制。"
        ExportErrorCode.OUTPUT_SPACE_INSUFFICIENT -> "导出失败：存储空间不足。"
        ExportErrorCode.OUTPUT_WRITE_FAILED -> "导出失败：写入文件时出错。"
    }

    /** One toast sentence for a finished job, including incomplete-output warnings. */
    fun resultMessage(result: ExportResult): String = when (result) {
        ExportResult.Busy -> BUSY

        is ExportResult.Success -> buildString {
            append(SUCCESS)
            if (result.tempFileLeftover) append(TEMP_LEFTOVER)
            if (result.stateWrite == ExportStateWrite.FAILED) append(STATE_NOT_SAVED)
        }

        is ExportResult.Cancelled -> buildString {
            append(if (result.outputMayBePartial) CANCELLED_PARTIAL else CANCELLED)
            if (result.tempFileLeftover) append(TEMP_LEFTOVER)
            if (result.stateWrite == ExportStateWrite.FAILED) append(STATE_NOT_SAVED)
        }

        is ExportResult.Failure -> buildString {
            append(errorMessage(result.code))
            if (result.outputMayBePartial) append(PARTIAL_WARNING)
            if (result.tempFileLeftover) append(TEMP_LEFTOVER)
            if (result.stateWrite == ExportStateWrite.FAILED) append(STATE_NOT_SAVED)
        }
    }

    /**
     * Suggested `ACTION_CREATE_DOCUMENT` name: the part title, else the video title,
     * with characters that most document providers reject replaced by `_`.
     */
    fun suggestedFileName(videoTitle: String, partTitle: String?, page: Int): String {
        val base = partTitle?.trim()?.takeIf { it.isNotEmpty() }
            ?: videoTitle.trim().takeIf { it.isNotEmpty() }
            ?: "P$page"
        val cleaned = buildString(base.length) {
            base.forEach { char ->
                append(
                    when {
                        char.code < 0x20 || char == '\uFFFE' || char == '\uFFFF' -> ' '
                        char in ILLEGAL_CHARS -> '_'
                        else -> char
                    },
                )
            }
        }
            .replace(WHITESPACE, " ")
            .trim()
            .trim('.')
            .take(MAX_NAME_CHARS)
            .trimEnd()
        val safe = cleaned.trimEnd { Character.isHighSurrogate(it) }.ifEmpty { "video" }
        return "$safe.mp4"
    }

    private const val MAX_NAME_CHARS = 80
    private const val ILLEGAL_CHARS = "\\/:*?\"<>|"
    private val WHITESPACE = Regex("\\s+")
}
