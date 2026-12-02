package com.mlmvpn.scanner.engines.argo

import android.content.Context
import android.util.Log
import com.mlmvpn.scanner.MyVpnService
import com.mlmvpn.scanner.data.LastEngine
import com.mlmvpn.scanner.engines.mma.MmaXray
import com.mlmvpn.scanner.utils.LocalPort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Proxy

/**
 * Argo engine (MMA rewrite of MLM VPN 1.2.49 `ArgoEngine`).
 *
 * Connect = walk the ranked pool, run Argo's handshake against each server until one answers,
 * then hand Xray a VMess-over-TLS config for the session it returned. A dropped session (the
 * service FAILED while Argo owned it) is re-authenticated once by the watcher.
 */
object ArgoEngine {

    private const val TAG = "ArgoEngine"
    const val NODE_ID = LastEngine.ARGO_MARKER
    const val REMARKS = "MMA · Argo"
    private const val MAX_TRIES = 10

    sealed class Conn {
        object Idle : Conn()
        data class Connecting(val step: String, val host: String = "", val attempt: Int = 0) : Conn()
        data class Connected(val id: String, val kind: String, val host: String, val ms: Long, val proxyMode: Boolean) : Conn()
        data class Failed(val error: String) : Conn()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var app: Context
    private val _conn = MutableStateFlow<Conn>(Conn.Idle)
    val conn: StateFlow<Conn> = _conn
    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log
    private var job: Job? = null
    private var watch: Job? = null
    @Volatile private var wanted = false

    fun init(ctx: Context) {
        if (!::app.isInitialized) app = ctx.applicationContext
        ArgoPool.init(app)
    }

    private fun log(line: String) {
        Log.d(TAG, line)
        val stamp = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        _log.value = (_log.value + "$stamp  $line").takeLast(120)
    }

    /** The live session: what a keep-alive is sent for and what a fresh config is built from. */
    private data class Live(val item: ArgoPool.Item, val ip: String, val info: ArgoProtocol.SessionInfo, val since: Long)
    @Volatile private var live: Live? = null
    /** A recovery is relaunching the tunnel: the FAILED/IDLE it passes through is its own, not a drop. */
    private val recovering = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Allow several minutes of transient probe failures before disrupting a running tunnel. */
    private const val CHECK_MS = 30_000L
    private const val DEAD_AFTER = 6
    /** The session's keep-alive ("ping" on the session header) every 60 s, best effort. */
    private const val PING_MS = 60_000L

    /** The running tunnel's proxy, so lists can be fetched through whatever is connected. */
    private fun tunnelProxy(): Proxy? =
        if (MyVpnService.connectionPhaseFlow.value == MyVpnService.Phase.CONNECTED)
            Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", LocalPort.get(app) + 10000)) else null

    fun connectAsync(ctx: Context, itemId: String? = null, proxyMode: Boolean = false): Job {
        init(ctx)
        job?.cancel()
        watch?.cancel()
        live = null
        wanted = true
        // Cleared on the user's connect only: a recovery keeps the log of the drop it recovers from.
        _log.value = emptyList()
        return scope.launch { connect(itemId, proxyMode) }.also { job = it }
    }

    private suspend fun connect(itemId: String?, proxyMode: Boolean, installWatcher: Boolean = true) {
        if (ArgoPool.items.value.isEmpty()) {
            _conn.value = Conn.Connecting("update")
            log("فهرست خالی است؛ دریافت فهرست رسمی و منابع…")
            ArgoPool.update(tunnelProxy())
        }
        val candidates = if (itemId != null) ArgoPool.items.value.filter { it.id == itemId } else ArgoPool.ranked()
        if (candidates.isEmpty()) {
            _conn.value = Conn.Failed("هیچ سروری پیدا نشد. یک بلاک پل یا دامنهٔ فالکن اضافه کنید یا فهرست را به‌روز کنید.")
            return
        }
        for ((i, item) in candidates.take(MAX_TRIES).withIndex()) {
            if (!wanted) return
            _conn.value = Conn.Connecting("auth", item.host, i + 1)
            val ip = ArgoPool.connectIpFor(item)
            val auth = withContext(Dispatchers.IO) { ArgoNet.authenticate(item.host, item.port, ip, item.protocol) }
            currentCoroutineContext().ensureActive()
            if (!wanted || (!installWatcher && anotherEngineOwnsService())) return
            if (!auth.ok || auth.info == null) {
                log("✗ ${item.host}: ${auth.error}")
                continue
            }
            log("✓ ${item.host} — ${auth.ms} ms")
            _conn.value = Conn.Connecting("tunnel", item.host, i + 1)
            val config = MmaXray.wrap(app, REMARKS, ArgoProtocol.xrayOutbound(item.endpoint(), auth.info, "proxy", ip))
            if (MmaXray.launch(app, config, NODE_ID, proxyMode)) {
                live = Live(item, ip, auth.info, System.currentTimeMillis())
                _conn.value = Conn.Connected(item.id, item.kind, item.host, auth.ms, proxyMode)
                if (installWatcher) startWatch(item.id, proxyMode)
                return
            }
            log("✗ ${item.host}: تونل بالا نیامد")
        }
        _conn.value = Conn.Failed("هیچ‌کدام از ${minOf(candidates.size, MAX_TRIES)} سرور اول جواب نداد. «آزمایش همه» یا به‌روزرسانی فهرست را امتحان کنید.")
    }

    /**
     * Keeps an Argo session up (Round 37: "Argo drops every few minutes").
     *
     * Before, Argo had no keep-alive and no health check of its own: the shared SessionWatchdog
     * replayed the whole engine (a full disconnect, a new list walk, a new connect) after two missed
     * probes a minute apart -- one slow probe on a mobile link was enough to tear down a session
     * that was working. Now:
     *  - the session's keep-alive goes to the server every minute (best effort; its answer is logged);
     *  - a probe every 30 s, through two different hosts before it counts as a miss, and only six
     *    misses in a row count as a dead session;
     *  - a dead session is re-authenticated on the SAME server (one request) before anything else,
     *    and only if that server refuses does the ranked list get walked again;
     *  - every step is written to Argo's log with the time, so a drop can be traced.
     */
    private fun startWatch(itemId: String, proxyMode: Boolean) {
        watch?.cancel()
        watch = scope.launch {
            launch {
                var retried = false
                MyVpnService.connectionPhaseFlow.collect { phase ->
                    if (!wanted || recovering.get()) return@collect
                    if (phase == MyVpnService.Phase.CONNECTED && isOurs()) {
                        retried = false
                        // The service itself restarts on a network change, passing through IDLE.
                        // Restore the screen's state when that restart really reports CONNECTED.
                        val l = live
                        if (l != null && _conn.value !is Conn.Connected) {
                            _conn.value = Conn.Connected(l.item.id, l.item.kind, l.item.host, 0, proxyMode)
                            log("سرویس پس از تغییر شبکه دوباره وصل شد")
                        }
                    } else if (phase == MyVpnService.Phase.CONNECTED && MyVpnService.connectedNodeIdFlow.value != NODE_ID) {
                        // A different engine took over. Never revive Argo over the user's choice.
                        wanted = false
                        _conn.value = Conn.Idle
                    } else if (phase == MyVpnService.Phase.FAILED && !retried) {
                        retried = true
                        log("سرویس تونل خطا داد؛ احراز هویت دوباره روی همین سرور…")
                        delay(1_000)
                        recover(live?.item?.id ?: itemId, proxyMode)
                    } else if (phase == MyVpnService.Phase.IDLE && _conn.value is Conn.Connected) {
                        _conn.value = Conn.Idle
                    }
                }
            }
            launch {
                var lastCode = Int.MIN_VALUE
                while (true) {
                    delay(PING_MS)
                    val l = live ?: continue
                    if (!wanted || !isOurs()) continue
                    val code = withContext(Dispatchers.IO) { ArgoNet.ping(l.item.host, l.item.port, l.ip, l.info) }
                    if (code != lastCode) {
                        log("نگه‌دارندهٔ نشست: پاسخ ${if (code > 0) code.toString() else "ندارد"}")
                        lastCode = code
                    }
                }
            }
            var misses = 0
            while (true) {
                delay(CHECK_MS)
                if (!wanted) return@launch
                // Only a CONNECTED tunnel of ours is probed; a reconnect in progress is left alone.
                if (!isOurs() || MyVpnService.connectionPhaseFlow.value != MyVpnService.Phase.CONNECTED) { misses = 0; continue }
                val ok = MmaXray.probe(app, timeoutMs = 12_000) ||
                    MmaXray.probe(app, url = "http://www.gstatic.com/generate_204", timeoutMs = 12_000)
                if (ok) {
                    if (misses > 0) log("نشست دوباره جواب داد")
                    misses = 0
                    continue
                }
                misses++
                log("بررسی سلامت: جوابی نیامد ($misses از $DEAD_AFTER)")
                if (misses >= DEAD_AFTER) {
                    val age = live?.let { (System.currentTimeMillis() - it.since) / 1000 } ?: 0L
                    log("نشست پس از ${age / 60} دقیقه و ${age % 60} ثانیه از کار افتاد؛ تازه‌سازی…")
                    recover(live?.item?.id ?: itemId, proxyMode)
                    // Recovery reuses this watcher; do not cancel or lose monitoring.
                    misses = 0
                }
            }
        }
    }

    /** Re-authenticate on the same server and relaunch; walk the ranked list only if that fails. */
    private suspend fun recover(itemId: String, proxyMode: Boolean) {
        if (!wanted || !recovering.compareAndSet(false, true)) return
        try { recoverInner(itemId, proxyMode) } finally { recovering.set(false) }
    }

    private suspend fun recoverInner(itemId: String, proxyMode: Boolean) {
        val item = ArgoPool.items.value.firstOrNull { it.id == itemId }
        if (item != null) {
            val ip = ArgoPool.connectIpFor(item)
            val auth = withContext(Dispatchers.IO) { ArgoNet.authenticate(item.host, item.port, ip, item.protocol) }
            currentCoroutineContext().ensureActive()
            if (!wanted) return
            // Another VPN selected while the network call ran owns the service now.
            if (anotherEngineOwnsService()) {
                wanted = false
                log("بازیابی آرگو لغو شد؛ موتور دیگری فعال است")
                return
            }
            if (auth.ok && auth.info != null) {
                log("✓ نشست تازه روی ${item.host} — ${auth.ms} ms")
                val config = MmaXray.wrap(app, REMARKS, ArgoProtocol.xrayOutbound(item.endpoint(), auth.info, "proxy", ip))
                if (MmaXray.launch(app, config, NODE_ID, proxyMode)) {
                    live = Live(item, ip, auth.info, System.currentTimeMillis())
                    _conn.value = Conn.Connected(item.id, item.kind, item.host, auth.ms, proxyMode)
                    // This recovery is a child of watch. Restarting watch here cancels
                    // the current coroutine and leaves a race with a newer user action.
                    return
                }
            } else {
                log("✗ ${item.host}: ${auth.error}")
            }
        }
        if (!wanted) return
        log("سرور فعلی جواب نداد؛ سرور بعدی…")
        currentCoroutineContext().ensureActive()
        connect(null, proxyMode, installWatcher = false)
    }

    /**
     * A config with a fresh session on the server Argo is on, for MyVpnService to bring back after
     * a network drop -- the stored one's VMess user is short-lived and may have run out meanwhile.
     * Null when there is no session or the server refuses (the service then replays the old one).
     */
    fun freshConfig(ctx: Context): String? {
        init(ctx)
        val l = live ?: return null
        val auth = ArgoNet.authenticate(l.item.host, l.item.port, l.ip, l.item.protocol)
        if (!auth.ok || auth.info == null) {
            log("پس از قطع شبکه: ${l.item.host} احراز نشد (${auth.error})")
            return null
        }
        log("پس از قطع شبکه: نشست تازه روی ${l.item.host}")
        live = l.copy(info = auth.info, since = System.currentTimeMillis())
        return MmaXray.wrap(app, REMARKS, ArgoProtocol.xrayOutbound(l.item.endpoint(), auth.info, "proxy", l.ip))
    }

    fun disconnectAsync(ctx: Context) {
        init(ctx)
        wanted = false
        live = null
        job?.cancel()
        watch?.cancel()
        MmaXray.stop(app, NODE_ID)
        _conn.value = Conn.Idle
    }

    private fun anotherEngineOwnsService(): Boolean {
        val id = MyVpnService.connectedNodeIdFlow.value
        val phase = MyVpnService.connectionPhaseFlow.value
        return id != null && id != NODE_ID &&
            (phase == MyVpnService.Phase.CONNECTING || phase == MyVpnService.Phase.CONNECTED)
    }

    fun isOurs(): Boolean = MmaXray.isOurs(NODE_ID)

    suspend fun update(): Int { return ArgoPool.update(tunnelProxy()) }
}
