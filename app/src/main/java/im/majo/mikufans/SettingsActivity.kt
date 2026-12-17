package im.majo.mikufans

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsets
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher

class SettingsActivity : Activity() {
    private var unregisterBackCallback: (() -> Unit)? = null
    private lateinit var backupController: SettingsBackupController
    private var backupDialog: AlertDialog? = null
    private var backupDialogState: SettingsBackupController.State? = null
    private var settingsContent: ScrollView? = null
    private var settingsRoot: View? = null
    private var backupBusyOverlay: View? = null
    private var backupStatusText: TextView? = null
    private var backupActionButton: Button? = null
    private var recoveryBanner: View? = null
    private var recoveryMessage: TextView? = null
    private var recoveryAcknowledge: Button? = null
    private var runtimeSnapshotApplied = false

    private val recoveryPrefs by lazy { SettingsRecoveryStorage.preferences(this) }
    private val recoveryListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        runOnUiThread { updateRecoveryNotice() }
    }

    private val prefs by lazy {
        val base = getSharedPreferences(ModuleSettings.PREFS_NAME, MODE_PRIVATE)
        ReadableModulePreferences(this, base)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        backupController = (application as MikufansApplication).settingsBackupController
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val callback = OnBackInvokedCallback { handleBackNavigation() }
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                callback,
            )
            unregisterBackCallback = {
                onBackInvokedDispatcher.unregisterOnBackInvokedCallback(callback)
            }
        }

        if (backupController.currentWork() == SettingsBackupController.Work.RESTORE) {
            renderBackupProgressOnly()
        } else {
            initializeSettingsPage()
        }
        setBackupBusy(backupController.currentWork())
    }

    private fun initializeSettingsPage() {
        if (!runtimeSnapshotApplied) {
            RuntimeEnvironmentInfo.applyRuntimeSnapshotFromIntent(intent, prefs)
            runtimeSnapshotApplied = true
        }
        renderSettingsPage()
    }

    private fun renderBackupProgressOnly() {
        settingsRoot = null
        settingsContent = null
        val overlay = createBackupBusyOverlay()
        backupBusyOverlay = overlay
        setContentView(overlay)
        configureSystemBarAppearance(Color.WHITE, Color.WHITE)
    }

    private fun renderSettingsPage() {
        val previousScrollY = settingsContent?.scrollY ?: 0
        val page = intent.getStringExtra(EXTRA_PAGE) ?: PAGE_ROOT
        val toolbar = createToolbar(page)
        val content = SettingsContentFactory(
            context = this,
            prefs = prefs,
            page = page,
            openPage = { targetPage ->
                ModuleSettingsNavigator.open(
                    context = this,
                    runtimeValues = intent.getBundleExtra(RuntimeEnvironmentInfo.EXTRA_RUNTIME_VALUES),
                    page = targetPage,
                )
            },
            exportSettings = { launchBackupPicker(SettingsBackupController.Picker.EXPORT) },
            importSettings = { launchBackupPicker(SettingsBackupController.Picker.IMPORT) },
        ).createScrollView()
        val backgroundColor = Color.parseColor("#F6F7F8")
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(backgroundColor)
            addView(toolbar)
            addView(createRecoveryBanner())
            addView(
                content,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f,
                ),
            )
        }

        val overlay = createBackupBusyOverlay()
        val container = FrameLayout(this).apply {
            addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(overlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        settingsRoot = root
        settingsContent = content
        backupBusyOverlay = overlay
        setContentView(container)
        configureSystemBarAppearance(Color.WHITE, backgroundColor)
        applyWindowInsets(root, toolbar, content)
        updateRecoveryNotice()
        content.post { content.scrollTo(0, previousScrollY) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        recreate()
    }

    override fun onResume() {
        super.onResume()
        recoveryPrefs.registerOnSharedPreferenceChangeListener(recoveryListener)
        backupController.attach(this)
        updateRecoveryNotice()
    }

    override fun onPause() {
        recoveryPrefs.unregisterOnSharedPreferenceChangeListener(recoveryListener)
        backupController.detach(this)
        super.onPause()
    }

    override fun onDestroy() {
        backupController.detach(this)
        dismissBackupDialog()
        unregisterBackCallback?.invoke()
        unregisterBackCallback = null
        super.onDestroy()
    }

    // Android 12 and earlier deliver system Back through this method.
    @SuppressLint("GestureBackNavigation")
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        handleBackNavigation()
    }

    private fun handleBackNavigation() {
        val work = backupController.currentWork()
        if (work != null) {
            if (work == SettingsBackupController.Work.RESTORE) {
                finish()
            } else {
                backupController.cancelFileOperation()
            }
            return
        }
        val page = intent.getStringExtra(EXTRA_PAGE) ?: PAGE_ROOT
        if (page == PAGE_HIDDEN_FEATURES) {
            ModuleSettingsNavigator.open(
                context = this,
                runtimeValues = intent.getBundleExtra(RuntimeEnvironmentInfo.EXTRA_RUNTIME_VALUES),
                page = PAGE_ROOT,
            )
            return
        }
        finish()
    }

    private fun launchBackupPicker(picker: SettingsBackupController.Picker) {
        if (!backupController.beginPicking(picker)) return
        val exporting = picker == SettingsBackupController.Picker.EXPORT
        val intent = Intent(if (exporting) Intent.ACTION_CREATE_DOCUMENT else Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = if (exporting) "application/json" else "*/*"
            if (exporting) putExtra(Intent.EXTRA_TITLE, "mikufans-settings.json")
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, if (exporting) REQUEST_EXPORT_SETTINGS else REQUEST_IMPORT_SETTINGS)
        } catch (_: ActivityNotFoundException) {
            backupController.pickingFailed()
        } catch (_: SecurityException) {
            backupController.pickingFailed()
        }
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val picker = when (requestCode) {
            REQUEST_EXPORT_SETTINGS -> SettingsBackupController.Picker.EXPORT
            REQUEST_IMPORT_SETTINGS -> SettingsBackupController.Picker.IMPORT
            else -> return
        }
        if (resultCode != RESULT_OK) {
            backupController.cancelPicking()
            return
        }
        val uri = data?.data
        if (uri == null) {
            backupController.selectionFailed(picker)
            return
        }
        when (picker) {
            SettingsBackupController.Picker.EXPORT -> backupController.selectedExport(uri)
            SettingsBackupController.Picker.IMPORT -> backupController.selectedImport(uri)
        }
    }

    internal fun onBackupStateChanged(state: SettingsBackupController.State) {
        setBackupBusy((state as? SettingsBackupController.State.Working)?.work)
        when (state) {
            is SettingsBackupController.State.ConfirmImport -> showBackupDialog(state)
            is SettingsBackupController.State.Finished -> {
                if (backupDialogState !== state && state.refreshSettings) initializeSettingsPage()
                showBackupDialog(state)
            }
            else -> dismissBackupDialog()
        }
        updateRecoveryNotice()
    }

    private fun createRecoveryBanner(): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(Color.parseColor("#FFF3DC"))
        setPadding(dp(16), dp(8), dp(16), dp(8))
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        val message = TextView(context).apply {
            textSize = 15f
            setTextColor(Color.parseColor("#4A350B"))
        }
        recoveryMessage = message
        addView(message)
        val acknowledge = Button(context).apply {
            setText(R.string.settings_recovery_acknowledge)
            minimumHeight = dp(48)
            setOnClickListener { SettingsRecoveryStorage.acknowledgeReview(recoveryPrefs) }
        }
        recoveryAcknowledge = acknowledge
        addView(acknowledge)
        recoveryBanner = this
        visibility = View.GONE
    }

    private fun updateRecoveryNotice() {
        val banner = recoveryBanner ?: return
        val notice = SettingsRecoveryStorage.notice(recoveryPrefs)
        val restoring = backupController.currentWork() == SettingsBackupController.Work.RESTORE
        banner.visibility = if (notice == SettingsRecoveryNotice.NONE || restoring) View.GONE else View.VISIBLE
        recoveryAcknowledge?.visibility = if (notice == SettingsRecoveryNotice.REVIEW) View.VISIBLE else View.GONE
        when (notice) {
            SettingsRecoveryNotice.NONE -> Unit
            SettingsRecoveryNotice.PENDING -> recoveryMessage?.setText(R.string.settings_recovery_pending)
            SettingsRecoveryNotice.UNSYNCED -> recoveryMessage?.setText(R.string.settings_sync_unsynced)
            SettingsRecoveryNotice.REVIEW -> recoveryMessage?.setText(R.string.settings_recovery_review)
        }
    }

    private fun showBackupDialog(state: SettingsBackupController.State) {
        if (backupDialogState === state && backupDialog?.isShowing == true) return
        dismissBackupDialog()
        val builder = AlertDialog.Builder(this)
        val dialog = when (state) {
            is SettingsBackupController.State.ConfirmImport -> builder
                .setTitle(R.string.settings_backup_confirm_title)
                .setMessage(R.string.settings_backup_confirm_message)
                .setNegativeButton(android.R.string.cancel) { _, _ -> backupController.cancelImport() }
                .setPositiveButton(R.string.settings_backup_confirm_import) { _, _ -> backupController.confirmImport() }
                .setOnCancelListener { backupController.cancelImport() }
                .create()
            is SettingsBackupController.State.Finished -> {
                val message = buildString {
                    append(getString(state.message))
                    if (state.sideEffectsFailed) {
                        append("\n\n")
                        append(getString(R.string.settings_backup_side_effects_failed))
                    }
                }
                builder.setTitle(R.string.settings_backup_result_title)
                    .setMessage(message)
                    .setPositiveButton(android.R.string.ok) { _, _ -> backupController.acknowledgeFinished() }
                    .setOnCancelListener { backupController.acknowledgeFinished() }
                    .create()
            }
            else -> return
        }
        backupDialogState = state
        backupDialog = dialog
        dialog.show()
    }

    private fun dismissBackupDialog() {
        val dialog = backupDialog
        backupDialog = null
        backupDialogState = null
        dialog?.setOnCancelListener(null)
        dialog?.dismiss()
    }

    private fun createBackupBusyOverlay(): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setBackgroundColor(Color.argb(230, 255, 255, 255))
        isClickable = true
        isFocusable = true
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        visibility = View.GONE
        addView(ProgressBar(context))
        val status = TextView(context).apply {
            textSize = 16f
            setTextColor(Color.parseColor("#18191C"))
            setPadding(dp(16), dp(16), dp(16), dp(16))
            gravity = Gravity.CENTER
        }
        backupStatusText = status
        addView(status)
        val action = Button(context).apply {
            minimumHeight = dp(48)
            setOnClickListener { handleBackNavigation() }
        }
        backupActionButton = action
        addView(action)
    }

    private fun setBackupBusy(work: SettingsBackupController.Work?) {
        val busy = work != null
        backupBusyOverlay?.visibility = if (busy) View.VISIBLE else View.GONE
        settingsRoot?.importantForAccessibility = if (busy) {
            View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        } else {
            View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        }
        if (work != null) {
            val message = when (work) {
                SettingsBackupController.Work.EXPORT -> R.string.settings_backup_exporting
                SettingsBackupController.Work.READ_IMPORT -> R.string.settings_backup_reading
                SettingsBackupController.Work.RESTORE -> R.string.settings_backup_importing
            }
            backupStatusText?.setText(message)
            backupActionButton?.setText(
                if (work == SettingsBackupController.Work.RESTORE) R.string.settings_backup_leave else android.R.string.cancel,
            )
            backupBusyOverlay?.announceForAccessibility(getString(message))
        }
    }

    private fun createToolbar(page: String): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.WHITE)
            setPadding(dp(16), dp(4), dp(16), dp(4))
            elevation = dp(2).toFloat()

            addView(TextView(this@SettingsActivity).apply {
                text = toolbarTitle(page)
                textSize = 20f
                setTextColor(Color.parseColor("#18191C"))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })

            addView(TextView(this@SettingsActivity).apply {
                text = getString(R.string.settings_done)
                textSize = 15f
                setTextColor(Color.parseColor("#C52E60"))
                minimumWidth = dp(48)
                minimumHeight = dp(48)
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                setPadding(dp(8), dp(4), dp(8), dp(4))
                setOnClickListener { finish() }
            })
        }
    }

    private fun toolbarTitle(page: String): String = when (page) {
        PAGE_SKIP_VIDEO_AD_SWITCH -> getString(R.string.about_skip_video_ad_switch_title)
        PAGE_SKIP_VIDEO_AD_CATEGORY -> getString(R.string.about_skip_video_ad_category_title)
        PAGE_HIDDEN_FEATURES -> getString(R.string.about_hidden_features_title)
        else -> getString(R.string.settings_title)
    }

    private fun applyWindowInsets(
        root: LinearLayout,
        toolbar: LinearLayout,
        content: ScrollView,
    ) {
        val toolbarLeft = toolbar.paddingLeft
        val toolbarTop = toolbar.paddingTop
        val toolbarRight = toolbar.paddingRight
        val toolbarBottom = toolbar.paddingBottom
        val contentLeft = content.paddingLeft
        val contentTop = content.paddingTop
        val contentRight = content.paddingRight
        val contentBottom = content.paddingBottom

        root.setOnApplyWindowInsetsListener { _, insets ->
            val (safeLeft, safeTop, safeRight, safeBottom) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val safeInsets =
                    insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                intArrayOf(safeInsets.left, safeInsets.top, safeInsets.right, safeInsets.bottom)
            } else {
                @Suppress("DEPRECATION")
                val barLeft = insets.systemWindowInsetLeft
                @Suppress("DEPRECATION")
                val barTop = insets.systemWindowInsetTop
                @Suppress("DEPRECATION")
                val barRight = insets.systemWindowInsetRight
                @Suppress("DEPRECATION")
                val barBottom = insets.systemWindowInsetBottom
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val cutout = insets.displayCutout
                    intArrayOf(
                        maxOf(barLeft, cutout?.safeInsetLeft ?: 0),
                        maxOf(barTop, cutout?.safeInsetTop ?: 0),
                        maxOf(barRight, cutout?.safeInsetRight ?: 0),
                        maxOf(barBottom, cutout?.safeInsetBottom ?: 0),
                    )
                } else {
                    intArrayOf(barLeft, barTop, barRight, barBottom)
                }
            }
            toolbar.setPadding(
                toolbarLeft + safeLeft,
                toolbarTop + safeTop,
                toolbarRight + safeRight,
                toolbarBottom,
            )
            content.setPadding(
                contentLeft + safeLeft,
                contentTop,
                contentRight + safeRight,
                contentBottom + safeBottom,
            )
            insets
        }
        root.requestApplyInsets()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val REQUEST_EXPORT_SETTINGS = 7041
        private const val REQUEST_IMPORT_SETTINGS = 7042
        const val EXTRA_PAGE = "settings_page"
        const val PAGE_ROOT = "root"
        const val PAGE_SKIP_VIDEO_AD_SWITCH = "skip_video_ad_switch"
        const val PAGE_SKIP_VIDEO_AD_CATEGORY = "skip_video_ad_category"
        const val PAGE_HIDDEN_FEATURES = "hidden_features"
    }
}
