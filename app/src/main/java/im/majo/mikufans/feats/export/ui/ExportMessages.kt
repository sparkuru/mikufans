package im.majo.mikufans.feats.export.ui

import im.majo.mikufans.feats.export.DashSelection
import im.majo.mikufans.feats.export.ExportErrorCode
import im.majo.mikufans.feats.export.ExportResult
import im.majo.mikufans.feats.export.ExportStateWrite
import im.majo.mikufans.feats.export.MediaOrigin
import im.majo.mikufans.feats.export.TransferPhase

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
    const val OPTION_DOWNLOAD_PART_HINT = "优先下载可用的最高画质"
    const val OPTION_EXPORT_CACHE = "导出已有缓存"
    const val OPTION_EXPORT_CACHE_HINT = "将已缓存的分 P 保存为 MP4"
    const val CACHE_EMPTY = "没有可导出的缓存"
    const val CACHE_UNREADABLE = "无法读取缓存列表。"
    const val PART_PICKER_TITLE = "选择要导出的分 P"
    const val CANCEL = "取消"
    const val CONFIRM = "确定"
    const val QUALITY_AUTO = "自动选择最高可用画质"
    const val QUALITY_LOADING = "正在查询可用画质…"
    const val QUALITY_RETRY = "重试查询"
    const val QUALITY_QUERY_FAILED = "画质查询暂不可用，可重试或使用自动选择。"
    const val QUALITY_EMPTY = "没有可手动选择的 H.264 / AAC 画质，可使用自动选择。"
    const val QUALITY_RESELECT = "重新选择画质"

    const val BUSY = "当前已有导出任务，请等待完成"
    const val LAST_UNFINISHED = "上次任务未完成，可重试"
    const val IDENTITY_UNAVAILABLE = "无法识别当前视频"
    const val PART_IDENTITY_UNAVAILABLE = "无法确认当前分 P，请先播放该分 P 再试。"
    const val TASK_INVALID = "导出失败：任务信息无效。"
    const val PICKER_FAILED = "无法打开系统文件选择器，请重试。"
    const val PICKER_INVALID = "所选文件不可用，请重新选择。"
    const val START_FAILED = "无法开始导出，请重试。"
    const val CANCELLED = "已取消。"

    const val PROGRESS_TITLE = "正在导出视频"
    const val PROGRESS_WAITING = "正在准备导出…"
    const val BACKGROUND = "后台运行"

    /** Notification channel and result title shown under the host package. */
    const val NOTIFICATION_CHANNEL = "视频导出"
    const val NOTIFICATION_RESULT_TITLE = "视频导出"

    private const val SUCCESS = "导出完成"
    private const val PARTIAL_WARNING = "目标文件可能不完整，请检查或删除。"
    private const val TEMP_LEFTOVER = "临时文件可能未清理。"
    private const val STATE_NOT_SAVED = "任务状态未保存，请检查。"
    private const val CANCELLED_PARTIAL = "已取消。目标文件可能不完整，请检查或删除。"

    fun progressText(percent: Int?, phase: TransferPhase = TransferPhase.OUTPUT): String {
        val label = when (phase) {
            TransferPhase.VIDEO -> "正在下载视频轨道"
            TransferPhase.AUDIO -> "正在下载音频轨道"
            TransferPhase.OUTPUT -> "正在导出"
            TransferPhase.DOWNLOAD -> "正在下载音视频"
            TransferPhase.RETRYING -> "正在切换下载来源"
            TransferPhase.MERGING -> "正在合并音视频"
            TransferPhase.RETRYING_OUTPUT -> "正在准备备用保存方式"
            TransferPhase.SAVING -> "正在保存视频"
            TransferPhase.CANCELLING -> "正在取消"
        }
        return if (percent == null) "$label…" else "$label… ${percent.coerceIn(0, 100)}%"
    }

    /** Part label for the cache picker; a direct task has no known part index. */
    fun partLabel(page: Int, partTitle: String): String = if (page > 0) "P$page · $partTitle" else partTitle

    /**
     * Confirmation text before a direct download. The host reply's quality is only an
     * offer: the actual download may fall back to the anonymous public source at a
     * different quality, so this text promises no tier. The codec is fixed because
     * selection accepts only H.264.
     */
    fun directConfirmMessage(): String =
        "将下载当前分 P 的 H.264 视频，实际可用画质以来源为准。"

    /**
     * One success sentence naming the representation that was actually written.
     *
     * A cache export makes no quality claim; a host session or public fallback is
     * labelled so the user can tell it apart from the host reply even when the quality
     * label is the same.
     */
    fun successMessage(qualityId: Int?, codecId: Int?, origin: MediaOrigin? = null): String {
        if (origin == MediaOrigin.CACHE) return "$SUCCESS：已从缓存导出。"
        if (qualityId == null) return "$SUCCESS。"
        val quality = DashSelection.qualityLabel(qualityId)
        val sourceLabel = when (origin) {
            MediaOrigin.SESSION -> SESSION_SOURCE_LABEL
            MediaOrigin.PUBLIC -> PUBLIC_SOURCE_LABEL
            else -> null
        }
        val details = listOfNotNull(
            codecId?.let(DashSelection::codecLabel),
            sourceLabel,
        ).joinToString("，")
        return if (details.isEmpty()) "$SUCCESS：$quality。" else "$SUCCESS：$quality（$details）。"
    }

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
        ExportErrorCode.DIRECT_REPLY_UNAVAILABLE -> "导出失败：还没有获取到当前分 P 的播放信息，请先播放该分 P 再试。"
        ExportErrorCode.DIRECT_REPLY_MISMATCH -> "导出失败：播放信息与当前分 P 不一致，请重新播放该分 P 再试。"
        ExportErrorCode.DIRECT_CONTENT_UNSUPPORTED -> "导出失败：暂不支持此内容类型。"
        ExportErrorCode.DIRECT_RESTRICTED -> "导出失败：该视频受 DRM 或预览限制，无法下载。"
        ExportErrorCode.DIRECT_ADDRESS_UNAVAILABLE -> "导出失败：没有可用的媒体地址。"
        ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE -> "导出失败：无法获取视频源，请稍后重试。"
        ExportErrorCode.PUBLIC_SOURCE_REJECTED -> "导出失败：视频源拒绝了请求。"
        ExportErrorCode.ALL_SOURCES_UNAVAILABLE -> "导出失败：没有可用的视频源；可先在哔哩哔哩缓存该分 P 后再重试。"
        ExportErrorCode.QUALITY_UNAVAILABLE -> "导出失败：所选画质暂不可用，请重新选择画质。系统可能已创建空文件，请自行检查。"
        ExportErrorCode.DOWNLOAD_FAILED -> "导出失败：下载视频时出错。"
        ExportErrorCode.DOWNLOAD_TOO_LARGE -> "导出失败：下载内容超出大小限制。"
    }

    /** One toast sentence for a finished job, including incomplete-output warnings. */
    fun resultMessage(result: ExportResult): String = when (result) {
        ExportResult.Busy -> BUSY

        is ExportResult.Success -> buildString {
            append(successMessage(result.qualityId, result.codecId, result.origin))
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
     *
     * A verified [ownerName] is prefixed as `【UP主昵称】`. Nickname and body are cleaned
     * and bounded separately so a long nickname can never push the `.mp4` suffix away;
     * a blank nickname keeps the previous naming.
     */
    fun suggestedFileName(
        videoTitle: String,
        partTitle: String?,
        page: Int,
        ownerName: String = "",
    ): String {
        val base = partTitle?.trim()?.takeIf { it.isNotEmpty() }
            ?: videoTitle.trim().takeIf { it.isNotEmpty() }
            ?: "P$page"
        val safe = cleanName(base, MAX_NAME_CHARS).ifEmpty { "video" }
        val owner = cleanName(ownerName, MAX_OWNER_CHARS)
        return if (owner.isEmpty()) "$safe.mp4" else "【$owner】$safe.mp4"
    }

    /** Replaces provider-hostile characters, collapses whitespace and bounds length. */
    private fun cleanName(value: String, limit: Int): String = buildString(value.length) {
        value.forEach { char ->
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
        .take(limit)
        .trimEnd()
        .trimEnd { Character.isHighSurrogate(it) }

    private const val MAX_NAME_CHARS = 80
    private const val MAX_OWNER_CHARS = 24
    private const val SESSION_SOURCE_LABEL = "宿主会话"
    private const val PUBLIC_SOURCE_LABEL = "公开来源"
    private const val ILLEGAL_CHARS = "\\/:*?\"<>|"
    private val WHITESPACE = Regex("\\s+")
}
