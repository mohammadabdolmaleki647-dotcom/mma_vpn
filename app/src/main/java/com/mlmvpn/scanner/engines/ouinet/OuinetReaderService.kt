package com.mlmvpn.scanner.engines.ouinet

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.SystemClock
import com.mlmvpn.scanner.MainActivity
import com.mlmvpn.scanner.R
import ie.equalit.ouinet.Config
import ie.equalit.ouinet.Ouinet
import okhttp3.Call
import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.net.InetSocketAddress
import java.net.InetAddress
import java.net.UnknownHostException
import java.net.Proxy
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/** One user initiated, text-only request. Native globals live and die in :mma_ouinet. */
class OuinetReaderService : Service() {
    companion object {
        const val FETCH = "com.mma.vpn.ouinet.FETCH"
        const val STOP = "com.mma.vpn.ouinet.STOP"
        const val RESULT = 1
        private const val CHANNEL = "mma_ouinet_reader"
        private const val NOTIFICATION_ID = 9033
        private const val MAX_BYTES = 128 * 1024L
    }
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private fun armTerminationWatchdog() { main.postDelayed({ Process.killProcess(Process.myPid()) }, 15_000) }
    private val busy = AtomicBoolean(false)
    private val cancelled = AtomicBoolean(false)
    @Volatile private var activeCall: Call? = null
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            cancelled.set(true)
            activeCall?.cancel()
            armTerminationWatchdog()
            if (!busy.get()) stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action != FETCH) return START_NOT_STICKY
        @Suppress("DEPRECATION")
        val reply = intent.getParcelableExtra<Messenger>("reply")
        if (!busy.compareAndSet(false, true)) { respond(reply, "busy"); return START_NOT_STICKY }
        val address = intent.getStringExtra("url").orEmpty()
        val publicCache = intent.getBooleanExtra("public_cache", false)
        try {
            startForeground(NOTIFICATION_ID, notification())
            worker.execute { executeRequest(address, publicCache, reply) }
        } catch (_: Throwable) {
            respond(reply, "foreground_start_failed")
            busy.set(false)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun executeRequest(address: String, publicCache: Boolean, reply: Messenger?) {
        var ouinet: Ouinet? = null
        try {
            if (Build.VERSION.SDK_INT < 26) { respond(reply, "unsupported_android"); return }
            if (address.length > 2048) { respond(reply, "invalid_url"); return }
            val url = address.trim().toHttpUrlOrNull()
            if (url == null || url.scheme != "https" || url.username.isNotEmpty() || url.password.isNotEmpty() || url.fragment != null) {
                respond(reply, "invalid_url"); return
            }
            if (url.host == "localhost" || url.host.endsWith(".localhost") || url.host.contains(':') || url.host.matches(Regex("[0-9.]+"))) {
                respond(reply, "invalid_url"); return
            }
            if (cancelled.get()) { respond(reply, "cancelled"); return }
            val settings = JSONObject(assets.open("ouinet-public/settings.json").bufferedReader().use { it.readText() })
            val injectorCert = assets.open("ouinet-public/injector.pem").bufferedReader().use { it.readText() }
            val secretBytes = ByteArray(24).also { SecureRandom().nextBytes(it) }
            val secret = secretBytes.joinToString("") { "%02x".format(it.toInt() and 255) }
            val user = "mma"
            val frontendToken = ByteArray(24).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it.toInt() and 255) }
            val config = Config.ConfigBuilder(this)
                .setCacheType(settings.getString("cache-type"))
                .setCacheHttpPubKey(settings.getString("cache-http-public-key"))
                .setInjectorCredentials(settings.getString("injector-credentials"))
                .setInjectorTlsCert(injectorCert)
                .setListenOnTcp("127.0.0.1:0")
                .setFrontEndEp("127.0.0.1:0")
                .setClientCredentials("$user:$secret")
                .setFrontEndAccessToken(frontendToken)
                .setDisableOriginAccess(true)
                .setDisableBridgeAnnouncement(true)
                .setDisableUpnp(true)
                .setDisableLocalPeerDiscovery(true)
                .setMetricsEnableOnStart(false)
                .setEnableLogFile(false)
                .setLogLevel(Config.LogLevel.ERROR)
                .build()
            // 1.7.2 has no Android setter for --drop-saved-opts. Prevent a previous
            // front-end setting from silently re-enabling direct origin access or logs.
            val repo = File(config.ouinetDirectory)
            val saved = File(repo, "ouinet-client.saved.conf")
            if (saved.exists() && !saved.delete()) error("cannot clear saved options")
            File(repo, "ouinet-client.conf").writeText("")
            ouinet = Ouinet(this, config)
            ouinet.start()
            val deadline = SystemClock.elapsedRealtime() + 45_000
            while (!cancelled.get() && SystemClock.elapsedRealtime() < deadline) {
                when (ouinet.state) {
                    Ouinet.RunningState.Started, Ouinet.RunningState.Degraded -> break
                    Ouinet.RunningState.Failed, Ouinet.RunningState.Stopped -> error("startup")
                    else -> Thread.sleep(250)
                }
            }
            if (cancelled.get()) { respond(reply, "cancelled"); return }
            if (ouinet.state !in setOf(Ouinet.RunningState.Started, Ouinet.RunningState.Degraded)) error("startup")
            val ep = ouinet.proxyEndpoint
            val match = Regex("^127\\.0\\.0\\.1:([0-9]{1,5})$").matchEntire(ep) ?: error("endpoint")
            val port = match.groupValues[1].toInt().takeIf { it in 1..65535 } ?: error("endpoint")

            // Trust ONLY the local Ouinet CA for this client; never install it system-wide.
            val certificate = File(config.caRootCertPath).inputStream().use { CertificateFactory.getInstance("X.509").generateCertificate(it) }
            val keyStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null); setCertificateEntry("ouinet", certificate) }
            val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(keyStore) }
            val tm = trust.trustManagers.filterIsInstance<X509TrustManager>().single()
            val tls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(tm), SecureRandom()) }
            val proxyAuth = Credentials.basic(user, secret)
            val client = OkHttpClient.Builder()
                .proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), port)))
                // Never resolve the target on the host if proxy setup fails.
                .dns { name -> if (name == "127.0.0.1") listOf(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))) else throw UnknownHostException("direct DNS disabled") }
                .retryOnConnectionFailure(false)
                .proxyAuthenticator { _, response ->
                    if (response.request.header("Proxy-Authorization") != null) null
                    else response.request.newBuilder().header("Proxy-Authorization", proxyAuth).build()
                }
                .sslSocketFactory(tls.socketFactory, tm)
                .followRedirects(false).followSslRedirects(false)
                .connectTimeout(20, TimeUnit.SECONDS).readTimeout(45, TimeUnit.SECONDS).callTimeout(65, TimeUnit.SECONDS)
                .build()
            val builder = Request.Builder().url(url).get().header("User-Agent", "MMA-Ouinet-Reader")
            if (publicCache) builder.header("X-Ouinet-Group", url.host.removePrefix("www."))
            else builder.header("X-Ouinet-Private", "true")
            val call = client.newCall(builder.build())
            activeCall = call
            if (cancelled.get()) call.cancel()
            call.execute().use { response ->
                if (response.isRedirect) { respond(reply, "redirect", response.code); return }
                val body = response.body ?: run { respond(reply, "empty", response.code); return }
                val type = body.contentType()?.toString().orEmpty()
                val media = body.contentType()
                if (media == null || !(media.type == "text" || media.subtype in setOf("json", "xml", "xhtml+xml"))) {
                    respond(reply, "unsupported_type", response.code); return
                }
                val source = body.source()
                val buffer = okio.Buffer()
                var remaining = MAX_BYTES + 1
                while (remaining > 0) {
                    val n = source.read(buffer, minOf(8192, remaining))
                    if (n == -1L) break
                    remaining -= n
                }
                if (buffer.size > MAX_BYTES) { respond(reply, "too_large", response.code); return }
                val charset = media.charset(Charsets.UTF_8) ?: Charsets.UTF_8
                val text = buffer.readString(charset).take(32_000)
                val sourceLabel = response.header("X-Ouinet-Source").orEmpty().take(120)
                respond(reply, "ok", response.code, text, type, sourceLabel)
            }
        } catch (_: Throwable) {
            respond(reply, if (cancelled.get()) "cancelled" else "network_or_start_failed")
        } finally {
            activeCall = null
            // Upstream stop joins its native worker; a hung join must not leave networking alive.
            armTerminationWatchdog()
            try { ouinet?.stop() } catch (_: Throwable) {}
            busy.set(false)
            stopSelf()
            Process.killProcess(Process.myPid())
        }
    }

    private fun respond(reply: Messenger?, error: String, status: Int = 0, text: String = "", type: String = "", source: String = "") {
        val data = Bundle().apply {
            putString("error", error); putInt("status", status); putString("text", text)
            putString("type", type); putString("source", source)
        }
        runCatching { reply?.send(Message.obtain(null, RESULT).apply { this.data = data }) }
    }
    override fun onDestroy() {
        cancelled.set(true); activeCall?.cancel(); worker.shutdown(); super.onDestroy()
        // No other feature lives in this process. Do not leave native threads behind on teardown.
        Process.killProcess(Process.myPid())
    }
    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(CHANNEL, "Ouinet reader", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 0, Intent(this, OuinetReaderService::class.java).setAction(STOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else @Suppress("DEPRECATION") Notification.Builder(this)
        return b.setSmallIcon(R.drawable.ic_notification).setContentTitle("MMA · Ouinet")
            .setContentText("Retrieving content; experimental").setContentIntent(open).setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE).addAction(Notification.Action.Builder(null, "Stop", stop).build()).build()
    }
}
