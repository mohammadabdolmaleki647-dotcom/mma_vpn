package com.mlmvpn.scanner.powertunnel

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import com.mlmvpn.core.firewall.AppFirewall
import com.mlmvpn.powertunnel.PowerTunnelProxy
import com.mlmvpn.powertunnel.SocksToHttpBridge
import com.mlmvpn.powertunnel.LocalProxyCredentials
import com.mlmvpn.scanner.tun.PowerTun2proxySession
import com.mlmvpn.scanner.utils.SafeStart
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * User-initiated experimental VPN implementation.
 * TCP via LibertyTunnel; virtual DNS delegates the final DNS lookup to the physical network.
 * UDP/QUIC is not forwarded. No VPN or anti-censorship success is claimed by a launch ACK.
 * The caller must obtain VPN consent first. Never start automatically or silently take over VPNs.
 */
class PowerTunnelVpnService : VpnService() {
    enum class Phase { OFF, STARTING, ROUTING_REQUESTED, STOPPING, FAILED }
    data class Status(val phase: Phase, val reason: String? = null)

    companion object {
        const val START = "com.mma.vpn.powertunnel.VPN_START"
        const val STOP = "com.mma.vpn.powertunnel.VPN_STOP"
        private const val CHANNEL = "mma_power_vpn"
        private const val NOTIFICATION_ID = 9023
        private const val MTU = 1500
        private val stateLock = Any()
        private var owner: PowerTunnelVpnService? = null
        private val mutableStatus = MutableStateFlow(Status(Phase.OFF))
        val status: StateFlow<Status> = mutableStatus
    }

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val stopRequested = AtomicBoolean(false)
    private var started = false // main thread only
    // The worker owns these and performs all cleanup. The TUN descriptor remains owned here;
    // Binder duplicates it into the isolated :power_tun process.
    private var proxy: PowerTunnelProxy? = null
    private var bridge: SocksToHttpBridge? = null
    private var tun: ParcelFileDescriptor? = null
    private var session: PowerTun2proxySession? = null

    override fun onCreate() {
        super.onCreate()
        SafeStart.attach(this)
        synchronized(stateLock) { owner = this; mutableStatus.value = Status(Phase.OFF) }
    }

    private fun publish(phase: Phase, reason: String? = null): Boolean = synchronized(stateLock) {
        if (owner !== this || (phase == Phase.ROUTING_REQUESTED && stopRequested.get())) return false
        mutableStatus.value = Status(phase, reason)
        true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != START) {
            requestStop(null)
            return START_NOT_STICKY
        }
        if (started || stopRequested.get()) return START_NOT_STICKY
        started = true
        publish(Phase.STARTING)
        try {
            startForeground(NOTIFICATION_ID, notification(false))
            worker.execute(::startOnWorker)
        } catch (_: Exception) {
            publish(Phase.FAILED, "foreground_start_failed")
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startOnWorker() {
        var failure: String? = null
        var routingRequested = false
        try {
            if (stopRequested.get()) return
            if (prepare(this) != null) { failure = "vpn_permission"; return }
            if (AppFirewall.otherVpnActive(this)) { failure = "vpn_active"; return }

            val httpUser = LocalProxyCredentials.newToken()
            val httpSecret = LocalProxyCredentials.newToken()
            val socksUser = LocalProxyCredentials.newToken()
            val socksSecret = LocalProxyCredentials.newToken()
            val localProxy = PowerTunnelProxy().also { proxy = it }
            val httpPort = localProxy.start(File(filesDir, "powertunnel"), 0, httpUser, httpSecret)
            if (stopRequested.get()) return
            val localBridge = SocksToHttpBridge(0, httpPort, socksUser, socksSecret, httpUser, httpSecret)
                .also { bridge = it }
            if (stopRequested.get()) return

            // No Android atomic reservation prevents another VPN starting between this check and
            // establish(). Never silently claim that this protects against all VPN takeover races.
            if (AppFirewall.otherVpnActive(this)) { failure = "vpn_active"; return }
            val builder = Builder().setSession("MMA PowerTunnel")
                .setMtu(MTU)
                .addAddress("10.252.0.1", 32)
                .addRoute("0.0.0.0", 0)
                .addDnsServer("1.1.1.1")
            // The proxy's own connections must never loop back into its own TUN. Fail instead of
            // running if exclusion fails. No IPv6 address/route is configured; policy must be
            // verified on devices and no leak-proof claim is made.
            builder.addDisallowedApplication(packageName)
            if (stopRequested.get()) return
            val descriptor = builder.establish() ?: run { failure = "tun_establish"; return }
            tun = descriptor
            if (stopRequested.get()) return
            val native = PowerTun2proxySession(this) {
                // May arrive while start() is still waiting. Cancellation is immediate; resource
                // closure stays serialized with start on the worker.
                requestStop("routing_exited")
            }.also { session = it }
            val accepted = native.start(descriptor.fd, localBridge.port(), MTU, socksUser, socksSecret)
            if (accepted != PowerTun2proxySession.StartResult.ACCEPTED) {
                failure = "routing_${accepted.name.lowercase()}"
                return
            }
            if (!publish(Phase.ROUTING_REQUESTED)) return
            routingRequested = true
            main.post {
                if (!stopRequested.get()) {
                    runCatching {
                        (getSystemService(NOTIFICATION_SERVICE) as? NotificationManager)
                            ?.notify(NOTIFICATION_ID, notification(true))
                    }
                }
            }
        } catch (_: Exception) {
            failure = "start_failed"
        } catch (_: LinkageError) {
            failure = "native_unavailable"
        } finally {
            if (!routingRequested || stopRequested.get()) {
                if (failure != null && !stopRequested.get()) publish(Phase.FAILED, failure)
                closeOnWorker()
                main.post { stopSelf() }
            }
        }
    }

    private fun requestStop(reason: String?) {
        if (!stopRequested.compareAndSet(false, true)) return
        if (reason == null) publish(Phase.STOPPING) else publish(Phase.FAILED, reason)
        try {
            worker.execute {
                closeOnWorker()
                if (reason == null) publish(Phase.OFF)
                main.post { stopSelf() }
            }
        } catch (_: RejectedExecutionException) { stopSelf() }
    }

    private fun closeOnWorker() {
        // Close the SOCKS bridge to release blocked flows, signal the isolated process, and
        // release our TUN descriptor before potentially slow proxy shutdown.
        try { bridge?.close() } catch (_: Exception) {} finally { bridge = null }
        try { session?.close() } catch (_: Exception) {} finally { session = null }
        try { tun?.close() } catch (_: Exception) {} finally { tun = null }
        try { proxy?.close() } catch (_: Exception) {} finally { proxy = null }
    }

    override fun onRevoke() {
        requestStop("vpn_revoked")
        super.onRevoke()
    }

    override fun onDestroy() {
        SafeStart.detach(this)
        stopRequested.set(true)
        try { worker.execute(::closeOnWorker) } catch (_: RejectedExecutionException) {}
        worker.shutdown()
        synchronized(stateLock) {
            if (owner === this) {
                owner = null
                if (mutableStatus.value.phase != Phase.FAILED) mutableStatus.value = Status(Phase.OFF)
            }
        }
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else @Suppress("DEPRECATION") stopForeground(true)
        super.onDestroy()
    }

    private fun notification(routing: Boolean): Notification {
        val nm = getSystemService(NOTIFICATION_SERVICE) as? NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm?.createNotificationChannel(NotificationChannel(CHANNEL, "PowerTunnel VPN", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0, Intent(this, PowerTunnelVpnService::class.java).setAction(STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else @Suppress("DEPRECATION") Notification.Builder(this)
        return builder.setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle(if (routing) "PowerTunnel routing requested" else "Starting PowerTunnel")
            .setContentText("TCP only; routing and connectivity have not been verified")
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build()).build()
    }
}
