package com.mlmvpn.core.conduit

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.util.Base64
import ca.psiphon.PsiphonTunnel
import com.mlmvpn.scanner.MainActivity
import com.mlmvpn.scanner.R
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Optional volunteer Inproxy relay. Runs in :conduit so Psiphon's process-global singleton
 * never replaces MMA's client tunnel. It does not create a VPN or start automatically.
 * This uses the network configuration extracted from an official CLI as an unofficial,
 * unverified compatibility attempt; a started controller does not prove broker connectivity.
 */
class ConduitRelayService : Service(), PsiphonTunnel.HostService {
    companion object {
        const val ACTION_START = "com.mma.vpn.conduit.START"
        const val ACTION_STOP = "com.mma.vpn.conduit.STOP"
        const val MSG_QUERY = 1
        const val MSG_STATE = 2
        private const val CHANNEL = "mma_conduit_relay"
        private const val NOTIFICATION_ID = 9031
        private const val MAX_CLIENTS = 3
        // 125000 bytes/s each direction is approximately 1 Mbit/s each; not a total cap.
        private const val DIRECTION_LIMIT = 125000
    }

    private val control = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val running = AtomicBoolean(false)
    private val stopping = AtomicBoolean(false)
    private val upload = AtomicLong(0)
    private val download = AtomicLong(0)
    @Volatile private var phase = "off"
    @Volatile private var reason = ""
    @Volatile private var announcing = 0
    @Volatile private var connected = 0
    @Volatile private var configuration = ""
    private var tunnel: PsiphonTunnel? = null // only control thread accesses this

    private val binder = Messenger(Handler(Looper.getMainLooper()) { msg ->
        if (msg.what != MSG_QUERY) return@Handler false
        val state = Message.obtain(null, MSG_STATE).apply {
            data = Bundle().apply {
                putString("phase", phase)
                putString("reason", reason)
                putInt("announcing", announcing)
                putInt("connected", connected)
                putLong("upload", upload.get())
                putLong("download", download.get())
            }
        }
        runCatching { msg.replyTo?.send(state) }
        true
    })

    override fun onBind(intent: Intent?): IBinder = binder.binder
    override fun getContext(): Context = this
    override fun getPsiphonConfig(): String = configuration
    // When operating as a relay, no VPN is created and no socket is protected here.
    override fun bindToDevice(fd: Long) = Unit
    override fun onDiagnosticMessage(message: String) = Unit // Never store raw Psiphon notices.

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> begin()
            ACTION_STOP -> if (running.get()) requestStop(null) else stopSelf(startId)
            else -> if (!running.get()) stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    private fun begin() {
        if (!running.compareAndSet(false, true)) return
        stopping.set(false)
        phase = "starting"; reason = ""; announcing = 0; connected = 0
        upload.set(0); download.set(0)
        try {
            startForeground(NOTIFICATION_ID, notification())
            control.execute {
                try {
                    if (stopping.get()) return@execute
                    configuration = makeConfiguration()
                    if (stopping.get()) return@execute
                    val instance = PsiphonTunnel.newPsiphonTunnel(this)
                    tunnel = instance
                    instance.setVpnMode(false)
                    if (stopping.get()) return@execute
                    instance.startTunneling("")
                    // startTunneling initiates work asynchronously; only activity callbacks
                    // can establish that the broker is accepting client announcements.
                } catch (_: java.io.FileNotFoundException) {
                    requestStop("network_config_missing")
                } catch (_: Throwable) {
                    requestStop("start_failed")
                }
            }
        } catch (_: Exception) {
            running.set(false); phase = "failed"; reason = "foreground_start_failed"; stopSelf()
        }
    }

    private fun makeConfiguration(): String {
        val raw = assets.open("conduit/official_network.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        if (raw.length > 262144) error("configuration too large")
        val config = JSONObject(raw)
        val dataRoot = File(noBackupFilesDir, "conduit")
        if (!dataRoot.isDirectory && !dataRoot.mkdirs()) error("cannot create data directory")
        config.put("ClientPlatform", "Android")
        config.put("ClientVersion", packageManager.getPackageInfo(packageName, 0).versionCode.toString())
        config.put("DataRootDirectory", dataRoot.absolutePath)
        config.put("InproxyEnableProxy", true)
        config.put("DisableTunnels", true)
        config.put("DisableLocalHTTPProxy", true)
        config.put("DisableLocalSocksProxy", true)
        config.put("EmitBytesTransferred", false)
        config.put("EmitInproxyProxyActivity", true)
        config.put("InproxyMaxCommonClients", MAX_CLIENTS)
        config.put("InproxyMaxPersonalClients", 0)
        config.put("InproxyLimitUpstreamBytesPerSecond", DIRECTION_LIMIT)
        config.put("InproxyLimitDownstreamBytesPerSecond", DIRECTION_LIMIT)
        config.put("InproxyProxySessionPrivateKey", readOrCreateIdentity(dataRoot))
        return config.toString()
    }

    private fun readOrCreateIdentity(root: File): String {
        val file = File(root, "station.key")
        if (file.isFile) {
            val key = file.readText(Charsets.US_ASCII).trim()
            require(Base64.decode(key, Base64.NO_WRAP).size == 64) { "invalid identity" }
            return key
        }
        val privateKey = Ed25519PrivateKeyParameters(SecureRandom())
        val raw = privateKey.encoded + privateKey.generatePublicKey().encoded
        val key = Base64.encodeToString(raw, Base64.NO_WRAP or Base64.NO_PADDING)
        val tmp = File(root, "station.key.tmp")
        tmp.writeText(key, Charsets.US_ASCII)
        if (!tmp.renameTo(file)) { tmp.delete(); error("cannot persist identity") }
        return key
    }

    override fun onInproxyProxyActivity(
        announcing: Int, connectingClients: Int, connectedClients: Int,
        bytesUp: Long, bytesDown: Long,
        personalRegionActivity: Map<String, PsiphonTunnel.RegionActivitySnapshot>,
        commonRegionActivity: Map<String, PsiphonTunnel.RegionActivitySnapshot>,
    ) {
        if (!running.get() || stopping.get()) return
        this.announcing = announcing.coerceAtLeast(0)
        this.connected = connectedClients.coerceAtLeast(0)
        if (bytesUp > 0) upload.updateAndGet { old -> if (Long.MAX_VALUE - old < bytesUp) Long.MAX_VALUE else old + bytesUp }
        if (bytesDown > 0) download.updateAndGet { old -> if (Long.MAX_VALUE - old < bytesDown) Long.MAX_VALUE else old + bytesDown }
        phase = if (announcing > 0 || connectingClients > 0 || connectedClients > 0) "announcing" else "starting"
        main.post { if (running.get() && !stopping.get()) runCatching { getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification()) } }
    }

    override fun onInproxyMustUpgrade() { requestStop("upgrade_required") }
    override fun onExiting() { if (!stopping.get()) requestStop("controller_exited") }

    private fun requestStop(failure: String?) {
        if (!running.get() || !stopping.compareAndSet(false, true)) return
        phase = if (failure == null) "stopping" else "failed"
        reason = failure.orEmpty()
        // If the core never returns from start/stop, terminate only the relay process.
        val watchdog = Runnable { Process.killProcess(Process.myPid()) }
        main.postDelayed(watchdog, 15_000)
        try {
            control.execute {
                try { tunnel?.stop() } catch (_: Throwable) {} finally { tunnel = null }
                configuration = ""
                main.post {
                    main.removeCallbacks(watchdog)
                    // A visible settings screen may still be bound, so stopSelf alone would not
                    // destroy the service or remove its foreground notification. Transition to
                    // OFF on the same thread as new starts to avoid removing a new notification.
                    if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE)
                    else @Suppress("DEPRECATION") stopForeground(true)
                    running.set(false)
                    if (failure == null) phase = "off"
                    stopSelf()
                }
            }
        } catch (_: RejectedExecutionException) { Process.killProcess(Process.myPid()) }
    }

    override fun onDestroy() {
        stopping.set(true)
        // A bound service can be destroyed independently of a normal Stop request. A stuck
        // native start/stop must not leave the volunteer relay alive without a notification.
        main.postDelayed({ Process.killProcess(Process.myPid()) }, 15_000)
        try { control.execute {
            try { tunnel?.stop() } catch (_: Throwable) {} finally { tunnel = null; configuration = "" }
            Process.killProcess(Process.myPid())
        } } catch (_: RejectedExecutionException) { Process.killProcess(Process.myPid()) }
        control.shutdown()
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else @Suppress("DEPRECATION") stopForeground(true)
        super.onDestroy()
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(CHANNEL, "Conduit volunteer relay", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 0, Intent(this, ConduitRelayService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else @Suppress("DEPRECATION") Notification.Builder(this)
        return b.setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("MMA · Conduit experimental")
            .setContentText(if (phase == "announcing") "Station announcing; $connected connected" else "Starting; broker connectivity unverified")
            .setContentIntent(open).setOngoing(true).setCategory(Notification.CATEGORY_SERVICE)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build()).build()
    }
}
