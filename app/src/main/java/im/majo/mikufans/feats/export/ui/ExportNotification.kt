package im.majo.mikufans.feats.export.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import im.majo.mikufans.R

/**
 * Best-effort notifications for an export that was sent to the background.
 *
 * The module runs inside the host process, so notifications are posted under the host
 * package's identity and use its permission state. Nothing here may affect the job:
 * every platform call is guarded, and a missing icon, disabled notifications or a
 * rejected post simply returns without a notification. The caller then keeps its toast
 * as the only feedback.
 */
internal class ExportNotification(
    private val context: Context,
    private val moduleResources: Resources?,
) {
    private val manager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

    private val smallIcon: Icon? by lazy { renderSmallIcon() }

    /**
     * Shows or updates the ongoing progress notification.
     *
     * Both notify calls are guarded by [notificationsAllowed], which checks
     * `areNotificationsEnabled()` and, on Android 13+, the host's POST_NOTIFICATIONS
     * grant; Lint cannot see that the runtime check covers the call.
     */
    @SuppressLint("NotificationPermission")
    fun showProgress(snapshot: ExportProgressSnapshot, bvid: String) {
        val builder = newBuilder(bvid) ?: return
        val percent = snapshot.percent?.coerceIn(0, 100)
        val transferring = snapshot.stage == ExportStage.TRANSFERRING && percent != null
        val notification = builder
            .setContentTitle(ExportMessages.PROGRESS_TITLE)
            .setContentText(
                if (snapshot.stage == ExportStage.TRANSFERRING) ExportMessages.progressText(percent, snapshot.phase)
                else ExportMessages.PROGRESS_WAITING,
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(PROGRESS_MAX, percent ?: 0, !transferring)
            .build()
        runCatching { manager?.notify(PROGRESS_ID, notification) }
    }

    /** Removes the ongoing progress notification; safe when none was posted. */
    fun cancelProgress() {
        runCatching { manager?.cancel(PROGRESS_ID) }
    }

    /**
     * Posts a dismissible result notification and removes the progress one.
     *
     * @return false when notifications are unavailable, so the caller can show its
     * toast instead of losing the result.
     */
    @SuppressLint("NotificationPermission")
    fun showResult(message: String, bvid: String): Boolean {
        cancelProgress()
        val builder = newBuilder(bvid) ?: return false
        val notification = builder
            .setContentTitle(ExportMessages.NOTIFICATION_RESULT_TITLE)
            .setContentText(message)
            .setOngoing(false)
            .setAutoCancel(true)
            .build()
        return runCatching { manager?.notify(RESULT_ID, notification) != null }.getOrDefault(false)
    }

    private fun newBuilder(bvid: String): Notification.Builder? {
        if (!notificationsAllowed()) return null
        val icon = smallIcon ?: return null
        ensureChannel()
        return Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(icon)
            .setContentIntent(openVideoIntent(bvid))
            .setVisibility(Notification.VISIBILITY_PRIVATE)
    }

    private fun notificationsAllowed(): Boolean {
        val current = manager ?: return false
        if (!current.areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        // The app-level toggle can stay on while this channel is blocked; a post then
        // succeeds silently and the result would be lost. Treat it as unavailable so
        // the caller falls back to its toast.
        if (current.getNotificationChannel(CHANNEL_ID)?.importance == NotificationManager.IMPORTANCE_NONE) {
            return false
        }
        return true
    }

    private fun ensureChannel() {
        val current = manager ?: return
        if (current.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            ExportMessages.NOTIFICATION_CHANNEL,
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setShowBadge(false)
        }
        current.createNotificationChannel(channel)
    }

    /** Returns to the video page; the details page reattaches the progress dialog. */
    private fun openVideoIntent(bvid: String): PendingIntent {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("bilibili://video/$bvid")).apply {
            setPackage(context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getActivity(context, REQUEST_CODE, intent, flags)
    }

    /**
     * Renders the module's vector icon to a bitmap.
     *
     * A notification small icon must be a resource of the posting package, and the
     * module's resources are not addressable from the host package, so the bitmap form
     * is the only way to keep the module's own icon instead of borrowing a host id.
     */
    private fun renderSmallIcon(): Icon? = runCatching {
        val resources = moduleResources ?: return@runCatching null
        val drawable = resources.getDrawable(R.drawable.ic_export_video, null) ?: return@runCatching null
        drawable.setTint(Color.WHITE)
        val size = (ICON_SIZE_DP * resources.displayMetrics.density).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, size, size)
        drawable.draw(Canvas(bitmap))
        Icon.createWithBitmap(bitmap)
    }.getOrNull()

    internal companion object {
        /**
         * Cancels the ongoing progress notification a killed host process left behind.
         *
         * Called once per process before any new job starts. The result notification
         * has its own id and stays for the user to read.
         */
        fun cancelStale(context: Context) {
            runCatching {
                val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                manager?.cancel(PROGRESS_ID)
            }
        }

        private const val CHANNEL_ID = "mikufans-video-export"
        private const val PROGRESS_ID = 0x4D4B01
        private const val RESULT_ID = 0x4D4B02
        private const val REQUEST_CODE = 0x4D4B
        private const val PROGRESS_MAX = 100
        private const val ICON_SIZE_DP = 24
    }
}
