package im.majo.mikufans.health

import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun time(value: Long) = if (value == 0L) "无" else
    SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date(value))

internal fun Version.description(): String {
    val host = if (host3204) "3.20.4" else "其他版本"
    return "国际版 $host · 模块版本号 $module\nAndroid API $android · 框架版本号 $framework · Xposed API $api"
}

internal fun Reading.summary() =
    "${id.name} · $status\n回调 $calls 次 · 异常 $errors 次\n最近回调 ${time(last)}"

internal fun Reading.detail() = buildString {
    append("注册成功 $installed 项 · 失败 $failed 项")
    for (event in recent.asReversed()) {
        val stage = when (event.phase) {
            Phase.INSTALL -> "安装"
            Phase.BEFORE -> "前置回调"
            Phase.AFTER -> "后置回调"
            Phase.REPLACE -> "替换回调"
        }
        append("\n${time(event.time)} · $stage · ${event.kind}")
    }
}

internal fun summary(selected: List<Snapshot>) = selected.joinToString("\n\n") { s ->
    "${s.run.scope.title} · 宿主采集 ${time(s.captured)}\n${s.version.description()}\n" +
        s.hooks.joinToString("\n") { it.summary() + "\n" + it.detail() }
}

// Only enum identifiers and primitive values enter the document. No IPC metadata.
internal fun report(history: History): String = history.runs.joinToString(
    prefix = """{"format":"mikufans-hook-health","version":1,"runs":[""",
    postfix = "]}",
) { s ->
    val hooks = s.hooks.joinToString { h ->
        val incidents = h.recent.joinToString {
            """{"time":${it.time},"phase":"${it.phase}","kind":"${it.kind}"}"""
        }
        """{"id":"${h.id}","skip":"${h.skip}","installed":${h.installed},"failed":${h.failed},
            "calls":${h.calls},"last":${h.last},"errors":${h.errors},"recent":[$incidents]}"""
    }
    with(s.version) {
        """{"scope":"${s.run.scope}","captured":${s.captured},"host3204":$host3204,"module":$module,
            "androidApi":$android,"frameworkCode":$framework,"xposedApi":$api,"hooks":[$hooks]}"""
    }
}

internal fun writeReport(history: History, open: () -> OutputStream?) {
    checkNotNull(open()).bufferedWriter().use { it.write(report(history)) }
}
