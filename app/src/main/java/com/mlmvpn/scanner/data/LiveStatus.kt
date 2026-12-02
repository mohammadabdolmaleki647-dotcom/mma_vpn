package com.mlmvpn.scanner.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.mlmvpn.scanner.MainActivity
import com.mlmvpn.scanner.MyVpnService
import com.mlmvpn.scanner.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

/**
 * What the home's status bar and the tunnel notification both show (Round 30): the exit IP, the
 * live ↓/↑ speed, the session totals and which engine carries the connection.
 *
 * The byte counts come from [SessionTraffic] (both tunnel services publish there); the exit IP is
 * learned once per session -- by the service that knows it (the transport stack measures it, the
 * Xray family asks an echo service through its own SOCKS port) or by the home screen.
 */
object LiveStatus {

    private val _exitIp = MutableStateFlow<String?>(null)
    /** The address the current session leaves from, once known; null while unknown or disconnected. */
    val exitIp: StateFlow<String?> = _exitIp

    fun setExitIp(ip: String?) { _exitIp.value = ip?.trim()?.takeIf { it.isNotEmpty() && it.length <= 45 } }

    /** "1.2 MB/s", "340 KB/s", "0 B/s". */
    fun rate(bytesPerSec: Long): String = size(bytesPerSec) + "/s"

    /** "1.2 GB", "34.5 MB", "820 KB", "12 B". */
    fun size(bytes: Long): String {
        val b = bytes.coerceAtLeast(0L).toDouble()
        return when {
            b >= 1024.0 * 1024 * 1024 -> String.format(Locale.US, "%.2f GB", b / (1024.0 * 1024 * 1024))
            b >= 1024.0 * 1024 -> String.format(Locale.US, "%.1f MB", b / (1024.0 * 1024))
            b >= 1024.0 -> String.format(Locale.US, "%.0f KB", b / 1024.0)
            else -> String.format(Locale.US, "%.0f B", b)
        }
    }

    /** The home label of the engine carrying the connection right now, or null. */
    fun engineLabel(context: Context): String? = runCatching {
        val ids = com.mlmvpn.scanner.ui.home.ActiveEngines.idsNow(context)
        val all = com.mlmvpn.scanner.ui.home.HomeDestinations.GRID_DEFAULT + com.mlmvpn.scanner.ui.home.HomeDestinations.DOCK
        ids.firstNotNullOfOrNull { id -> all.firstOrNull { it.id == id } }?.let { context.getString(it.labelRes) }
            ?: MyVpnService.connectedNodeIdFlow.value?.takeIf { MyVpnService.connectionPhaseFlow.value == MyVpnService.Phase.CONNECTED }
    }.getOrNull()

    // ── the Xray family's notification (MyVpnService had none at all) ──────────────────────

    private const val CHANNEL = "mma_live_v1"
    const val NOTIFICATION_ID = 0x4D4D

    private fun channel(context: Context, nm: NotificationManager) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (nm.getNotificationChannel(CHANNEL) != null) return
        // DEFAULT so lock screens keep the row (LOW is dropped as "silent" on many ROMs), with
        // sound and vibration removed -- and it is only reposted while the screen is on.
        val ch = NotificationChannel(CHANNEL, context.getString(R.string.live_channel), NotificationManager.IMPORTANCE_DEFAULT).apply {
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        runCatching { nm.createNotificationChannel(ch) }
    }

    /**
     * Posts (or updates) the connected notification. [downBps]/[upBps] null = no live figures
     * (screen off, or the user turned the live meter off): the row then carries no counter that
     * would go stale on the lock screen.
     */
    @Suppress("DEPRECATION")
    fun post(context: Context, engine: String?, downBps: Long?, upBps: Long?, rxTotal: Long, txTotal: Long) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        channel(context, nm)
        val open = PendingIntent.getActivity(
            context, 0x4D40,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            context, 0x4D41,
            Intent(context, MyVpnService::class.java).setAction("STOP"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val title = context.getString(R.string.live_title, engine ?: context.getString(R.string.app_name))
        val ip = exitIp.value
        val speed = if (downBps != null && upBps != null) "↓ ${rate(downBps)}   ↑ ${rate(upBps)}" else null
        val totals = context.getString(R.string.live_totals, size(rxTotal), size(txTotal))
        val line = listOfNotNull(speed, totals).joinToString("  ·  ")
        val big = listOfNotNull(speed, totals, ip?.let { context.getString(R.string.live_ip, it) }).joinToString("\n")
        val b = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(context, CHANNEL) else Notification.Builder(context)
        b.setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF2EE59D.toInt())
            .setContentTitle(title)
            .setContentText(line)
            .setStyle(Notification.BigTextStyle().bigText(big))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, context.getString(R.string.live_disconnect), stop)
        if (ip != null) b.setSubText(ip)
        runCatching { nm.notify(NOTIFICATION_ID, b.build()) }
    }

    fun cancel(context: Context) {
        runCatching { context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID) }
    }
}
