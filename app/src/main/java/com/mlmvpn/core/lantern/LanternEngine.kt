package com.mlmvpn.core.lantern

import com.mlmvpn.scanner.utils.killHard
import com.mlmvpn.scanner.utils.waitUpTo
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.SystemClock
import android.util.Log
import com.mlmvpn.core.tunnel.ConnectionLog
import com.mlmvpn.scanner.local.LocalEngines
import com.mlmvpn.scanner.utils.tr
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URL
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

/**
 * «لنترن» on Android: Lantern 10's own client backend -- getlantern/radiance built with the `novpn`
 * tag and a `main` of ours (docs/LANTERN-BUILD.md) -- exec'd from nativeLibraryDir as
 * `liblantern.so` and driven as a local SOCKS5/HTTP proxy on [SOCKS_PORT]. The desktop's
 * lantern-manager.js, ported: the same command line, the same stdout contract, the same budgets.
 * The TUN is the VPN service's, reached through tun2proxy (TunnelVpnService.startLanternTunnel).
 *
 * Two things make it behave like Lantern's own phone app, which is what users compare it with:
 *
 *  - THE SERVER LIST IS KEPT. The core stores its last config in `v10/config.json` and connects from
 *    it at once (desktop: 0.67 s from launch to listening) while the refresh runs behind it.
 *  - THE FIRST LIST CAN RIDE ANOTHER ENGINE. Where Lantern's config service cannot be reached
 *    directly, only the control plane is sent through a WARP leg of the app's own
 *    ([com.mlmvpn.core.warp.WarpVia]) with `via HOST:PORT` on the core's stdin; Lantern's servers
 *    are always dialled directly.
 *
 * From 1.5.0 the core is the Lantern SIDECAR (CHAKCAAD/AETHONE native/lanternbridge, AGPL-3.0: the
 * same radiance backend with a `main` that serves a loopback mixed SOCKS5/HTTP port and a JSON control
 * socket), for arm64 and armv7, Android 10+. It is 80 MB, so no APK carries it: «آپدیت» downloads it
 * from MMA's signed store on demand (store package `lantern`). [LanternProcess] speaks both that
 * sidecar's interface and the older `[lantern]` stdout contract.
 */
object LanternEngine {

    private const val TAG = "Lantern"
    const val STORE_ID = "lantern"
    const val LIB = "liblantern.so"

    /** The desktop's ports, continuing the fronts' block (Tor 20820, Psiphon 20830). Both answer SOCKS5 and HTTP. */
    const val SOCKS_PORT = 20840
    const val HTTP_PORT = 20841

    fun supported(): Boolean = Build.SUPPORTED_ABIS.any { it == "arm64-v8a" || it == "armeabi-v7a" } &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    /**
     * Whether the running core takes `via HOST:PORT` for its first list. The sidecar does not: it
     * fetches its list itself, so a connect simply waits for it rather than starting a WARP helper.
     */
    @Volatile var supportsVia: Boolean = false
        internal set

    /** The store package (download size, version) for the page's «دانلود هسته» card; null when unknown. */
    fun storePackage(ctx: Context) = com.mlmvpn.scanner.local.CoreStore.known(ctx.applicationContext, STORE_ID)

    fun available(ctx: Context): Boolean = supported() && LocalEngines.available(ctx.applicationContext, STORE_ID, LIB)

    fun dataDir(ctx: Context): File = File(ctx.applicationContext.filesDir, "lantern/v10")

    private fun configFile(dir: File) = File(dir, "config.json")
    private fun identityFile(ctx: Context) = File(dataDir(ctx), "mlm-direct.json")

    // ── what the page shows ─────────────────────────────────────────────────────────────────────

    data class Live(
        val running: Boolean = false,
        /** idle | starting | fetching | testing | up */
        val stage: String = "idle",
        val detail: String = "",
        /** How many servers the list in use holds. */
        val servers: Int = 0,
        /** This start connected from the list a previous one kept. */
        val cached: Boolean = false,
        /** A cold start still waiting for its first list. */
        val awaitingList: Boolean = false,
        /** The engine carrying the control plane for the first list, while one does. */
        val via: String? = null,
        /** The core's auto-select group picked a server that carried its test. */
        val proxyOk: Boolean = false,
        /** The core reported that every server on its list failed; it refetches by itself. */
        val exhausted: Boolean = false,
        val exitCity: String = "",
        val exitCountry: String = "",
        val exitCode: String = "",
        val error: String? = null,
        val log: List<String> = emptyList(),
    ) {
        val connected: Boolean get() = stage == "up"
    }

    private val _live = MutableStateFlow(Live())
    val live: StateFlow<Live> get() = _live

    private const val MAX_LOG = 80

    /** One line of the connection's story, in the user's language, for the page and the connection log. */
    fun record(line: String) {
        _live.update { it.copy(log = (it.log + line).takeLast(MAX_LOG)) }
        ConnectionLog.record("Lantern: $line")
    }

    fun beginSession(kept: Int) {
        _live.value = Live(running = true, stage = "starting", detail = tr("راه‌اندازی هسته", "Starting the core"), servers = kept, cached = kept > 0)
    }

    fun setStage(stage: String, detail: String, awaitingList: Boolean? = null) =
        _live.update { it.copy(stage = stage, detail = detail, awaitingList = awaitingList ?: it.awaitingList) }

    fun setVia(label: String?) = _live.update { it.copy(via = label) }

    fun setUp() = _live.update { it.copy(stage = "up", detail = "", error = null, awaitingList = false) }

    fun setError(message: String) = _live.update { it.copy(error = message) }

    fun endSession() = _live.update { it.copy(running = false, stage = "idle", detail = "", awaitingList = false, via = null) }

    /** Persian names of the countries the config service reports, so the page is not half English. */
    private val COUNTRY_FA = mapOf(
        "Germany" to "آلمان", "Netherlands" to "هلند", "United States" to "آمریکا", "USA" to "آمریکا",
        "France" to "فرانسه", "United Kingdom" to "انگلیس", "Canada" to "کانادا", "Sweden" to "سوئد", "Finland" to "فنلاند",
        "Singapore" to "سنگاپور", "Japan" to "ژاپن", "Ireland" to "ایرلند", "Poland" to "لهستان",
        "Switzerland" to "سوئیس", "Austria" to "اتریش", "Spain" to "اسپانیا", "Italy" to "ایتالیا",
        "Belgium" to "بلژیک", "Norway" to "نروژ", "Denmark" to "دانمارک", "India" to "هند",
        "Australia" to "استرالیا", "Brazil" to "برزیل", "Romania" to "رومانی", "Turkey" to "ترکیه",
        "Hong Kong" to "هنگ‌کنگ", "South Korea" to "کرهٔ جنوبی", "Mexico" to "مکزیک",
        "United Arab Emirates" to "امارات", "Chile" to "شیلی", "South Africa" to "آفریقای جنوبی",
        "Indonesia" to "اندونزی", "Malaysia" to "مالزی", "Taiwan" to "تایوان", "Czechia" to "چک",
        "Portugal" to "پرتغال", "Hungary" to "مجارستان", "Bulgaria" to "بلغارستان", "Lithuania" to "لیتوانی",
        "Latvia" to "لتونی", "Estonia" to "استونی", "Serbia" to "صربستان", "Armenia" to "ارمنستان",
        "Georgia" to "گرجستان", "Kazakhstan" to "قزاقستان", "Argentina" to "آرژانتین", "Colombia" to "کلمبیا",
    )

    /** "City — Country", in the user's language; empty while the core has not said. */
    fun exitLabel(l: Live = _live.value): String {
        if (l.exitCountry.isBlank() && l.exitCity.isBlank()) return ""
        val country = tr(COUNTRY_FA[l.exitCountry] ?: l.exitCountry.ifBlank { l.exitCode }, l.exitCountry.ifBlank { l.exitCode })
        return if (l.exitCity.isNotBlank()) "${l.exitCity} — $country" else country
    }

    // ── the tile's core ─────────────────────────────────────────────────────────────────────────

    @Volatile private var core: LanternProcess? = null

    /** Called off the main thread when the tile's core ends without being asked to. */
    @Volatile var onUnexpectedExit: ((Int) -> Unit)? = null

    val isAlive: Boolean get() = core?.isAlive == true

    data class Identity(val ip: String, val loc: String, val at: Long)

    /**
     * Starts the tile's core on [SOCKS_PORT]. [via]: a local SOCKS port to carry the control plane
     * from the start; [ident]: this phone's own address (and, through [via], its country), so the
     * config service places it where it is rather than where a helper comes out; [dns]: the
     * network's resolvers -- the core is pure Go and Android has no resolv.conf.
     */
    @Synchronized
    fun start(ctx: Context, smart: Boolean, via: Int?, ident: Identity?, dns: List<String>) {
        core?.stop()
        val p = LanternProcess(SOCKS_PORT, HTTP_PORT, dataDir(ctx), onEvent = ::onEvent, onExit = { code ->
            _live.update { it.copy(running = false) }
            onUnexpectedExit?.invoke(code)
        })
        core = p
        p.start(ctx, smart, via, ident, dns)
        _live.update { it.copy(running = true, error = null) }
    }

    /** One command on the core's stdin: `via HOST:PORT`, `via direct` or `fetch`. */
    fun command(line: String) { core?.command(line) }

    /** The core down: its stdin closed (it exits by itself), then made sure of. */
    @Synchronized
    fun stop() {
        core?.stop()
        core = null
        endSession()
    }

    /** Waits until the tile's core says it is listening; false on [timeoutMs], on a stop, or when it ends. */
    fun awaitListening(timeoutMs: Long, cancelled: () -> Boolean): Boolean =
        core?.awaitListening(timeoutMs, cancelled) ?: false

    fun carriesWarm(budgetMs: Long, cancelled: () -> Boolean): Boolean = carriesWarm(SOCKS_PORT, budgetMs) { cancelled() || !isAlive }

    /** The stdout contract (cmd/lanternproxy/main.go), as the tile's page and log tell it. */
    private fun onEvent(ev: String) {
        when {
            ev.startsWith("config ") -> {
                val c = Regex("^config (cached|fetched) servers=(\\d+)").find(ev) ?: return
                val n = c.groupValues[2].toIntOrNull() ?: 0
                val fresh = c.groupValues[1] == "fetched"
                val first = _live.value.awaitingList
                _live.update { it.copy(servers = n, exhausted = if (fresh) false else it.exhausted, awaitingList = if (fresh) false else it.awaitingList) }
                if (fresh && first) record(tr("فهرست لنترن رسید: ${fa(n)} سرور — برای دفعه‌های بعد ذخیره شد", "Lantern's list arrived: $n servers -- kept for next time"))
                else if (fresh) record(tr("فهرست سرورها به‌روز شد: ${fa(n)} سرور", "The server list was refreshed: $n servers"))
            }
            ev.startsWith("proxy ok") -> {
                if (!_live.value.proxyOk) record(tr("هسته یک سرور سالم انتخاب کرد", "The core picked a working server"))
                _live.update { it.copy(proxyOk = true, exhausted = false) }
            }
            ev.startsWith("exit ") -> {
                val parts = ev.removePrefix("exit ").split('|')
                _live.update {
                    it.copy(exitCity = parts.getOrNull(0)?.trim().orEmpty(), exitCountry = parts.getOrNull(1)?.trim().orEmpty(),
                        exitCode = parts.getOrNull(2)?.trim()?.uppercase(Locale.US).orEmpty())
                }
                record(tr("خروج از ${exitLabel()}", "Exit: ${exitLabel()}"))
            }
            ev.startsWith("exhausted") -> {
                _live.update { it.copy(exhausted = true, proxyOk = false) }
                record(tr("هیچ‌کدام از سرورهای فهرست جواب ندادند — هسته خودش فهرست تازه می‌گیرد",
                    "None of the listed servers answered -- the core fetches a new list by itself"))
            }
            ev.startsWith("error ") -> record(tr("خطای هسته: ", "Core error: ") + ev.removePrefix("error ").take(200))
        }
    }

    // ── the kept list ───────────────────────────────────────────────────────────────────────────

    /** Every server in the kept config of [dir]: outbounds and endpoints that name a remote address. */
    fun cachedServerCount(dir: File): Int = runCatching {
        val o = findOptions(JSONObject(configFile(dir).readText()), 0) ?: return 0
        var n = 0
        for (key in listOf("outbounds", "endpoints")) {
            val a = o.optJSONArray(key) ?: continue
            for (i in 0 until a.length()) {
                val x = a.optJSONObject(i) ?: continue
                if (x.optString("tag").isBlank()) continue
                val peers = x.optJSONArray("peers")
                val hasPeer = peers != null && (0 until peers.length()).any { peers.optJSONObject(it)?.optString("address")?.isNotBlank() == true }
                if (x.optString("server").isNotBlank() || hasPeer) n++
            }
        }
        n
    }.getOrDefault(0)

    fun cachedServerCount(ctx: Context): Int = cachedServerCount(dataDir(ctx))

    /**
     * sing-box's options inside the kept config: on top for the older core, one or two objects down
     * for radiance (its config wraps the server's reply), so look a few levels deep.
     */
    private fun findOptions(o: JSONObject, depth: Int): JSONObject? {
        o.optJSONObject("options")?.let { if (it.has("outbounds") || it.has("endpoints")) return it }
        if (o.has("outbounds") && depth > 0) return o
        if (depth >= 3) return null
        for (k in o.keys()) o.optJSONObject(k)?.let { c -> findOptions(c, depth + 1)?.let { return it } }
        return null
    }

    /** When the kept list was written, or 0. */
    fun keptAt(ctx: Context): Long = configFile(dataDir(ctx)).takeIf { it.exists() }?.lastModified() ?: 0L

    /** The files that make a profile: the kept list, the account it was assigned to, and the device id. */
    internal val PROFILE_FILES = listOf("config.json", "config_raw.json", "servers.json", "settings.json", ".lanternsecrets/.deviceid")

    /**
     * The profile ([PROFILE_FILES]) copied from [from] when [to] has no list of its own: a core in a
     * folder of its own (Scout's, MAE's) starts from the tile's kept list instead of fetching one.
     */
    fun seedProfile(from: File, to: File) {
        if (File(to, "config.json").exists() || !File(from, "config.json").exists()) return
        for (name in PROFILE_FILES) {
            val src = File(from, name)
            if (!src.isFile) continue
            runCatching { File(to, name).apply { parentFile?.mkdirs() }.let { src.copyTo(it, overwrite = true) } }
        }
    }

    /**
     * «فهرست سرور تازه»: forget the kept list and the account it was assigned to, so the next start
     * asks for a new one. The device id stays; the free tier assigns servers per account, so a new
     * account is the closest thing to a new draw. sing-box's cache is not about servers and stays.
     */
    fun rotate(ctx: Context): Int {
        var removed = 0
        for (f in listOf("config.json", "config_raw.json", "servers.json", "settings.json",
            "config.invalid.json", "servers.invalid.json", "settings.invalid.json", "aethone_locations.json")) {
            if (File(dataDir(ctx), f).delete()) removed++
        }
        return removed
    }

    // ── this phone, seen without any tunnel ─────────────────────────────────────────────────────

    fun readIdentity(ctx: Context): Identity? = runCatching {
        val o = JSONObject(identityFile(ctx).readText())
        Identity(o.getString("ip"), o.optString("loc"), o.optLong("at"))
    }.getOrNull()

    fun saveIdentity(ctx: Context, v: Identity) {
        runCatching {
            dataDir(ctx).mkdirs()
            identityFile(ctx).writeText(JSONObject().put("ip", v.ip).put("loc", v.loc).put("at", v.at).toString())
        }
    }

    /**
     * This phone's public address and country, asked over its own network: the app's own sockets
     * never enter its VPN, so what Cloudflare reports is the address Lantern's servers will see.
     * `www.cloudflare.com/cdn-cgi/trace` answers Iranian addresses and carries `ip=` and `loc=`.
     */
    fun directIdentity(timeoutMs: Int = 4_000): Identity? = runCatching {
        val c = URL("https://www.cloudflare.com/cdn-cgi/trace").openConnection(Proxy.NO_PROXY) as HttpURLConnection
        c.connectTimeout = timeoutMs
        c.readTimeout = timeoutMs
        c.setRequestProperty("User-Agent", "Mozilla/5.0")
        try {
            val body = c.inputStream.bufferedReader().use { it.readText().take(4096) }
            fun field(k: String) = body.lineSequence().firstOrNull { it.startsWith("$k=") }?.substringAfter('=')?.trim()
            val ip = field("ip")?.takeIf { it.isNotBlank() } ?: return null
            Identity(ip, field("loc").orEmpty().uppercase(Locale.US), System.currentTimeMillis())
        } finally {
            c.disconnect()
        }
    }.getOrNull()

    /**
     * The resolvers of the network the phone is really on -- never a VPN's, which is what the active
     * network is while a tunnel is up. Link-local IPv6 resolvers need a zone Go cannot be given, so
     * they are left out; with nothing at all, two public ones, since a core with no resolver at all
     * asks 127.0.0.1:53 and every name fails.
     */
    fun systemDns(ctx: Context): List<String> {
        val cm = ctx.applicationContext.getSystemService(ConnectivityManager::class.java) ?: return FALLBACK_DNS
        val nets = runCatching {
            @Suppress("DEPRECATION")
            val all = cm.allNetworks.toList()
            (listOfNotNull(cm.activeNetwork) + all).distinct().filter { n ->
                val caps = cm.getNetworkCapabilities(n) ?: return@filter false
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }
        }.getOrDefault(emptyList())
        val out = LinkedHashSet<String>()
        for (n in nets) {
            val lp = runCatching { cm.getLinkProperties(n) }.getOrNull() ?: continue
            for (a in lp.dnsServers) {
                when (a) {
                    is Inet4Address -> a.hostAddress?.let { out += it }
                    is Inet6Address -> if (!a.isLinkLocalAddress && a.scopeId == 0) a.hostAddress?.substringBefore('%')?.let { out += "[$it]:53" }
                }
            }
            if (out.isNotEmpty()) break
        }
        return out.toList().ifEmpty { FALLBACK_DNS }
    }

    private val FALLBACK_DNS = listOf("8.8.8.8", "1.1.1.1")

    // ── the data-path probe ─────────────────────────────────────────────────────────────────────

    /**
     * TWO hosts, both DNS-poisoned in Iran, and they must be different: resolved locally each is a
     * sinkhole, so a completed handshake proves the name travelled to the exit and the exit carried
     * it; and a core may cache a working route per domain, so a second pass on the same host would
     * say nothing about anything else.
     */
    private val PROBE_HOSTS = listOf("www.youtube.com", "www.instagram.com")

    /** How fast the SECOND host must answer: comfortably inside a browser's patience. */
    private const val WARM_MS = 9_000L

    /** Is the core on [port] carrying now -- for anything, not just one lucky host? The desktop's carriesWarm. */
    fun carriesWarm(port: Int, budgetMs: Long, cancelled: () -> Boolean): Boolean {
        val deadline = SystemClock.elapsedRealtime() + budgetMs
        while (SystemClock.elapsedRealtime() < deadline) {
            if (cancelled()) return false
            val left = deadline - SystemClock.elapsedRealtime()
            if (!carriesStream(port, PROBE_HOSTS[0], minOf(left, 20_000L), cancelled)) continue
            if (cancelled()) return false
            val second = minOf(WARM_MS, maxOf(2_000L, deadline - SystemClock.elapsedRealtime()))
            if (carriesStream(port, PROBE_HOSTS[1], second, cancelled)) return true
        }
        return false
    }

    /**
     * A FULL TLS HANDSHAKE through the SOCKS port, not a SOCKS reply: a SOCKS server may answer
     * "success" before it has dialled anything, so only the far server's half proves the path.
     */
    fun carriesStream(port: Int, host: String, timeoutMs: Long, cancelled: () -> Boolean = { false }): Boolean {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            if (cancelled()) return false
            if (handshake(port, host, (deadline - SystemClock.elapsedRealtime()).coerceIn(1_000L, 12_000L).toInt())) return true
            if (SystemClock.elapsedRealtime() + 1_500 >= deadline) break
            try {
                Thread.sleep(1_500)
            } catch (e: InterruptedException) {
                // the tile is stopping: no answer, not a crash (1.2.42 #2006, #2013)
                Thread.currentThread().interrupt()
                return false
            }
        }
        return false
    }

    /** The tile's port, for the service's periodic check. */
    fun carriesStream(host: String, timeoutMs: Long): Boolean = carriesStream(SOCKS_PORT, host, timeoutMs)

    private val trustAll = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
        override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
    }
    /** Reachability is being tested, not the certificate chain. */
    private val tls by lazy { SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustAll), SecureRandom()) }.socketFactory }

    private fun handshake(port: Int, host: String, timeoutMs: Int): Boolean = try {
        Socket(Proxy.NO_PROXY).use { s ->
            s.connect(InetSocketAddress("127.0.0.1", port), 3_000)
            s.soTimeout = timeoutMs
            val o = s.getOutputStream()
            val i = s.getInputStream()
            o.write(byteArrayOf(5, 1, 0)); o.flush()
            if (i.read() != 5 || i.read() != 0) return false
            val h = host.toByteArray(Charsets.US_ASCII)
            o.write(byteArrayOf(5, 1, 0, 3, h.size.toByte()) + h + byteArrayOf(0x01, 0xBB.toByte())); o.flush()
            if (i.read() != 5 || i.read() != 0) return false
            i.read()
            val skip = when (i.read()) { 1 -> 4; 4 -> 16; 3 -> i.read(); else -> return false }
            repeat(skip + 2) { if (i.read() < 0) return false }
            (tls.createSocket(s, host, 443, true) as SSLSocket).use { t ->
                t.sslParameters = t.sslParameters.apply { serverNames = listOf(SNIHostName(host)) }
                t.startHandshake()
                true
            }
        }
    } catch (_: Exception) {
        false
    }

    /** "None of the N servers answered" -- as the core's own fact, not a guess. Null unless it said so. */
    fun blockedMessage(): String? {
        val l = _live.value
        if (!l.exhausted || l.connected) return null
        return tr("هیچ‌کدام از ${fa(l.servers)} سرور فهرست فعلی لنترن از اینترنت شما جواب نداد. هسته خودش فهرست تازه می‌گیرد؛ «فهرست سرور تازه» را هم می‌توانید بزنید تا فهرست از نو گرفته شود. اگر آن هم نشد، فعلاً یکی از موتورهای دیگر را امتحان کنید.",
            "None of the ${l.servers} servers on Lantern's current list answered from your internet. The core fetches a new list by itself; you can also tap «Fresh server list» to get one now. If that does not help either, try another engine for now.")
    }

    internal fun fa(n: Int): String = tr(n.toString().map { c -> if (c in '0'..'9') '۰' + (c - '0') else c }.joinToString(""), n.toString())
}

/**
 * One running Lantern core: its own ports, its own data folder, read into [onEvent] -- the tile's
 * ([LanternEngine]) or Scout's.
 *
 * Two interfaces are understood, so either build of `liblantern.so` works:
 *
 *  - THE SIDECAR (the store's core, from 1.5.0): `--data-dir --log-dir --socks-address
 *    --control-socket --control-token --locale --autoconnect`. It logs `LANTERN_CONTROL_PORT=N`, then
 *    `LANTERN_STATE=connecting|connected|failed`; the mixed SOCKS5/HTTP port opens only once connected.
 *    The exit location and the server count come from its control socket (`GET /servers`), one JSON
 *    line each way with a per-process token. SIGTERM shuts it down cleanly.
 *  - THE OLD CONTRACT (`cmd/lanternproxy`): `[lantern] …` lines on stdout, commands on stdin.
 *
 * The events handed on are the old contract's words either way (`listening`, `proxy ok`,
 * `config fetched servers=N`, `exit City|Country|CC`, `error …`), so the pages need not know which.
 */
class LanternProcess(
    val socksPort: Int,
    val httpPort: Int,
    val dir: File,
    /** A contract line, without its `[lantern] ` prefix. */
    private val onEvent: (String) -> Unit = {},
    /** The core ended without being asked to. */
    private val onExit: (Int) -> Unit = {},
) {
    @Volatile private var proc: Process? = null
    @Volatile private var stdin: OutputStream? = null
    @Volatile private var stopping = false
    @Volatile private var controlPort = 0
    @Volatile private var controlToken = ""
    /** The core speaks the old stdout contract (and takes stdin commands). */
    @Volatile var legacy = false
        private set
    @Volatile var listening = false
        private set

    val isAlive: Boolean
        get() = proc?.let { p -> runCatching { p.exitValue(); false }.getOrDefault(true) } ?: false

    private fun pidFile() = File(dir, "core.pid")

    /** A core a killed app left behind still holds the port and the data folder: ended first. */
    private fun endOrphan() {
        val pid = runCatching { pidFile().readText().trim().toInt() }.getOrNull() ?: return
        pidFile().delete()
        val cmdline = runCatching { File("/proc/$pid/cmdline").readText() }.getOrNull() ?: return
        if (cmdline.contains(LanternEngine.LIB)) {
            Log.i(TAG, "ending a core left running (pid $pid)")
            runCatching { android.os.Process.sendSignal(pid, 15) }
            Thread.sleep(800)
            runCatching { android.os.Process.killProcess(pid) }
        }
    }

    private fun pidOf(p: Process): Int? = runCatching {
        val f = p.javaClass.getDeclaredField("pid")
        f.isAccessible = true
        f.getInt(p)
    }.getOrNull()

    private fun locale(ident: LanternEngine.Identity?): String {
        val sys = Locale.getDefault()
        return when {
            ident?.loc == "IR" || sys.language == "fa" -> "fa-IR"
            sys.country.isNotBlank() -> "${sys.language}-${sys.country}"
            else -> sys.language.ifBlank { "en" }
        }
    }

    fun start(ctx: Context, smart: Boolean, via: Int?, ident: LanternEngine.Identity?, dns: List<String>) {
        val app = ctx.applicationContext
        dir.mkdirs()
        endOrphan()
        val tmp = File(app.cacheDir, "lantern-tmp").apply { mkdirs() }
        val logs = File(dir, "logs").apply { mkdirs() }
        val token = ByteArray(24).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        controlToken = token
        controlPort = 0
        val args = listOf(
            "--data-dir", dir.absolutePath,
            "--log-dir", logs.absolutePath,
            "--socks-address", "127.0.0.1:$socksPort",
            // An ephemeral loopback port, reported back as LANTERN_CONTROL_PORT; the token guards it.
            "--control-socket", "127.0.0.1:0",
            "--control-token", token,
            "--locale", locale(ident),
            "--autoconnect",
            "--connect-timeout", "240",
        )
        val pb = ProcessBuilder(LocalEngines.command(app, LanternEngine.STORE_ID, LanternEngine.LIB) + args)
            .directory(dir)
            .redirectErrorStream(true)
        pb.environment().apply {
            // Go's os.TempDir() is /tmp without it, which an app cannot write.
            put("TMPDIR", tmp.absolutePath)
            put("HOME", dir.absolutePath)
        }
        val p = pb.start()
        stopping = false
        listening = false
        legacy = false
        proc = p
        stdin = p.outputStream
        pidOf(p)?.let { runCatching { pidFile().writeText(it.toString()) } }
        Log.i(TAG, "started on $socksPort (${locale(ident)})")
        Thread({ read(p) }, "lantern-$socksPort").apply { isDaemon = true }.start()
    }

    /** One command on stdin: `via HOST:PORT`, `via direct` or `fetch`. Only the old core takes them. */
    @Synchronized
    fun command(line: String) {
        if (!legacy) return
        val out = stdin ?: return
        runCatching { out.write((line + "\n").toByteArray(Charsets.UTF_8)); out.flush() }
            .onFailure { Log.w(TAG, "command '$line' failed: ${it.message}") }
    }

    @Synchronized
    fun stop() {
        val p = proc ?: return
        stopping = true
        proc = null
        runCatching { stdin?.close() }
        stdin = null
        // SIGTERM: the sidecar shuts radiance down cleanly; the old core also exits on stdin's end.
        p.destroy()
        val gone = runCatching { p.waitUpTo(3000, TimeUnit.MILLISECONDS) }.getOrDefault(false)
        if (!gone) {
            Log.i(TAG, "core on $socksPort still running 3 s after SIGTERM; killing it")
            runCatching { p.killHard() }
            // The next core takes the same ports and the same data folder: not while this one runs.
            if (!runCatching { p.waitUpTo(1500, TimeUnit.MILLISECONDS) }.getOrDefault(false)) {
                Log.w(TAG, "core on $socksPort still running after it was killed")
            }
        }
        pidFile().delete()
        controlPort = 0
    }

    fun awaitListening(timeoutMs: Long, cancelled: () -> Boolean): Boolean {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            if (listening) return true
            if (cancelled() || !isAlive) return false
            Thread.sleep(200)
        }
        return listening
    }

    /** One request on the sidecar's control socket; the reply's JSON, or null. Blocking. */
    fun control(method: String, path: String, body: JSONObject? = null, timeoutMs: Int = 15_000): JSONObject? {
        val port = controlPort
        if (port <= 0 || !isAlive) return null
        return runCatching {
            Socket(Proxy.NO_PROXY).use { s ->
                s.connect(InetSocketAddress("127.0.0.1", port), 3_000)
                s.soTimeout = timeoutMs
                val req = JSONObject().put("token", controlToken).put("method", method).put("path", path)
                if (body != null) req.put("body", body)
                s.getOutputStream().apply { write((req.toString() + "\n").toByteArray(Charsets.UTF_8)); flush() }
                BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8)).readLine()?.let { JSONObject(it) }
            }
        }.onFailure { Log.d(TAG, "control $path: ${it.message}") }.getOrNull()
    }

    /** What the sidecar says about its servers, as the old contract's `config` and `exit` lines. */
    private fun reportServers() {
        val data = control("GET", "/servers")?.optJSONObject("data") ?: return
        val servers = data.optJSONArray("servers") ?: return
        runCatching { onEvent("config fetched servers=${servers.length()}") }
        val tag = data.optString("current").ifBlank { data.optString("selected") }
        val chosen = (0 until servers.length()).mapNotNull { servers.optJSONObject(it) }.firstOrNull { it.optString("tag") == tag }
            ?: return
        val city = chosen.optString("city")
        val country = chosen.optString("country")
        val code = chosen.optString("country_code")
        if (city.isNotBlank() || country.isNotBlank() || code.isNotBlank()) {
            runCatching { onEvent("exit $city|$country|$code") }
        }
    }

    private fun read(p: Process) {
        try {
            BufferedReader(InputStreamReader(p.inputStream, Charsets.UTF_8)).use { r ->
                while (true) {
                    val line = r.readLine()?.trim() ?: break
                    val m = CONTRACT.find(line)
                    if (m != null) {
                        legacy = true
                        LanternEngine.supportsVia = true
                        val ev = m.groupValues[1]
                        Log.i(TAG, "[$socksPort] $ev")
                        if (ev.startsWith("listening")) listening = true
                        runCatching { onEvent(ev) }
                        continue
                    }
                    CONTROL_PORT.find(line)?.let { controlPort = it.groupValues[1].toIntOrNull() ?: 0 }
                    val state = STATE.find(line)
                    if (state == null) {
                        if (line.isNotBlank()) Log.d(TAG, line.take(300))
                        if (line.contains("sidecar stopped:")) runCatching { onEvent("error " + line.substringAfter("sidecar stopped:").trim()) }
                        continue
                    }
                    LanternEngine.supportsVia = false
                    Log.i(TAG, "[$socksPort] ${line.substringAfter("LANTERN_STATE=")}")
                    when (state.groupValues[1]) {
                        "connected" -> {
                            listening = true
                            runCatching { onEvent("listening") }
                            runCatching { onEvent("proxy ok") }
                            Thread({ reportServers() }, "lantern-servers").apply { isDaemon = true }.start()
                        }
                        "failed" -> {
                            val err = Regex("error=\"?(.*?)\"?$").find(line)?.groupValues?.get(1).orEmpty()
                            runCatching { onEvent("error " + err.ifBlank { "connect failed" }) }
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        val code = runCatching { p.waitFor() }.getOrDefault(-1)
        Log.i(TAG, "core on $socksPort exited with $code")
        if (stopping || proc !== p) return
        proc = null
        pidFile().delete()
        runCatching { onExit(code) }
    }

    private companion object {
        const val TAG = "Lantern"
        val CONTRACT = Regex("^\\[lantern]\\s*(.*)$")
        val STATE = Regex("LANTERN_STATE=(\\w+)")
        val CONTROL_PORT = Regex("LANTERN_CONTROL_PORT=(\\d+)")
    }
}
