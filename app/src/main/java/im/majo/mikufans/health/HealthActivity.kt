package im.majo.mikufans.health

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.Window
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import im.majo.mikufans.R
import im.majo.mikufans.applyWindowInsets
import im.majo.mikufans.configureSystemBarAppearance
import java.util.concurrent.Executors

class HealthActivity : Activity() {
    private companion object {
        const val SAVE = 1
        val io = Executors.newSingleThreadExecutor()
    }

    private lateinit var scroll: ScrollView
    private lateinit var column: LinearLayout
    private lateinit var message: TextView
    private lateinit var groups: LinearLayout
    private lateinit var refresh: Button
    private lateinit var actions: Button
    private val tabs = mutableMapOf<Scope, Button>()
    private var activeScope = Scope.MAIN
    private var history = History()
    private var selected = mutableMapOf<Scope, Run>()
    private var responses: Map<Scope, Run>? = null
    private var picking = false
    private var restoreScroll = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        val dark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        setTheme(if (dark) android.R.style.Theme_Material else android.R.style.Theme_Material_Light)
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        picking = savedInstanceState?.getBoolean("picking") == true
        restoreScroll = savedInstanceState?.getInt("scroll") ?: 0
        for (scope in Scope.entries) {
            val run = savedInstanceState?.getLongArray(scope.name) ?: continue
            selected[scope] = Run(scope, run[0].toInt(), run[1], run[2].toInt())
        }
        val pad = dp(16)
        column = vertical().apply { setPadding(pad, pad, pad, pad) }
        scroll = ScrollView(this).apply { addView(column) }
        setContentView(scroll)
        if (!dark) configureSystemBarAppearance(Color.WHITE, Color.WHITE)
        applyWindowInsets(scroll)

        val toolbar = row()
        toolbar.button("返回") { finish() }
        refresh = toolbar.button("刷新") { load(true) }
        actions = toolbar.button("更多") {
            AlertDialog.Builder(this).setTitle("诊断记录")
                .setItems(arrayOf("复制各进程所选摘要", "保存全部脱敏历史为 JSON", "清空诊断记录")) { _, index ->
                    when (index) {
                        0 -> copySummary()
                        1 -> saveReport()
                        2 -> confirmClear()
                    }
                }.show()
        }
        column.label(getString(R.string.health_title), true)
        message = column.label("正在读取本机记录…").apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        activeScope = Scope.entries.getOrNull(savedInstanceState?.getInt("scope") ?: 0) ?: Scope.MAIN
        val navigation = row()
        for (scope in Scope.entries) {
            tabs[scope] = navigation.button(scope.title.substringBefore(" ")) {
                activeScope = scope
                showSelected()
            }
        }
        groups = vertical().also { column.addView(it) }
        column.label("每个进程保留最近 5 次运行。回调次数不能证明功能生效。异常退出前未保存的事件可能缺失。")
        load(false)
    }

    private fun row() = LinearLayout(this).also { column.addView(it) }

    private fun copySummary() {
        runCatching {
            val text = summary(Scope.entries.mapNotNull { current(it) })
            checkNotNull(getSystemService(ClipboardManager::class.java))
                .setPrimaryClip(ClipData.newPlainText("Hook 诊断", text))
        }.fold({ toast("已复制脱敏摘要") }, { toast("复制失败") })
    }

    private fun saveReport() {
        runCatching {
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/json"
                putExtra(Intent.EXTRA_TITLE, "mikufans-hook-health.json")
            }, SAVE)
            picking = true
        }.onFailure { toast("无法打开文件选择器") }
    }

    private fun confirmClear() {
        AlertDialog.Builder(this).setTitle("清空全部进程的诊断记录？")
            .setMessage("此操作无法撤销。设置、配置备份和已导出的文件均会保留。")
            .setNegativeButton("取消", null)
            .setPositiveButton("确认清空") { _, _ ->
                busy(true)
                work({ HealthBridge.clear(applicationContext) }) {
                    history = History()
                    responses = null
                    selected.clear()
                    render("已清空本机诊断记录")
                }
            }.show()
    }

    private fun load(active: Boolean) {
        busy(true)
        responses = null
        work({ HealthBridge.read(applicationContext) }) {
            history = it
            if (!active) {
                render("本机历史记录 · 来源为国际版宿主")
                if (restoreScroll > 0) scroll.post { scroll.scrollTo(0, restoreScroll) }
                return@work
            }
            selected.clear()
            render("正在等待各进程响应…", true)
            work({ HealthBridge.request(applicationContext) }) { request ->
                scroll.postDelayed({
                    if (!isDestroyed && !isFinishing) {
                        work({
                            HealthBridge.finish(request) to HealthBridge.read(applicationContext)
                        }) { (answered, latest) ->
                            responses = answered
                            history = latest
                            render("刷新结束 · ${answered.size}/3 个进程响应，未响应时保留历史")
                        }
                    }
                }, 2500)
            }
        }
    }

    private fun current(scope: Scope): Snapshot? =
        history.runs.find { it.run == selected[scope] } ?: history.runs.find { it.run.scope == scope }

    private fun render(status: String, waiting: Boolean = false) {
        message.text = status
        busy(waiting)
        showSelected()
    }

    private fun showSelected() {
        tabs.forEach { (scope, tab) ->
            val active = scope == activeScope
            tab.isSelected = active
            tab.setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
            tab.setBackgroundColor(if (active) 0x33269890 else Color.TRANSPARENT)
        }
        showScope(groups, activeScope)
    }

    private fun showScope(group: LinearLayout, scope: Scope) {
        group.removeAllViews()
        val records = history.runs.filter { it.run.scope == scope }
        val s = current(scope)
        val result = when {
            responses == null -> "本机历史"
            responses?.get(scope) == null -> "未响应 · 未更新"
            responses?.get(scope) == s?.run -> "已响应"
            else -> "历史记录"
        }
        group.label(scope.title, true)
        group.label("$result · " + (s?.let { "采集于 ${time(it.captured)}" } ?: "暂无数据"))
        if (s == null) return
        group.label(s.version.description())
        if (records.size > 1) {
            group.button("切换运行记录（第 ${records.indexOf(s) + 1} / ${records.size} 次，最新在前）") {
                AlertDialog.Builder(this).setTitle(scope.title)
                    .setSingleChoiceItems(records.map { time(it.captured) }.toTypedArray(), records.indexOf(s)) { dialog, index ->
                        selected[scope] = records[index].run
                        dialog.dismiss()
                        showScope(group, scope)
                        group.findViewWithTag<View>(scope)?.requestFocus()
                    }.show()
            }.tag = scope
        }
        group.label("点按 Hook 查看注册明细和最近 5 条异常")
        for (h in s.hooks.sortedByDescending { it.errors }) {
            val detail = TextView(this).apply {
                text = h.detail()
                textSize = 16f
                setPadding(dp(12), dp(8), dp(12), dp(12))
                visibility = View.GONE
            }
            group.button(h.summary()) {
                detail.visibility = if (detail.visibility == View.GONE) View.VISIBLE else View.GONE
            }.gravity = Gravity.START or Gravity.CENTER_VERTICAL
            group.addView(detail)
        }
    }

    private fun busy(value: Boolean) {
        refresh.isEnabled = !value
        actions.isEnabled = !value && history.runs.isNotEmpty()
    }

    private fun <T> work(job: () -> T, done: (T) -> Unit) {
        io.execute {
            val result = runCatching(job)
            runOnUiThread {
                if (!isDestroyed && !isFinishing) result.fold(done) {
                    busy(false)
                    message.text = "操作失败，记录未更新。请重试。"
                    toast("诊断操作失败")
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("scope", activeScope.ordinal)
        outState.putBoolean("picking", picking)
        outState.putInt("scroll", scroll.scrollY)
        selected.forEach { (scope, run) ->
            outState.putLongArray(scope.name, longArrayOf(run.boot.toLong(), run.startNanos, run.pid.toLong()))
        }
        super.onSaveInstanceState(outState)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != SAVE || !picking) return
        picking = false
        if (resultCode != RESULT_OK) return
        val uri = data?.data
        if (uri == null || uri.scheme != "content") return toast("未获得可写文件")
        val app = applicationContext
        Thread {
            val saved = runCatching {
                writeReport(HealthBridge.read(app)) { app.contentResolver.openOutputStream(uri, "wt") }
            }.isSuccess
            runOnUiThread { toast(if (saved) "报告已保存" else "保存失败，文件可能不完整") }
        }.start()
    }

    private fun vertical() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun toast(text: String) = Toast.makeText(applicationContext, text, Toast.LENGTH_SHORT).show()

    private fun LinearLayout.label(value: String, heading: Boolean = false) =
        TextView(context).also {
            it.text = value
            it.textSize = if (heading) 21f else 16f
            if (heading) it.setTypeface(null, Typeface.BOLD)
            it.setPadding(0, dp(if (heading) 20 else 6), 0, dp(8))
            addView(it)
        }

    private fun LinearLayout.button(value: String, click: () -> Unit) =
        Button(context, null, android.R.attr.borderlessButtonStyle).also {
            it.isAllCaps = false
            it.text = value
            it.textSize = 16f
            it.minimumHeight = dp(48)
            it.setOnClickListener { click() }
            it.setPadding(dp(6), dp(8), dp(6), dp(8))
            addView(it, if (orientation == LinearLayout.HORIZONTAL) LinearLayout.LayoutParams(0, -2, 1f)
                else LinearLayout.LayoutParams(-1, -2))
        }
}
