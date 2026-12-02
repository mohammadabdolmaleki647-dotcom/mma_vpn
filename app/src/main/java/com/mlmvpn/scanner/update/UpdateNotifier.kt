package com.mlmvpn.scanner.update

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.mlmvpn.scanner.R
import com.mlmvpn.scanner.utils.tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The automatic update notice the user asked for: whenever a check finds a newer release —
 * on app open, on VPN connect, on the update page — ONE notification appears in the tray.
 *
 * Deliberately a notification and not a dialog: an earlier version of the app popped a dialog
 * over whatever the user was doing, and a thing that can only be dismissed teaches people to
 * dismiss it. A tray notice is announced without interrupting, and tapping it opens the app
 * (Settings > Software update is where the install happens — [UpdateChecker] never installs
 * on its own).
 *
 * Data safety (the «خیلی مهمه» part): an update installs over the same applicationId with the
 * same signing key, so Android keeps every prefs file, database, file and Keystore key —
 * nothing is wiped, nothing is uninstalled. `isNewer` refuses downgrades, and a release
 * signed with a different key cannot install over the installed one (the system refuses it
 * rather than deleting the app), which is why the answer to a signature mismatch is
 * «do nothing», never «uninstall».
 */
object UpdateNotifier {
    private const val CHANNEL_ID = "mma_updates"
    private const val NOTIF_ID = 4210
    private const val PREFS = "update_notifier"
    private const val KEY_NOTIFIED = "notified_version"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Collect every check result from process start (call once, main process only). */
    fun attach(app: Application) {
        scope.launch {
            UpdateChecker.state.collect { s ->
                if (s is UpdateChecker.State.Available) showIfAllowed(app, s.info)
            }
        }
    }

    /** Android 13+ needs POST_NOTIFICATIONS granted before anything can appear. */
    fun permissionNeeded(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED

    /**
     * Post the notice, unless it was already posted for this version or Android would drop it.
     * Returns true when the notification was actually shown — the caller uses false to decide
     * whether to ask for the permission (once, and only while there is something to announce).
     */
    fun showIfAllowed(context: Context, info: UpdateChecker.UpdateInfo): Boolean {
        val store = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (store.getString(KEY_NOTIFIED, null) == info.versionName) return false
        if (permissionNeeded(context)) return false
        return runCatching {
            ensureChannel(context)
            val body = info.changelog.firstOrNull()?.take(140)
                ?: tr("نسخهٔ جدید در دسترس است — تنظیمات › به‌روزرسانی", "New version available — Settings › Software update")
            val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
                ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP) }
            val pending = launch?.let {
                PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            }
            val builder = if (Build.VERSION.SDK_INT >= 26) {
                Notification.Builder(context, CHANNEL_ID)
            } else {
                @Suppress("DEPRECATION") Notification.Builder(context)
            }
            builder.setSmallIcon(R.drawable.ic_vpn)
                .setContentTitle(tr("آپدیت جدید MMA %s", "New MMA update %s").format(info.versionName))
                .setContentText(body)
                .setStyle(Notification.BigTextStyle().bigText(body))
                .setAutoCancel(true)
            pending?.let { builder.setContentIntent(it) }
            (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .notify(NOTIF_ID, builder.build())
            store.edit().putString(KEY_NOTIFIED, info.versionName).apply()
            true
        }.getOrDefault(false)
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    tr("به‌روزرسانی برنامه", "App updates"),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = tr("اعلام نسخهٔ جدید هنگام پیدا شدن", "Announces a new version when one is found")
                },
            )
        }
    }
}
