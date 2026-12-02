package com.mlmvpn.scanner.utils

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.mlmvpn.scanner.R

/**
 * Daily auto-connect at a fixed clock time.
 *
 * One alarm a day, exact when the permission allows it ([AlarmManager.setExactAndAllowWhileIdle])
 * and inexact when it does not (targetSdk 34 asks for SCHEDULE_EXACT_ALARM and the user can say
 * no -- the VPN settings footer says the fire then comes a few minutes around the chosen time).
 *
 * On fire: re-arm for tomorrow FIRST, so a skipped fire never breaks the series; leave a tunnel
 * that is already up alone; otherwise start the very same «quick» connect the widget tile runs,
 * through [com.mlmvpn.scanner.widget.WidgetConnectService]. If Android refuses that background
 * service start, a notification carries the same toggle -- a tap is a gesture, and a gesture is
 * what the background-start rules want.
 *
 * Re-armed on boot and after an update (this file's receiver listens for both): alarms survive
 * neither.
 */
object ScheduledConnect {
    const val PREFS = "sched_connect"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_TIME = "time"
    private const val KEY_ON_CHARGE = "on_charge"
    const val ACTION_FIRE = "com.mlmvpn.scanner.sched.CONNECT"
    private const val REQUEST_CODE = 77100
    private const val NOTIFY_ID = 7310
    private const val CHANNEL_ID = "sched_connect"

    fun enabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false)

    /** 24-hour "HH:MM". */
    fun time(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_TIME, "08:00") ?: "08:00"

    /** A second, independent trigger: run Quick Connect when the charger is plugged in. */
    fun onCharge(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ON_CHARGE, false)

    fun setOnCharge(context: Context, value: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ON_CHARGE, value).apply()
    }

    fun setEnabled(context: Context, value: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, value).apply()
        if (value) arm(context) else disarm(context)
    }

    fun setTime(context: Context, value: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_TIME, value).apply()
        if (enabled(context)) arm(context)
    }

    /** (Re)arm the next daily fire. Safe to call any number of times: it replaces the old alarm. */
    fun arm(context: Context) {
        if (!enabled(context)) return
        val app = context.applicationContext
        val am = app.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pending = firePending(app)
        val at = nextTrigger(time(app))
        try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        } catch (_: SecurityException) {
            // Exact alarms can be denied; the inexact alarm still comes, around the chosen time.
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        }
    }

    fun disarm(context: Context) {
        val app = context.applicationContext
        val am = app.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        am.cancel(firePending(app))
    }

    private fun firePending(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            Intent(context, ScheduledConnectReceiver::class.java).setAction(ACTION_FIRE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    /** The next wall-clock moment after now: today if still ahead, else tomorrow. */
    fun nextTrigger(hhmm: String): Long {
        val parts = hhmm.split(":")
        val h = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: 8
        val m = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
        val now = java.util.Calendar.getInstance()
        return (now.clone() as java.util.Calendar).apply {
            set(java.util.Calendar.HOUR_OF_DAY, h)
            set(java.util.Calendar.MINUTE, m)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
            if (timeInMillis <= now.timeInMillis) add(java.util.Calendar.DAY_OF_YEAR, 1)
        }.timeInMillis
    }

    /**
     * The tap-carrying notice shown when Android refused the background service start: the tap
     * lands on the same invisible activity the widgets use, which may ask the VPN consent and
     * start the connect -- a gesture is exactly what those rules ask for.
     */
    fun postRefused(context: Context) {
        runCatching {
            val app = context.applicationContext
            val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(
                    android.app.NotificationChannel(
                        CHANNEL_ID,
                        "Scheduled connect",
                        android.app.NotificationManager.IMPORTANCE_DEFAULT,
                    ),
                )
            }
            val tap = PendingIntent.getActivity(
                app,
                REQUEST_CODE + 1,
                Intent(app, com.mlmvpn.scanner.widget.WidgetActionActivity::class.java)
                    .setAction(com.mlmvpn.scanner.widget.WidgetActions.ACTION_TOGGLE)
                    .putExtra(com.mlmvpn.scanner.widget.WidgetActions.EXTRA_METHOD, "quick")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = NotificationCompat.Builder(app, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(R.string.sched_notify_title))
                .setContentText(context.getString(R.string.sched_notify_body))
                .setContentIntent(tap)
                .setAutoCancel(true)
                .build()
            NotificationManagerCompat.from(app).notify(NOTIFY_ID, notification)
        }
    }
}

/**
 * Fires once a day, re-arms for the next day first, and then either skips (already connected)
 * or starts the widget's Quick connect. Boot and app-update broadcasts only re-arm: the alarm
 * clock does not survive either of them.
 */
class ScheduledConnectReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        when (intent.action) {
            ScheduledConnect.ACTION_FIRE -> {
                ScheduledConnect.arm(app)
                if (!ScheduledConnect.enabled(app)) return
                tryQuickConnect(app)
            }
            // The charger is a trigger of its own -- no alarm, no re-arm: every plug-in is one.
            Intent.ACTION_POWER_CONNECTED -> {
                if (!ScheduledConnect.onCharge(app)) return
                tryQuickConnect(app)
            }
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> ScheduledConnect.arm(app)
        }
    }

    private fun tryQuickConnect(app: Context) {
        val up = runCatching {
            com.mlmvpn.scanner.ui.home.ActiveEngines.idsNow(app).isNotEmpty()
        }.getOrDefault(false)
        if (up) return
        runCatching {
            com.mlmvpn.scanner.widget.WidgetConnectService.start(
                app, "quick", null, notifyOnRefusal = true,
            )
        }.onFailure { ScheduledConnect.postRefused(app) }
    }
}
