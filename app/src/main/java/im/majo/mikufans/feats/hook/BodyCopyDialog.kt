package im.majo.mikufans.feats.hook

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Looper
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.widget.TextView
import android.widget.Toast
import im.majo.mikufans.R
import im.majo.mikufans.feats.RoamingEnv
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicReference

/**
 * The single selectable, scrollable copy dialog used by every body-copy entry.
 * It only ever shows the host's original text and never sanitizes it.
 */
internal class BodyCopyDialog(
    private val env: RoamingEnv,
    private val activityProvider: () -> Activity?,
) {
    private val activeDialog = AtomicReference<WeakReference<AlertDialog>?>()

    fun show(raw: CharSequence): Boolean {
        val text = raw.toString()
        if (text.isBlank()) return false
        if (Looper.myLooper() != Looper.getMainLooper()) return false
        val activity = activityProvider()?.takeIf { !it.isFinishing && !it.isDestroyed } ?: return false
        val labels = loadLabels() ?: return false
        if (activeDialog.get()?.get()?.isShowing == true) return false

        val session = Session(activity, labels.failure)
        return runCatching {
            val themeId = activity.resources.getIdentifier("AppTheme.Dialog.Alert", "style", activity.packageName)
            val builder = if (themeId != 0) {
                AlertDialog.Builder(activity, themeId)
            } else {
                AlertDialog.Builder(activity)
            }
            val dialog = builder
                .setTitle(labels.title)
                .setMessage(text)
                // Replaced after show so a failed write keeps the dialog open for another try.
                .setPositiveButton(labels.action, null)
                .setNegativeButton(android.R.string.cancel, null)
                .create()
            val reference = WeakReference(dialog)
            dialog.setOnShowListener {
                runCatching {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        if (session.copy(text)) dialog.dismiss() else session.showFailure()
                    }
                    val message = dialog.findViewById<TextView>(android.R.id.message) ?: return@runCatching
                    message.setTextIsSelectable(true)
                    message.setCustomSelectionActionModeCallback(session.selectionCallback(message))
                }
            }
            dialog.setOnDismissListener {
                activeDialog.compareAndSet(reference, null)
            }
            activeDialog.set(reference)
            dialog.show()
            true
        }.getOrElse {
            activeDialog.set(null)
            false
        }
    }

    private fun loadLabels(): Labels? = runCatching {
        val resources = env.hostContext.packageManager.getResourcesForApplication(env.xposed.moduleApplicationInfo)
        Labels(
            title = resources.getString(R.string.free_copy_title),
            action = resources.getString(R.string.free_copy_original_button),
            failure = resources.getString(R.string.free_copy_failed),
        )
    }.getOrNull()

    private inner class Session(
        private val activity: Activity,
        private val failure: String,
    ) {
        fun copy(requested: String): Boolean {
            val clipboard = activity.getSystemService(ClipboardManager::class.java) ?: return false
            return runCatching {
                OriginalCopyGuard.writeDynamicLink(
                    requested,
                    write = { value -> clipboard.setPrimaryClip(ClipData.newPlainText("", value)) },
                    read = { readClipboard(clipboard) },
                )
                true
            }.getOrDefault(false)
        }

        fun selectionCallback(view: TextView): ActionMode.Callback = object : ActionMode.Callback {
            override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean = true

            override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean = false

            override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                if (item.itemId != android.R.id.copy) return false
                val selected = selectedText(view.text, view.selectionStart, view.selectionEnd) ?: return false
                if (copy(selected)) mode.finish() else showFailure()
                return true
            }

            override fun onDestroyActionMode(mode: ActionMode) = Unit
        }

        fun showFailure() {
            runCatching {
                Toast.makeText(activity, failure, Toast.LENGTH_SHORT).show()
            }
        }

        private fun readClipboard(clipboard: ClipboardManager): String? = runCatching {
            clipboard.primaryClip
                ?.takeIf { it.itemCount == 1 }
                ?.getItemAt(0)
                ?.text
                ?.toString()
        }.getOrNull()
    }

    private data class Labels(
        val title: String,
        val action: String,
        val failure: String,
    )
}
