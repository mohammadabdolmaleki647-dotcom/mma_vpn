package com.mlmvpn.scanner.engines.hysteria2

import android.content.Context
import com.mlmvpn.scanner.engines.mma.MmaXray
import com.mlmvpn.scanner.local.LocalEngines
import com.mlmvpn.scanner.utils.Hy2Link
import com.mlmvpn.scanner.utils.SecurePrefs
import com.mlmvpn.scanner.utils.tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.util.concurrent.atomic.AtomicInteger

/**
 * Hysteria 2 (HyNetworks/hysteria): the QUIC protocol for lossy lines, run by its own binary
 * (`libhysteria2.so`, built from source by CI).
 *
 * Since 1.4.5 the user types nothing. [autoConnectAsync] reads the public lists of free Hysteria 2
 * servers (other people's public GitHub lists -- MMA runs no server), tries them with the real
 * binary a few at a time, and connects the fastest that carries a real request; if that one fails
 * to come up as a tunnel the next one is used. The last working server is remembered and tried
 * first next time.
 *
 * Per server: a JSON config (server, auth, TLS sni/insecure/pin, optional salamander obfs, a local
 * SOCKS5 listen) is written to filesDir and `hysteria client -c …` runs; local SOCKS5 -> Xray's
 * proxy outbound -> launch/probe -> watch the process. Config files carry the server's password
 * and are deleted as soon as they are not needed.
 */
object Hysteria2Engine {

    const val NODE_ID = "hysteria2"
    private const val LIB = "libhysteria2.so"
    private const val PREFS = "hysteria2_prefs"
    private const val CONFIG_NAME = "hysteria2.json"

    /** Public lists that carry hysteria2:// / hy2:// links. Mirrors after their primary. */
    private val POOLS = listOf(
        // OpenRay first (Round 31): its list is what its own pipeline just saw work -- 20 of 40
        // came up in a real hysteria client on 2026-11-27, against 6 of 40 from Radikal's.
        "https://raw.githubusercontent.com/sakha1370/OpenRay/main/output/kind/hysteria2.txt",
        "https://cdn.jsdelivr.net/gh/sakha1370/OpenRay@main/output/kind/hysteria2.txt",
        "https://raw.githubusercontent.com/0xRadikal/Free-v2ray-Configs/main/protocols/hysteria2.txt",
        "https://cdn.jsdelivr.net/gh/0xRadikal/Free-v2ray-Configs@main/protocols/hysteria2.txt",
        "https://raw.githubusercontent.com/4n0nymou3/multi-proxy-config-fetcher/refs/heads/main/configs/proxy_configs_tested.txt",
        "https://cdn.jsdelivr.net/gh/4n0nymou3/multi-proxy-config-fetcher@main/configs/proxy_configs_tested.txt",
    )
    private const val LOG = "Hysteria2"
    private const val PROBE_URL = "http://cp.cloudflare.com/generate_204"
    private const val MAX_TESTED = 60
    private const val PARALLEL = 6

    /** One server, as the binary needs it. */
    data class Config(
        val server: String,
        val password: String,
        val sni: String,
        val obfs: String,
        val insecure: Boolean,
        val pin: String = "",
        val name: String = "",
    )

    fun loadPrefs(ctx: Context): Config = SecurePrefs.get(ctx.applicationContext, PREFS)
        .let { p ->
            Config(
                server = p.getString("server", "") ?: "",
                password = p.getString("password", "") ?: "",
                sni = p.getString("sni", "") ?: "",
                obfs = p.getString("obfs", "") ?: "",
                insecure = p.getBoolean("insecure", false),
                pin = p.getString("pin", "") ?: "",
                name = p.getString("name", "") ?: "",
            )
        }

    fun savePrefs(ctx: Context, cfg: Config) {
        SecurePrefs.get(ctx.applicationContext, PREFS).edit()
            .putString("server", cfg.server)
            .putString("password", cfg.password)
            .putString("sni", cfg.sni)
            .putString("obfs", cfg.obfs)
            .putBoolean("insecure", cfg.insecure)
            .putString("pin", cfg.pin)
            .putString("name", cfg.name)
            .apply()
    }

    sealed class State {
        object Idle : State()
        data class Connecting(val phase: String) : State()
        data class Connected(val detail: String) : State()
        data class Failed(val error: String) : State()
    }

    /** The last search, for the screen: how many servers were found, tried and answered. */
    data class Search(val found: Int = 0, val tested: Int = 0, val working: Int = 0, val bestMs: Long = 0)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var app: Context
    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state
    private val _output = MutableStateFlow("")
    /** Hysteria's last stdout/stderr line -- shown on the screen so failures are readable. */
    val output: StateFlow<String> = _output
    private val _search = MutableStateFlow(Search())
    val search: StateFlow<Search> = _search

    /** Where the one-tap connect is: 0 idle, 1 fetching the lists, 2 testing, 3 starting the tunnel, 4 connected. */
    private val _step = MutableStateFlow(0)
    val step: StateFlow<Int> = _step
    /** The fastest servers of the last search (name, ms), for the screen. */
    private val _best = MutableStateFlow<List<Pair<String, Long>>>(emptyList())
    val best: StateFlow<List<Pair<String, Long>>> = _best
    /** Which list answered and how many links it gave, for the screen. */
    private val _lists = MutableStateFlow<List<Pair<String, Int>>>(emptyList())
    val lists: StateFlow<List<Pair<String, Int>>> = _lists
    /** The server in use (its name or host) and since when. */
    private val _current = MutableStateFlow<Pair<String, Long>?>(null)
    val current: StateFlow<Pair<String, Long>?> = _current
    private var job: Job? = null
    private var process: Process? = null
    private var socksPort: Int = 0
    private val probeSeq = AtomicInteger(0)

    /** The local SOCKS port while connected. */
    fun socksPortNow(): Int? = (state.value as? State.Connected)?.let { socksPort.takeIf { p -> p > 0 } }

    fun init(ctx: Context) {
        if (::app.isInitialized) return
        app = ctx.applicationContext
    }

    private fun freePort(): Int = ServerSocket(0).use { it.localPort }

    /** Xray's proxy outbound pointed at hysteria's local SOCKS5 port. */
    private fun socksProxy(port: Int): JSONObject = JSONObject()
        .put("tag", "proxy")
        .put("protocol", "socks")
        .put("settings", JSONObject()
            .put("servers", JSONArray().put(JSONObject()
                .put("address", "127.0.0.1").put("port", port))))

    private fun configJson(c: Config, port: Int): String {
        val json = JSONObject()
            .put("server", c.server)
            .put("auth", c.password)
            // Exit when the link drops instead of sitting in a dead session: the alive-watch
            // turns that into a visible failure instead of a silent stall.
            .put("lazy", false)
            .put("socks5", JSONObject().put("listen", "127.0.0.1:$port"))
        if (c.sni.isNotBlank() || c.insecure || c.pin.isNotBlank()) {
            val tls = JSONObject()
            if (c.sni.isNotBlank()) tls.put("sni", c.sni)
            tls.put("insecure", c.insecure)
            if (c.pin.isNotBlank()) tls.put("pinSHA256", c.pin)
            json.put("tls", tls)
        }
        if (c.obfs.isNotBlank()) {
            json.put("obfs", JSONObject()
                .put("type", "salamander")
                .put("salamander", JSONObject().put("password", c.obfs)))
        }
        return json.toString()
    }

    private fun writeConfig(c: Config, port: Int, name: String = CONFIG_NAME): File =
        File(app.filesDir, name).also { it.writeText(configJson(c, port)) }

    /** Poll the SOCKS port until hysteria accepts (it prints nothing we can rely on). */
    private suspend fun awaitPort(port: Int, p: Process?, timeoutMs: Long = 20_000): Boolean {
        val until = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < until) {
            if (p != null && !p.isAlive) return false
            runCatching { Socket().use { it.connect(InetSocketAddress("127.0.0.1", port), 500) } }
                .onSuccess { return true }
            delay(300)
        }
        return false
    }

    private fun start(cfg: File): Process =
        ProcessBuilder(LocalEngines.command(app, "hysteria2", LIB) + listOf("client", "-c", cfg.absolutePath))
            .redirectErrorStream(true).start()

    private fun kill(p: Process?) {
        p ?: return
        runCatching { p.destroy() }
        runCatching { p.waitFor(800, java.util.concurrent.TimeUnit.MILLISECONDS) }
        if (p.isAlive) runCatching { p.destroyForcibly() }
    }

    // ── the public servers ──────────────────────────────────────────────────────────────────

    /** Straight first; when that fails and another tunnel is up, through its local SOCKS port. */
    private fun fetch(url: String): String? = fetchVia(url, null) ?: runCatching {
        val port = com.mlmvpn.scanner.utils.LocalPort.get(app)
        if (com.mlmvpn.scanner.MyVpnService.connectionPhaseFlow.value == com.mlmvpn.scanner.MyVpnService.Phase.CONNECTED)
            fetchVia(url, Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", port))) else null
    }.getOrNull()

    private fun fetchVia(url: String, proxy: Proxy?): String? = runCatching {
        (if (proxy != null) URL(url).openConnection(proxy) else URL(url).openConnection()).let { it as HttpURLConnection }.run {
            connectTimeout = 10_000; readTimeout = 20_000
            setRequestProperty("User-Agent", "Mozilla/5.0")
            try { if (responseCode == 200) inputStream.bufferedReader().use { it.readText() } else null } finally { disconnect() }
        }
    }.getOrNull()

    /** A hysteria2:// link as the binary's config; null for one it cannot run. */
    fun fromLink(raw: String): Config? {
        val c = Hy2Link.parse(raw) ?: return null
        if (c.uuid.isBlank() || c.address.isBlank()) return null
        val q = raw.substringAfter('?', "").substringBefore('#').split('&').mapNotNull { kv ->
            val i = kv.indexOf('=')
            if (i <= 0) null else kv.substring(0, i).lowercase() to runCatching { URLDecoder.decode(kv.substring(i + 1), "UTF-8") }.getOrDefault(kv.substring(i + 1))
        }.toMap()
        val insecure = (q["insecure"] ?: q["allowinsecure"] ?: q["skip-cert-verify"]).orEmpty().lowercase() in setOf("1", "true", "yes")
        val host = if (c.address.contains(':')) "[${c.address}]" else c.address
        val ports = c.hopPorts.ifBlank { c.port.toString() }
        val sni = c.sni.takeUnless { it.equals("off", true) || it.equals("none", true) }.orEmpty()
        return Config(
            server = "$host:$ports",
            password = c.uuid,
            sni = sni,
            obfs = if (c.obfs == "salamander") c.obfsPassword else "",
            insecure = insecure,
            pin = c.pinSha256,
            name = c.name.take(60),
        )
    }

    /** Every runnable public server, one per address+password, in the lists' order. */
    suspend fun publicServers(): List<Config> = withContext(Dispatchers.IO) {
        val seen = HashSet<String>()
        val out = ArrayList<Config>()
        var radikal = false
        var anon = false
        var openray = false
        val got = ArrayList<Pair<String, Int>>()
        for (url in POOLS) {
            // The jsDelivr copy is the same file: only when the primary did not answer.
            if (url.contains("jsdelivr") && url.contains("0xRadikal") && radikal) continue
            if (url.contains("4n0nymou3") && url.contains("jsdelivr") && anon) continue
            if (url.contains("OpenRay") && url.contains("jsdelivr") && openray) continue
            val label = url.substringAfter("://").substringBefore('/').removePrefix("cdn.").removePrefix("raw.") + " · " +
                url.substringAfter(".com/").substringAfter("/gh/").substringBefore('/').substringBefore('@')
            val text = fetch(url)
            if (text == null) {
                com.mlmvpn.scanner.engines.gst.GstLog.w(LOG, "list did not answer: $label")
                continue
            }
            if (url.contains("0xRadikal")) radikal = true
            if (url.contains("4n0nymou3")) anon = true
            if (url.contains("OpenRay")) openray = true
            var n = 0
            val fresh = ArrayList<Config>()
            for (line in text.lineSequence()) {
                val l = line.trim()
                if (!Hy2Link.isHy2(l)) continue
                val c = fromLink(l) ?: continue
                n++
                if (seen.add(c.server.lowercase() + "|" + c.password)) fresh.add(c)
            }
            // Shuffled within a list, the lists kept in order: the better list is tried first,
            // and two searches still do not test the same servers.
            out.addAll(fresh.shuffled())
            got.add(label to n)
            com.mlmvpn.scanner.engines.gst.GstLog.i(LOG, "list $label: $n links")
        }
        // What «کانفیگز» found on GitHub and Telegram and saw work, ahead of everything else.
        val hub = runCatching { com.mlmvpn.scanner.engines.configs.ConfigsHub.links(app, com.mlmvpn.scanner.engines.configs.ConfigsHub.Kind.HY2) }.getOrDefault(emptyList())
        val fromHub = hub.mapNotNull { fromLink(it) }.filter { seen.add(it.server.lowercase() + "|" + it.password) }
        if (fromHub.isNotEmpty()) {
            out.addAll(0, fromHub)
            got.add(0, tr("کانفیگز", "Configs") to fromHub.size)
        }
        _lists.value = got
        out
    }

    /** Why the last probes failed (hysteria's own last line, shortened), most common first. */
    private val failures = java.util.concurrent.ConcurrentHashMap<String, AtomicInteger>()

    private fun reasonOf(line: String): String {
        val l = line.lowercase()
        return when {
            "no recent network activity" in l || "timeout" in l -> "timeout"
            "auth" in l -> "auth"
            "certificate" in l || "x509" in l || "tls" in l -> "tls"
            "lookup" in l || "no such host" in l -> "dns"
            "refused" in l -> "refused"
            "unreachable" in l -> "unreachable"
            line.isBlank() -> "no-answer"
            else -> "other"
        }
    }

    /** One server with the real binary: milliseconds for a real request through it, or 0. */
    private suspend fun probe(c: Config, timeoutMs: Long = 9_000): Long = withContext(Dispatchers.IO) {
        val port = runCatching { freePort() }.getOrElse { return@withContext 0L }
        val file = writeConfig(c, port, "hysteria2-probe-${probeSeq.incrementAndGet()}.json")
        var p: Process? = null
        try {
            val proc = start(file)
            p = proc
            val last = java.util.concurrent.atomic.AtomicReference("")
            Thread { runCatching { proc.inputStream.bufferedReader().useLines { it.forEach { l -> if (l.isNotBlank()) last.set(l) } } } }.apply { isDaemon = true }.start()
            if (!awaitPort(port, p, 6_000)) {
                failures.getOrPut(reasonOf(last.get())) { AtomicInteger() }.incrementAndGet()
                return@withContext 0L
            }
            val t0 = System.currentTimeMillis()
            val ok = runCatching {
                val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", port))
                (URL(PROBE_URL).openConnection(proxy) as HttpURLConnection).run {
                    connectTimeout = timeoutMs.toInt(); readTimeout = timeoutMs.toInt()
                    instanceFollowRedirects = false
                    try { responseCode in 200..399 } finally { disconnect() }
                }
            }.getOrDefault(false)
            if (!ok) failures.getOrPut("no-data") { AtomicInteger() }.incrementAndGet()
            if (ok) (System.currentTimeMillis() - t0).coerceAtLeast(1) else 0L
        } catch (e: Exception) {
            0L
        } finally {
            kill(p)
            runCatching { file.delete() }
        }
    }

    /** Up to [MAX_TESTED] servers, [PARALLEL] at a time; the working ones, fastest first. */
    private suspend fun rank(list: List<Config>, remembered: Config?): List<Pair<Config, Long>> = coroutineScope {
        val head = listOfNotNull(remembered?.takeIf { it.server.isNotBlank() && it.password.isNotBlank() })
        val pick = (head + list.filter { r -> head.none { it.server == r.server && it.password == r.password } })
            .take(MAX_TESTED)
        val gate = Semaphore(PARALLEL)
        val tested = AtomicInteger(0)
        val working = AtomicInteger(0)
        var best = Long.MAX_VALUE
        _search.value = Search(found = list.size)
        pick.map { c ->
            async(Dispatchers.IO) {
                gate.withPermit {
                    val ms = probe(c)
                    val t = tested.incrementAndGet()
                    val w = if (ms > 0) working.incrementAndGet() else working.get()
                    synchronized(this@Hysteria2Engine) { if (ms in 1 until best) best = ms }
                    _search.value = Search(list.size, t, w, if (best == Long.MAX_VALUE) 0 else best)
                    _state.value = State.Connecting(tr(
                        "آزمودن سرورها: ${t} از ${pick.size} — ${w} سالم",
                        "Testing servers: $t of ${pick.size} — $w working",
                    ))
                    c to ms
                }
            }
        }.awaitAll().filter { it.second > 0 }.sortedBy { it.second }.also { r ->
            _best.value = r.take(6).map { (c, ms) -> c.name.ifBlank { c.server.substringBeforeLast(':') } to ms }
        }
    }

    /**
     * The one-tap connect: public servers -> real test -> the fastest that also comes up as a tunnel.
     */
    fun autoConnectAsync(ctx: Context, proxyMode: Boolean = false): Job {
        init(ctx)
        job?.cancel()
        stopProcess()
        return scope.launch {
            if (!LocalEngines.available(app, "hysteria2", LIB)) {
                _state.value = State.Failed(LocalEngines.MissingEngine("hysteria2", LIB).message ?: "")
                return@launch
            }
            _step.value = 1
            _current.value = null
            _best.value = emptyList()
            failures.clear()
            _state.value = State.Connecting(tr("گرفتن فهرست سرورهای رایگان هیستریا ۲…", "Fetching the free Hysteria 2 servers…"))
            val list = publicServers()
            if (list.isEmpty()) {
                _state.value = State.Failed(tr(
                    "فهرست‌های عمومی جواب ندادند؛ چند دقیقهٔ دیگر دوباره بزنید یا روش دیگری را امتحان کنید.",
                    "The public lists did not answer; try again in a few minutes or use another method.",
                ))
                _step.value = 0
                return@launch
            }
            _step.value = 2
            val ranked = rank(list, loadPrefs(app))
            val why = failures.entries.sortedByDescending { it.value.get() }.joinToString { "${it.key}×${it.value.get()}" }
            com.mlmvpn.scanner.engines.gst.GstLog.i(LOG, "tested ${_search.value.tested} of ${list.size}: ${ranked.size} working" + (if (why.isNotBlank()) "; failures: $why" else ""))
            if (ranked.isEmpty()) {
                val top = failures.entries.maxByOrNull { it.value.get() }?.key
                _state.value = State.Failed(tr(
                    "هیچ‌کدام از ${list.size} سرور عمومی روی این اینترنت جواب نداد." +
                        (if (top == "timeout") " بیشترشان اصلاً جوابی ندادند: یعنی UDP/QUIC به خارج روی این اینترنت بسته یا بسیار محدود است؛ روی شبکهٔ دیگر (وای‌فای/سیم‌کارت دیگر) امتحان کنید یا روش دیگری بزنید." else ""),
                    "None of the ${list.size} public servers answered on this connection." +
                        (if (top == "timeout") " Most never answered at all: UDP/QUIC abroad looks blocked or heavily limited on this line; try another network or another method." else ""),
                ))
                _step.value = 0
                return@launch
            }
            _step.value = 3
            for ((c, ms) in ranked.take(4)) {
                val where = c.name.ifBlank { c.server.substringBeforeLast(':') }
                com.mlmvpn.scanner.engines.gst.GstLog.i(LOG, "starting the tunnel via $where (${ms}ms)")
                val p = bringUp(c, proxyMode)
                if (p == null) {
                    com.mlmvpn.scanner.engines.gst.GstLog.w(LOG, "$where: tunnel did not come up; last output: ${_output.value.take(160)}")
                    continue
                }
                savePrefs(app, c)
                _current.value = where to System.currentTimeMillis()
                _step.value = 4
                com.mlmvpn.scanner.engines.gst.GstLog.i(LOG, "connected via $where")
                _state.value = State.Connected(tr("وصل به $where (${ms}ms)", "Connected to $where (${ms}ms)"))
                watch(p)
                return@launch
            }
            _step.value = 0
            _state.value = State.Failed(_output.value.ifBlank { tr("تونل بالا نیامد.", "The tunnel did not come up.") })
        }.also { job = it }
    }

    /** Start [c] for real and wire Xray to it; the running process, or null. */
    private suspend fun bringUp(c: Config, proxyMode: Boolean): Process? {
        stopProcess()
        _state.value = State.Connecting(tr("در حال بالا آوردن هیستریا ۲…", "Starting Hysteria 2…"))
        socksPort = freePort()
        val cfg = writeConfig(c, socksPort)
        val p = runCatching { start(cfg) }.getOrElse {
            _output.value = it.message ?: "exec failed"
            return null
        }
        process = p
        // Drain the output or the pipe fills and hysteria blocks.
        Thread {
            runCatching {
                p.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line -> if (line.isNotBlank()) _output.value = line.take(200) }
                }
            }
        }.apply { isDaemon = true }.start()
        if (!awaitPort(socksPort, p)) {
            stopProcess()
            return null
        }
        _state.value = State.Connecting(tr("وصل کردن تونل…", "Wiring the tunnel…"))
        val config = MmaXray.wrap(app, "MMA · Hysteria 2", socksProxy(socksPort), dohThroughProxy = true)
        if (MmaXray.launch(app, config, NODE_ID, proxyMode, timeoutMs = 40_000) &&
            MmaXray.probe(app, timeoutMs = 25_000)
        ) return p
        MmaXray.stop(app, NODE_ID)
        stopProcess()
        return null
    }

    /** Watch hysteria itself: if it dies, the SOCKS port dies too. */
    private suspend fun watch(p: Process) = coroutineScope {
        var gone = 0
        while (isActive) {
            delay(5_000)
            // Three checks in a row: the service's own reconnect (network change) leaves the
            // node id empty for a few seconds and must not take the binary down with it.
            gone = if (MmaXray.isOurs(NODE_ID)) 0 else gone + 1
            if (gone >= 3) {
                // The tunnel was ended from outside (notification, tile, another engine): the
                // binary must not keep running on its own.
                stopProcess()
                _current.value = null
                _step.value = 0
                if (_state.value is State.Connected) _state.value = State.Idle
                return@coroutineScope
            }
            if (!p.isAlive) {
                _step.value = 0
                _current.value = null
                MmaXray.stop(app, NODE_ID)
                _state.value = State.Failed(_output.value.ifBlank { tr("هیستریا قطع شد.", "Hysteria exited.") })
                return@coroutineScope
            }
        }
    }

    fun disconnectAsync(ctx: Context) {
        init(ctx)
        job?.cancel()
        stopProcess()
        MmaXray.stop(app, NODE_ID)
        _step.value = 0
        _current.value = null
        _state.value = State.Idle
    }

    private fun stopProcess() {
        kill(process)
        process = null
        // The config file carries the server's password -- do not leave it on disk after a session.
        if (::app.isInitialized) runCatching { File(app.filesDir, CONFIG_NAME).delete() }
    }

    fun isOurs(): Boolean = MmaXray.isOurs(NODE_ID)
}
