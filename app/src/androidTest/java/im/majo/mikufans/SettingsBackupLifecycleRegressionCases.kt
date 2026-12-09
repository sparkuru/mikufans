package im.majo.mikufans

import android.app.AlertDialog
import android.app.Instrumentation
import android.content.DialogInterface
import android.content.Intent
import android.os.Process
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

internal object SettingsBackupLifecycleRegressionCases {
    fun cases(instrumentation: Instrumentation): List<Pair<String, () -> Unit>> = listOf(
        "backup read survives settings activity destruction" to { readSurvivesDestruction(instrumentation) },
        "cancelled backup read cannot replace a newer read" to { cancelledReadIsIgnored(instrumentation) },
        "cancelled backup export cannot replace a newer read" to { cancelledExportIsIgnored(instrumentation) },
    )

    private fun readSurvivesDestruction(instrumentation: Instrumentation) {
        val controller = prepare(instrumentation)
        val (uri, gate) = BackupDocumentFixture.create("lifecycle")
        var first: SettingsActivity? = null
        var second: SettingsActivity? = null
        var worker: Thread? = null
        try {
            val initialPid = Process.myPid()
            val firstActivity = startSettings(instrumentation)
            first = firstActivity
            onMain(instrumentation) {
                check(controller.beginPicking(SettingsBackupController.Picker.IMPORT)) { "could not start initial read" }
                controller.selectedImport(uri)
            }
            check(gate.entered.await(WAIT_MS, TimeUnit.MILLISECONDS)) { "fixture read did not start" }
            val currentWorker = activeBackupWorker()
            worker = currentWorker
            assertReading(instrumentation, firstActivity, controller)
            onMain(instrumentation) {
                check(!controller.beginPicking(SettingsBackupController.Picker.EXPORT)) { "export was accepted during read" }
                firstActivity.finishAndRemoveTask()
            }
            await(instrumentation, "first activity was not destroyed") { firstActivity.isDestroyed }

            val secondActivity = startSettings(instrumentation)
            second = secondActivity
            check(firstActivity !== secondActivity) { "the replacement activity was not a new instance" }
            check(Process.myPid() == initialPid) { "the application process changed" }
            check((secondActivity.application as MikufansApplication).settingsBackupController === controller) {
                "replacement activity did not retain the application controller"
            }
            assertReading(instrumentation, secondActivity, controller)
            onMain(instrumentation) {
                check(!controller.beginPicking(SettingsBackupController.Picker.IMPORT)) { "duplicate import was accepted" }
            }

            gate.release.countDown()
            joinWorker(currentWorker)
            val dialog = awaitDialog(instrumentation, secondActivity, R.string.settings_backup_confirm_message)
            instrumentation.waitForIdleSync()
            onMain(instrumentation) {
                check(backupDialog(secondActivity) === dialog && dialog.isShowing) { "import confirmation was replaced" }
                check(!controller.beginPicking(SettingsBackupController.Picker.IMPORT)) { "duplicate import was accepted at confirmation" }
                check(dialog.getButton(DialogInterface.BUTTON_NEGATIVE).performClick()) { "could not cancel confirmation" }
            }
            awaitIdle(instrumentation, secondActivity, controller, "confirmation cancellation did not finish")
        } finally {
            gate.release.countDown()
            try {
                cleanUp(instrumentation, controller, listOfNotNull(first, second))
                worker?.let(::joinWorker)
            } finally {
                BackupDocumentFixture.remove(uri, gate)
            }
        }
    }

    private fun cancelledReadIsIgnored(instrumentation: Instrumentation) {
        val controller = prepare(instrumentation)
        val (oldUri, oldGate) = BackupDocumentFixture.create("cancelled")
        val (newUri, newGate) = BackupDocumentFixture.create("replacement")
        var activity: SettingsActivity? = null
        var oldWorker: Thread? = null
        var newWorker: Thread? = null
        try {
            val currentActivity = startSettings(instrumentation)
            activity = currentActivity
            onMain(instrumentation) {
                check(controller.beginPicking(SettingsBackupController.Picker.IMPORT)) { "could not start old read" }
                controller.selectedImport(oldUri)
            }
            check(oldGate.entered.await(WAIT_MS, TimeUnit.MILLISECONDS)) { "old fixture read did not start" }
            val previousWorker = activeBackupWorker()
            oldWorker = previousWorker
            assertReading(instrumentation, currentActivity, controller)
            onMain(instrumentation) {
                val cancelText = currentActivity.getString(android.R.string.cancel)
                val cancel = visibleViews(currentActivity.window.decorView)
                    .filterIsInstance<Button>()
                    .firstOrNull { it.text.toString() == cancelText }
                    ?: error("read cancellation button is missing")
                check(cancel.performClick()) { "read cancellation button did not accept the click" }
            }
            val cancelledDialog = awaitDialog(instrumentation, currentActivity, R.string.settings_backup_read_cancelled)
            onMain(instrumentation) {
                check(cancelledDialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()) {
                    "could not acknowledge read cancellation"
                }
            }
            awaitIdle(instrumentation, currentActivity, controller, "read cancellation acknowledgement did not finish")
            onMain(instrumentation) {
                check(!hasVisibleText(currentActivity.window.decorView, currentActivity.getString(R.string.settings_backup_reading))) {
                    "reading overlay remained after cancellation"
                }
                check(controller.beginPicking(SettingsBackupController.Picker.IMPORT)) { "could not start replacement read" }
                controller.selectedImport(newUri)
            }
            check(newGate.entered.await(WAIT_MS, TimeUnit.MILLISECONDS)) { "new fixture read did not start" }
            val replacementWorkers = activeBackupWorkers().filter { it !== previousWorker }
            check(replacementWorkers.size == 1) { "expected one replacement worker, found ${replacementWorkers.size}" }
            val replacementWorker = replacementWorkers.single()
            newWorker = replacementWorker
            assertReading(instrumentation, currentActivity, controller)

            oldGate.release.countDown()
            joinWorker(previousWorker)
            instrumentation.waitForIdleSync()
            assertReading(instrumentation, currentActivity, controller)
            onMain(instrumentation) {
                check(backupDialog(currentActivity) == null) { "cancelled read replaced the new progress dialog" }
            }

            newGate.release.countDown()
            joinWorker(replacementWorker)
            val dialog = awaitDialog(instrumentation, currentActivity, R.string.settings_backup_confirm_message)
            onMain(instrumentation) {
                check(dialog.getButton(DialogInterface.BUTTON_NEGATIVE).performClick()) { "could not cancel replacement confirmation" }
            }
            awaitIdle(instrumentation, currentActivity, controller, "replacement confirmation cancellation did not finish")
        } finally {
            oldGate.release.countDown()
            newGate.release.countDown()
            try {
                cleanUp(instrumentation, controller, listOfNotNull(activity))
                oldWorker?.let(::joinWorker)
                newWorker?.let(::joinWorker)
            } finally {
                BackupDocumentFixture.remove(oldUri, oldGate)
                BackupDocumentFixture.remove(newUri, newGate)
            }
        }
    }

    private fun cancelledExportIsIgnored(instrumentation: Instrumentation) {
        val controller = prepare(instrumentation)
        val (oldUri, oldGate) = BackupDocumentFixture.create("cancelled-export")
        val (newUri, newGate) = BackupDocumentFixture.create("after-export")
        var activity: SettingsActivity? = null
        var oldWorker: Thread? = null
        var newWorker: Thread? = null
        try {
            val currentActivity = startSettings(instrumentation)
            activity = currentActivity
            onMain(instrumentation) {
                check(controller.beginPicking(SettingsBackupController.Picker.EXPORT)) { "could not start export" }
                controller.selectedExport(oldUri)
            }
            check(oldGate.entered.await(WAIT_MS, TimeUnit.MILLISECONDS)) { "fixture export did not open" }
            check(oldGate.openedMode == "w" || oldGate.openedMode == "wt") { "fixture did not open for writing" }
            val previousWorker = activeBackupWorker()
            oldWorker = previousWorker
            assertWorking(
                instrumentation,
                currentActivity,
                controller,
                SettingsBackupController.Work.EXPORT,
                R.string.settings_backup_exporting,
            )
            onMain(instrumentation) {
                val cancelText = currentActivity.getString(android.R.string.cancel)
                val cancel = visibleViews(currentActivity.window.decorView)
                    .filterIsInstance<Button>()
                    .firstOrNull { it.text.toString() == cancelText }
                    ?: error("export cancellation button is missing")
                check(cancel.performClick()) { "export cancellation button did not accept the click" }
            }
            val warning = awaitDialog(instrumentation, currentActivity, R.string.settings_backup_export_cancelled)
            onMain(instrumentation) {
                check(warning.getButton(DialogInterface.BUTTON_POSITIVE).performClick()) {
                    "could not acknowledge incomplete export warning"
                }
            }
            awaitIdle(instrumentation, currentActivity, controller, "export cancellation acknowledgement did not finish")
            onMain(instrumentation) {
                check(!hasVisibleText(currentActivity.window.decorView, currentActivity.getString(R.string.settings_backup_exporting))) {
                    "exporting overlay remained after cancellation"
                }
                check(controller.beginPicking(SettingsBackupController.Picker.IMPORT)) { "could not start read after export" }
                controller.selectedImport(newUri)
            }
            check(newGate.entered.await(WAIT_MS, TimeUnit.MILLISECONDS)) { "new fixture read did not start" }
            check(newGate.openedMode == "r") { "replacement fixture did not open for reading" }
            val replacementWorkers = activeBackupWorkers().filter { it !== previousWorker }
            check(replacementWorkers.size == 1) { "expected one replacement worker, found ${replacementWorkers.size}" }
            val replacementWorker = replacementWorkers.single()
            newWorker = replacementWorker
            assertReading(instrumentation, currentActivity, controller)

            oldGate.release.countDown()
            joinWorker(previousWorker)
            instrumentation.waitForIdleSync()
            assertReading(instrumentation, currentActivity, controller)
            onMain(instrumentation) {
                check(backupDialog(currentActivity) == null) { "cancelled export replaced the new read progress" }
            }

            newGate.release.countDown()
            joinWorker(replacementWorker)
            val dialog = awaitDialog(instrumentation, currentActivity, R.string.settings_backup_confirm_message)
            onMain(instrumentation) {
                check(dialog.getButton(DialogInterface.BUTTON_NEGATIVE).performClick()) {
                    "could not cancel confirmation after export"
                }
            }
            awaitIdle(instrumentation, currentActivity, controller, "confirmation cancellation after export did not finish")
        } finally {
            oldGate.release.countDown()
            newGate.release.countDown()
            try {
                cleanUp(instrumentation, controller, listOfNotNull(activity))
                oldWorker?.let(::joinWorker)
                newWorker?.let(::joinWorker)
            } finally {
                BackupDocumentFixture.remove(oldUri, oldGate)
                BackupDocumentFixture.remove(newUri, newGate)
            }
        }
    }

    private fun prepare(instrumentation: Instrumentation): SettingsBackupController {
        val context = instrumentation.targetContext
        val prefs = context.getSharedPreferences(ModuleSettings.PREFS_NAME, 0)
        check(
            prefs.getBoolean(ModuleSettings.KEY_DISABLE_LONG_PRESS_COPY_ENABLED, false) ||
                !prefs.getBoolean(ModuleSettings.KEY_ENHANCE_LONG_PRESS_COPY_ENABLED, false),
        ) { "fixture not run: existing copy settings need review before opening settings" }
        val controller = (context.applicationContext as MikufansApplication).settingsBackupController
        onMain(instrumentation) { assertIdle(controller) }
        return controller
    }

    private fun startSettings(instrumentation: Instrumentation): SettingsActivity =
        instrumentation.startActivitySync(
            Intent(instrumentation.targetContext, SettingsActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK),
        ) as SettingsActivity

    private fun assertIdle(controller: SettingsBackupController) {
        check(controller.beginPicking(SettingsBackupController.Picker.IMPORT)) {
            "fixture not run: a backup operation is already active"
        }
        controller.cancelPicking()
    }

    private fun awaitIdle(
        instrumentation: Instrumentation,
        activity: SettingsActivity,
        controller: SettingsBackupController,
        message: String,
    ) {
        await(instrumentation, message) {
            if (backupDialog(activity) != null || !controller.beginPicking(SettingsBackupController.Picker.IMPORT)) {
                false
            } else {
                controller.cancelPicking()
                true
            }
        }
    }

    private fun assertReading(
        instrumentation: Instrumentation,
        activity: SettingsActivity,
        controller: SettingsBackupController,
    ) = assertWorking(
        instrumentation,
        activity,
        controller,
        SettingsBackupController.Work.READ_IMPORT,
        R.string.settings_backup_reading,
    )

    private fun assertWorking(
        instrumentation: Instrumentation,
        activity: SettingsActivity,
        controller: SettingsBackupController,
        work: SettingsBackupController.Work,
        message: Int,
    ) = onMain(instrumentation) {
        check(controller.currentWork() == work) { "controller is not performing the expected work" }
        val root = activity.window.decorView
        check(hasVisibleText(root, activity.getString(message))) { "expected work overlay is not visible" }
        check(visibleViews(root).filterIsInstance<Button>().any {
            it.isEnabled && it.text.toString() == activity.getString(android.R.string.cancel)
        }) { "work overlay has no enabled cancellation button" }
    }

    private fun awaitDialog(
        instrumentation: Instrumentation,
        activity: SettingsActivity,
        message: Int,
    ): AlertDialog {
        var found: AlertDialog? = null
        await(instrumentation, "expected backup dialog was not shown (message resource $message)") {
            val dialog = backupDialog(activity)
            val actual = dialog?.findViewById<TextView>(android.R.id.message)?.text?.toString()
            if (dialog?.isShowing == true && actual == activity.getString(message)) {
                found = dialog
                true
            } else {
                false
            }
        }
        return checkNotNull(found)
    }

    private fun backupDialog(activity: SettingsActivity): AlertDialog? =
        SettingsActivity::class.java.getDeclaredField("backupDialog").apply {
            isAccessible = true
        }.get(activity) as? AlertDialog

    private fun hasVisibleText(root: View, text: String): Boolean = visibleViews(root)
        .filterIsInstance<TextView>()
        .any { it.text.toString() == text }

    private fun visibleViews(root: View): Sequence<View> = sequence {
        if (!root.isShown) return@sequence
        yield(root)
        if (root is ViewGroup) {
            for (index in 0 until root.childCount) yieldAll(visibleViews(root.getChildAt(index)))
        }
    }

    private fun activeBackupWorkers(): List<Thread> = Thread.getAllStackTraces().keys
        .filter { it.isAlive && it.name == "mikufans-settings-backup" }

    private fun activeBackupWorker(): Thread {
        val workers = activeBackupWorkers()
        check(workers.size == 1) { "expected one backup worker, found ${workers.size}" }
        return workers.single()
    }

    private fun joinWorker(worker: Thread) {
        worker.join(WAIT_MS)
        check(!worker.isAlive) { "fixture worker did not finish" }
    }

    private fun cleanUp(
        instrumentation: Instrumentation,
        controller: SettingsBackupController,
        activities: List<SettingsActivity>,
    ) {
        onMain(instrumentation) {
            controller.cancelFileOperation()
            controller.cancelImport()
            controller.acknowledgeFinished()
            controller.cancelPicking()
            activities.filterNot { it.isDestroyed }.forEach { it.finishAndRemoveTask() }
        }
        instrumentation.waitForIdleSync()
    }

    private fun await(instrumentation: Instrumentation, message: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + WAIT_MS
        while (SystemClock.elapsedRealtime() < deadline) {
            if (onMain(instrumentation, condition)) return
            SystemClock.sleep(25)
        }
        error(message)
    }

    private fun <T> onMain(instrumentation: Instrumentation, action: () -> T): T {
        val result = AtomicReference<Result<T>>()
        instrumentation.runOnMainSync { result.set(runCatching(action)) }
        return checkNotNull(result.get()).getOrThrow()
    }

    private const val WAIT_MS = 10_000L
}
