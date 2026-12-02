package com.mlmvpn.core.firewall

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import com.mlmvpn.scanner.MainActivity
import com.mlmvpn.scanner.R
import com.mlmvpn.scanner.utils.tr
import com.mlmvpn.scanner.utils.SafeStart

/**
 * Block-only VPN: selected app UIDs are routed to a local TUN and nothing forwards its packets.
 * Non-selected apps bypass it. Optional blocked-packet metadata sampling never forwards traffic.
 * This is deliberately separate from, and cannot run concurrently with, another VPN.
 */
class AppFirewallService : VpnService() {
    private var tun: ParcelFileDescriptor? = null

    override fun onCreate() { super.onCreate(); SafeStart.attach(this) }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            STOP -> {
                closeTun()
                AppFirewall.mutableState.value = AppFirewall.State.Idle
                // SafeStart can deliver directly with startId=0 when background startService is
                // refused; stopSelf(0) would not stop a normally-started service in that case.
                stopForStartId(startId)
            }
            START -> {
                if (tun != null) return START_NOT_STICKY
                AppFirewall.mutableState.value = AppFirewall.State.Starting
                try {
                    startForeground(NOTIFICATION_ID, notification(active = false))
                    if (VpnService.prepare(this) != null) error("permission")
                    if (AppFirewall.otherVpnActive(this)) error("vpn_active")
                    val packages = FirewallPolicy.selected(AppFirewall.packages(this), packageName)
                    if (packages.isEmpty()) error("empty")
                    val builder = Builder().setSession("MMA App Firewall")
                        .addAddress("10.253.0.1", 32).addRoute("0.0.0.0", 0)
                        .addAddress("fd00:253::1", 128).addRoute("::", 0)
                        // Never instruct Android to use an external resolver for this VPN.
                        .addDnsServer("10.253.0.1").setMtu(1500)
                    for (pkg in packages) {
                        try {
                            val info = packageManager.getApplicationInfo(pkg, 0)
                            if (info.uid == applicationInfo.uid) error("own_uid")
                            // Android routes by UID, not package. Refuse a partial shared-UID
                            // selection rather than silently blocking unselected applications.
                            val peers = packageManager.getPackagesForUid(info.uid) ?: error("uid_unknown")
                            if (pkg !in peers) error("uid_unknown")
                            if (peers.any { it !in packages }) error("shared_uid")
                            builder.addAllowedApplication(pkg)
                        } catch (_: android.content.pm.PackageManager.NameNotFoundException) { error("missing_app") }
                    }
                    // Recheck before establishing: do not deliberately take over a VPN that came
                    // up while packages were being prepared. Android offers no atomic reservation.
                    if (AppFirewall.otherVpnActive(this)) error("vpn_active")
                    // There must always be at least one successfully selected app. An empty allow
                    // list means ALL apps to Android and is not an acceptable fallback here.
                    tun = builder.establish() ?: error("establish")
                    if (intent.getBooleanExtra("observe_blocked", false)) BlockedPacketObserver.start(tun!!)
                    AppFirewall.mutableState.value = AppFirewall.State.Active(packages.size)
                    runCatching { getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(active = true)) }
                } catch (e: Exception) {
                    // establish() may have succeeded before observer initialization failed.
                    // Close immediately even if a bound client keeps the service alive.
                    closeTun()
                    AppFirewall.mutableState.value = AppFirewall.State.Error(
                        e.message?.takeIf { it in setOf("permission", "vpn_active", "empty", "missing_app", "own_uid", "shared_uid", "uid_unknown", "establish") } ?: "start_failed")
                    stopForStartId(startId)
                }
            }
            else -> stopForStartId(startId)
        }
        return START_NOT_STICKY
    }

    override fun onRevoke() {
        AppFirewall.mutableState.value = AppFirewall.State.Error("revoked")
        closeTun()
        stopSelf()
        super.onRevoke()
    }

    override fun onDestroy() {
        SafeStart.detach(this)
        closeTun()
        if (AppFirewall.mutableState.value is AppFirewall.State.Active || AppFirewall.mutableState.value is AppFirewall.State.Starting)
            AppFirewall.mutableState.value = AppFirewall.State.Idle
        super.onDestroy()
    }

    private fun stopForStartId(startId: Int) {
        if (startId == 0) stopSelf() else stopSelf(startId)
    }

    private fun closeTun() { BlockedPacketObserver.stop(); runCatching { tun?.close() }; tun = null }

    private fun notification(active: Boolean): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(CHANNEL, "MMA App Firewall", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, AppFirewallService::class.java).setAction(STOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else @Suppress("DEPRECATION") Notification.Builder(this)
        return b.setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (active) tr("فایروال برنامه‌ها فعال است", "App firewall active") else tr("راه‌اندازی فایروال…", "Starting firewall…"))
            .setContentText(if (active) tr("ترافیک برنامه‌های انتخابی به VPN بدون خروجی می‌رود", "Selected apps are routed to a non-forwarding VPN") else tr("در حال آماده‌سازی", "Preparing"))
            .setContentIntent(open).setOngoing(true).setCategory(Notification.CATEGORY_SERVICE)
            .addAction(Notification.Action.Builder(null, tr("توقف", "Stop"), stop).build()).build()
    }

    companion object {
        const val START = "com.mlmvpn.firewall.START"
        const val STOP = "com.mlmvpn.firewall.STOP"
        private const val CHANNEL = "mma_app_firewall"
        private const val NOTIFICATION_ID = 9021
    }
}
