package com.mlmvpn.scanner.engines.i2p

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import com.mlmvpn.scanner.MainActivity
import com.mlmvpn.scanner.R
import org.purplei2p.i2pd.nativelib.I2pdNative
import java.io.File
import java.net.BindException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Optional i2pd router in an isolated app process. Upstream i2pd global native state cannot
 * be reinitialized in one process; after stopping, this service terminates only :mma_i2p.
 * Its loopback HTTP proxy has no per-app authentication. Start is explicitly user initiated.
 */
class I2pRouterService : Service() {
    companion object {
        const val START = "com.mma.vpn.i2p.START"
        const val STOP = "com.mma.vpn.i2p.STOP"
        const val QUERY = 1
        const val STATE = 2
        private const val CHANNEL = "mma_i2p_router"
        private const val NOTIFICATION_ID = 9032
    }

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val stopRequested = AtomicBoolean(false)
    private val used = AtomicBoolean(false)
    private val failed = AtomicBoolean(false)
    private val failureLock = Any()
    @Volatile private var phase = "off"
    @Volatile private var reason = ""
    private var nativeInitialized = false // control worker only

    private val messenger = Messenger(Handler(Looper.getMainLooper()) { msg ->
        if (msg.what != QUERY) return@Handler false
        val reply = Message.obtain(null, STATE).apply {
            data = Bundle().apply { putString("phase", phase); putString("reason", reason) }
        }
        runCatching { msg.replyTo?.send(reply) }
        true
    })
    override fun onCreate() {
        super.onCreate()
        val saved = getSharedPreferences("i2p_runtime_status", MODE_PRIVATE).getString("failure", "").orEmpty()
        if (saved.isNotEmpty()) { reason = saved; phase = "failed" }
    }
    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            START -> begin()
            STOP -> stopRouter()
            else -> if (phase == "off") stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    private fun begin() {
        if (!used.compareAndSet(false, true)) return
        synchronized(failureLock) { getSharedPreferences("i2p_runtime_status", MODE_PRIVATE).edit().remove("failure").commit() }
        stopRequested.set(false); phase = "starting"; reason = ""
        try {
            startForeground(NOTIFICATION_ID, notification())
            worker.execute {
                try {
                    if (stopRequested.get()) return@execute
                    // Best-effort conflict check. It cannot reserve the port until i2pd binds.
                    ServerSocket().use { it.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 4444)) }
                    val root = prepareData()
                    if (stopRequested.get()) return@execute
                    I2pdNative.setFatalHandler { requestFailure("native_fatal") }
                    val error = I2pdNative.init(root.absolutePath, arrayOf(
                        "--datadir=${root.absolutePath}",
                        "--conf=${File(root, "mma-i2pd.conf").absolutePath}",
                        "--tunconf=${File(root, "tunnels.conf").absolutePath}",
                        "--tunnelsdir=${File(root, "tunnels.d").absolutePath}",
                        "--certsdir=${File(root, "certificates").absolutePath}",
                    ), "english")
                    if (error != null) { requestFailure("init_failed"); return@execute }
                    nativeInitialized = true
                    if (stopRequested.get() || failed.get()) return@execute
                    val startError = I2pdNative.start()
                    if (startError != null) { requestFailure("start_failed"); return@execute }
                    if (stopRequested.get() || failed.get()) return@execute
                    phase = "started" // Native start accepted, not proof of network bootstrap.
                    main.post { if (!stopRequested.get()) runCatching { getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification()) } }
                } catch (_: BindException) {
                    requestFailure("port_in_use")
                } catch (_: java.io.FileNotFoundException) {
                    requestFailure("runtime_missing")
                } catch (_: Throwable) {
                    requestFailure("runtime_or_start_failed")
                }
            }
        } catch (_: Exception) {
            phase = "failed"; reason = "foreground_start_failed"; stopSelf()
        }
    }

    private fun prepareData(): File {
        val root = File(noBackupFilesDir, "i2pd")
        if (!root.isDirectory && !root.mkdirs()) error("cannot create router directory")
        for (name in listOf("certificates", "addressbook")) copyAssetTree("i2pd-bundled/$name", File(root, name))
        val tunnelDir = File(root, "tunnels.d")
        if (!tunnelDir.isDirectory && !tunnelDir.mkdirs()) error("cannot create tunnel directory")
        val tunnels = File(root, "tunnels.conf")
        if (!tunnels.exists()) tunnels.writeText("")
        File(root, "mma-i2pd.conf").writeText("""
            loglevel = error
            ipv4 = true
            ipv6 = false
            bandwidth = L
            notransit = true
            [ntcp2]
            enabled = true
            [ssu2]
            enabled = true
            published = false
            [http]
            enabled = false
            [httpproxy]
            enabled = true
            address = 127.0.0.1
            port = 4444
            inbound.length = 3
            outbound.length = 3
            [socksproxy]
            enabled = false
            [sam]
            enabled = false
            [bob]
            enabled = false
            [i2cp]
            enabled = false
            [upnp]
            enabled = false
            [reseed]
            verify = true
        """.trimIndent() + "\n")
        return root
    }

    /** Keep existing user data; copy only the pinned bootstrap files that are absent. */
    private fun copyAssetTree(asset: String, dest: File) {
        val children = assets.list(asset).orEmpty()
        if (children.isEmpty()) {
            if (!dest.exists()) {
                val parent = dest.parentFile ?: error("missing asset parent")
                if (!parent.isDirectory && !parent.mkdirs()) error("cannot create asset parent")
                // Do not leave a truncated certificate after process death during a copy.
                val temp = File(parent, ".${dest.name}.mma-tmp")
                try {
                    assets.open(asset).use { input -> temp.outputStream().use { input.copyTo(it) } }
                    if (!temp.renameTo(dest)) error("cannot commit bootstrap asset")
                } finally { temp.delete() }
            }
        } else {
            if (!dest.isDirectory && !dest.mkdirs()) error("cannot create asset directory")
            for (child in children) copyAssetTree("$asset/$child", File(dest, child))
        }
    }

    private fun requestFailure(code: String) {
        if (stopRequested.get() || !failed.compareAndSet(false, true)) return
        reason = code; phase = "failed"
        // A hung native start/stop must not leave a failed router running indefinitely.
        main.postDelayed({ Process.killProcess(Process.myPid()) }, 15_000)
        // The native fatal callback can be followed immediately by exit(). Persist before
        // returning from the callback rather than scheduling a writer that may never run.
        // Do not call native stop here: the callback can hold i2pd's own locks.
        synchronized(failureLock) {
            if (!stopRequested.get()) getSharedPreferences("i2p_runtime_status", MODE_PRIVATE).edit().putString("failure", code).commit()
        }
        try {
            worker.execute {
                if (nativeInitialized) try { I2pdNative.stop() } catch (_: Throwable) {}
                nativeInitialized = false
                main.post {
                    if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE)
                    else @Suppress("DEPRECATION") stopForeground(true)
                    stopSelf()
                    Process.killProcess(Process.myPid())
                }
            }
        } catch (_: RejectedExecutionException) { Process.killProcess(Process.myPid()) }
    }

    private fun stopRouter() {
        if (!stopRequested.compareAndSet(false, true)) return
        synchronized(failureLock) { getSharedPreferences("i2p_runtime_status", MODE_PRIVATE).edit().remove("failure").commit() }
        phase = "stopping"
        main.postDelayed({ Process.killProcess(Process.myPid()) }, 15_000)
        try {
            worker.execute {
                if (nativeInitialized) try { I2pdNative.stop() } catch (_: Throwable) {}
                nativeInitialized = false
                main.post {
                    if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE)
                    else @Suppress("DEPRECATION") stopForeground(true)
                    stopSelf()
                    // This is the dedicated router process, never the main MMA process.
                    Process.killProcess(Process.myPid())
                }
            }
        } catch (_: RejectedExecutionException) { Process.killProcess(Process.myPid()) }
    }

    override fun onDestroy() {
        if (!stopRequested.get()) {
            stopRequested.set(true)
            main.postDelayed({ Process.killProcess(Process.myPid()) }, 15_000)
            try {
                worker.execute {
                    if (nativeInitialized) try { I2pdNative.stop() } catch (_: Throwable) {}
                    Process.killProcess(Process.myPid())
                }
            } catch (_: RejectedExecutionException) { Process.killProcess(Process.myPid()) }
        }
        worker.shutdown()
        super.onDestroy()
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(CHANNEL, "I2P router", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 0, Intent(this, I2pRouterService::class.java).setAction(STOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else @Suppress("DEPRECATION") Notification.Builder(this)
        return builder.setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("MMA · I2P router")
            .setContentText(if (phase == "started") "Router started; network bootstrap unverified" else "Starting experimental router")
            .setContentIntent(open).setOngoing(true).setCategory(Notification.CATEGORY_SERVICE)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build()).build()
    }
}
