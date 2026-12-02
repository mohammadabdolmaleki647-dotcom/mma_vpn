package com.mlmvpn.scanner.engines.direct

import android.content.Context
import com.mlmvpn.scanner.data.LastEngine
import com.mlmvpn.scanner.data.NetMemory
import com.mlmvpn.scanner.engines.mma.MmaXray
import com.mlmvpn.scanner.utils.LocalPort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL

/**
 * «اتصال مستقیم» / Direct Connection -- MMA rewrite.
 *
 * MLM VPN 1.2.49 shipped this as a native engine (Shroudly, `libmlmdirect.so`) and later retired
 * it. The idea is kept, the native library is not: MMA builds it on Xray, which already has every
 * technique it needs.
 *
 * No server, the phone's address does not change: traffic leaves through Xray's `freedom`
 * outbound, but TLS ClientHello is fragmented (finalmask `fragment`) to try to evade SNI filters.
 * Names use DoH with system DNS as a fallback (10.10.34.x block-page answers are rejected) and
 * QUIC is refused so apps can fall back to TCP. This may work against some name-based blocks;
 * a site whose IP is blocked or that refuses Iran itself (sanctions) still needs a server.
 *
 * «خودکار» tries the techniques in order, probing a few name-blocked sites through the tunnel
 * after each start, and keeps the first that opens them -- remembered per network, so the next
 * connect on the same Wi-Fi or SIM uses it at once.
 */
object DirectEngine {

    const val NODE_ID = LastEngine.DIRECT_MARKER
    const val REMARKS = "MMA · Direct"

    data class Technique(val id: String, val faName: String, val enName: String, val fragment: JSONObject)

    private fun frag(packets: String, lengths: List<String>, delays: List<String>, maxSplit: String = "0") =
        JSONObject().put("type", "fragment").put("settings", JSONObject()
            .put("packets", packets)
            .put("lengths", JSONArray(lengths))
            .put("delays", JSONArray(delays))
            .put("maxSplit", maxSplit))

    /** In the order «خودکار» tries them: the ones known to pass on MCI/Irancell first. */
    val TECHNIQUES: List<Technique> = listOf(
        Technique("balanced", "متعادل (شکستن ClientHello)", "Balanced (split ClientHello)",
            frag("tlshello", listOf("0", "104", "1"), listOf("0"))),
        Technique("record", "شکستن رکورد TLS", "TLS record split",
            frag("tlshello", listOf("100-200"), listOf("10-20"))),
        Technique("tiny", "تکه‌های ریز", "Tiny pieces",
            frag("tlshello", listOf("1-3"), listOf("1-2"), "64")),
        Technique("segment", "بُرش جریان TCP", "TCP segment split",
            frag("1-3", listOf("1-5"), listOf("1-5"))),
        Technique("slow", "کند و مطمئن", "Slow and steady",
            frag("tlshello", listOf("6", "98", "1"), listOf("1", "10"), "16")),
    )

    sealed class State {
        object Idle : State()
        data class Connecting(val technique: String, val attempt: Int) : State()
        data class Connected(val technique: String, val opened: Int, val tested: Int) : State()
        data class Failed(val error: String) : State()
    }

    private val PROBES = listOf(
        "https://www.youtube.com/generate_204",
        "https://www.instagram.com/favicon.ico",
        "https://web.telegram.org/favicon.ico",
        "https://x.com/favicon.ico",
    )

    // These are real target services, not infrastructure run by MMA. No Google or Cloudflare
    // endpoint is required for the experimental mode's own probes or resolver choices.
    private val ADAPTIVE_PROBES = listOf(
        "https://www.instagram.com/favicon.ico",
        "https://web.telegram.org/favicon.ico",
        "https://x.com/favicon.ico",
    )
    private val ADAPTIVE_NAMES = listOf("Instagram", "Telegram", "X")
    private val ADAPTIVE_DOMAINS = listOf("instagram.com", "telegram.org", "x.com")
    private val ADAPTIVE_DOH = listOf("9.9.9.9", "94.140.14.14", "208.67.222.222", "185.222.222.222")
    @Volatile private var adaptiveSession = false
    fun isAdaptiveSession() = adaptiveSession && isOurs()

    /** The probe sites by name, for the screen. */
    val PROBE_NAMES = listOf("YouTube", "Instagram", "Telegram", "X")

    /** One technique's outcome in the current connect, for the screen's timeline. */
    enum class Outcome { WAITING, TRYING, NO_TUNNEL, NONE_OPENED, OPENED }
    data class Attempt(val id: String, val outcome: Outcome, val opened: Int = 0)
    /** One probe site: null = not tried yet, else whether it opened (and in how many ms). */
    data class Site(val name: String, val ok: Boolean?, val ms: Long = 0)

    private val _attempts = MutableStateFlow<List<Attempt>>(emptyList())
    val attempts: StateFlow<List<Attempt>> = _attempts
    private val _sites = MutableStateFlow(PROBE_NAMES.map { Site(it, null) })
    val sites: StateFlow<List<Site>> = _sites
    /** The encrypted-DNS resolvers that answered from this network in the last connect, fastest first. */
    private val _dns = MutableStateFlow<List<String>>(emptyList())
    val dns: StateFlow<List<String>> = _dns

    /**
     * Public DoH resolvers addressed by IP (no name to look up, no SNI to filter; every one of
     * these presents a certificate for its own address). Which of them a given ISP lets through
     * differs, so they are measured from the phone before every connect and the config lists the
     * ones that answered, fastest first. 8.8.8.8 and 1.1.1.1 alone -- what Direct used to use --
     * are exactly the two that are blocked most often, and with no resolver no site opens at all.
     */
    private val DOH = listOf(
        "1.1.1.1", "9.9.9.9", "94.140.14.14", "208.67.222.222", "185.222.222.222",
        "1.0.0.1", "149.112.112.112", "94.140.15.15", "8.8.8.8", "8.8.4.4",
    )
    private const val LOG = "Direct"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var app: Context
    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state
    private var job: Job? = null

    private const val PREFS = "mma_direct"

    /** The prefs file name, shared with the Lab's quiet-mode switch (ui/lab/LabScreen.kt). */
    const val PREFS_FILE = PREFS

    fun init(ctx: Context) { if (!::app.isInitialized) app = ctx.applicationContext }

    private fun prefs() = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** "auto" or a technique id. */
    var mode: String
        get() = prefs().getString("mode", "auto") ?: "auto"
        set(v) { prefs().edit().putString("mode", v).apply() }

    /** DoH preference for Direct only; system DNS remains a fallback. */
    val dohProviders = linkedMapOf(
        "auto" to emptyList(),
        "Quad9" to listOf("9.9.9.9", "149.112.112.112"),
        "AdGuard" to listOf("94.140.14.14", "94.140.15.15"),
        "OpenDNS" to listOf("208.67.222.222"),
        "DNS.SB" to listOf("185.222.222.222"),
        "Cloudflare" to listOf("1.1.1.1", "1.0.0.1"),
        "Google" to listOf("8.8.8.8", "8.8.4.4"),
    )
    var dohProvider: String
        get() = prefs().getString("doh_provider", "auto")?.takeIf { it in dohProviders } ?: "auto"
        set(v) { if (v in dohProviders) prefs().edit().putString("doh_provider", v).apply() }

    /** Optional: remove Xray's configured system DNS fallback for Direct only. */
    var allowSystemDnsFallback: Boolean
        get() = prefs().getBoolean("doh_system_fallback", true)
        set(v) { prefs().edit().putBoolean("doh_system_fallback", v).apply() }

    private fun learnedKey() = "learned_" + (NetMemory.current(app)?.key ?: "none")
    private fun learned(): String? = prefs().getString(learnedKey(), null)
    private fun learn(id: String) = prefs().edit().putString(learnedKey(), id).apply()

    fun config(
        t: Technique,
        resolvers: List<String> = emptyList(),
        adaptive: Boolean = false,
        siteRoutes: Map<String, Technique> = emptyMap(),
    ): String {
        val stream = JSONObject().put("sockopt", JSONObject().put("domainStrategy", "UseIPv4"))
            .put("finalmask", JSONObject().put("tcp", JSONArray().put(
                com.mlmvpn.scanner.utils.ShapeMode.fragmentFor(
                    t.fragment,
                    enabled = !adaptive && prefs().getBoolean(com.mlmvpn.scanner.utils.ShapeMode.PREF, false),
                    sessionSeed = (System.currentTimeMillis() / 86_400_000L).toInt(),
                ))))
        // freedom.domainStrategy is deprecated in Xray 26 (it warns and migrates it to sockopt,
        // which is already set above).
        val proxy = JSONObject().put("tag", "proxy").put("protocol", "freedom")
            .put("settings", JSONObject())
            .put("streamSettings", stream)
        // DoH to a bare IP carries no name, so there is nothing to fragment: it goes out plain.
        val remarks = if (adaptive) "$REMARKS · adaptive · ${t.id}" else "$REMARKS · ${t.id}"
        val root = JSONObject(MmaXray.wrap(app, remarks, proxy, dohThroughProxy = false))
        root.put("dns", dnsBlock(resolvers, adaptive))
        // The block page's addresses never answer anything real. FIRST, because 10.10.34.0/24 is
        // also geoip:private, which the wrapped config sends to "direct".
        val routing = root.getJSONObject("routing")
        val old = routing.getJSONArray("rules")
        val rules = JSONArray().put(JSONObject().put("type", "field").put("ip", JSONArray().put("10.10.34.0/24")).put("outboundTag", "blocked"))
        for (i in 0 until old.length()) rules.put(old.get(i))
        routing.put("rules", rules)
        // For adaptive sessions, insert destination-specific outbounds before the catch-all.
        // Sniffed names can select a profile; connections without names use the fallback.
        if (adaptive) {
            val outbounds = root.getJSONArray("outbounds")
            siteRoutes.entries.forEachIndexed { i, (domain, technique) ->
                val tag = "adaptive-site-$i"
                val perSite = JSONObject(proxy.toString()).put("tag", tag)
                perSite.getJSONObject("streamSettings").put("finalmask", JSONObject().put("tcp", JSONArray().put(technique.fragment)))
                outbounds.put(perSite)
                rules.put(JSONObject().put("type", "field").put("domain", JSONArray().put("domain:$domain")).put("outboundTag", tag))
            }
        }
        // Everything else (not private, not DNS) goes through the fragmenting freedom.
        rules.put(JSONObject().put("type", "field").put("network", "tcp,udp").put("outboundTag", "proxy"))
        return root.toString()
    }

    /**
     * The resolvers that answered first (or the whole list when the measurement found none),
     * then the network's own DNS as the last resort -- with the block page's answers refused,
     * so a filtered name falls through instead of resolving to 10.10.34.x.
     */
    private fun dnsBlock(resolvers: List<String>, adaptive: Boolean = false): JSONObject {
        val preferred = dohProviders[dohProvider].orEmpty()
        val list = (if (preferred.isNotEmpty()) preferred else resolvers.ifEmpty { if (adaptive) ADAPTIVE_DOH else DOH.take(5) }).take(4)
        val servers = JSONArray()
        list.forEach { servers.put(JSONObject().put("address", "https://$it/dns-query")) }
        if (allowSystemDnsFallback) {
            servers.put(JSONObject().put("address", "localhost").put("unexpectedIPs", JSONArray().put("10.10.34.0/24")))
        }
        return JSONObject().put("tag", "mma-dns").put("servers", servers).put("queryStrategy", "UseIPv4")
    }

    /** Measures DoH resolvers from this network; adaptive mode uses an independent test domain. */
    suspend fun scoutDns(adaptive: Boolean = false): List<String> = coroutineScope {
        // RFC 8484 wire queries, fixed ID zero. The adaptive variant does not query YouTube.
        val q = if (adaptive) "AAABAAABAAAAAAAAB2V4YW1wbGUDY29tAAABAAE" else "AAABAAABAAAAAAAAA3d3dwd5b3V0dWJlA2NvbQAAAQAB"
        (dohProviders[dohProvider].orEmpty().ifEmpty { if (adaptive) ADAPTIVE_DOH else DOH }).map { ip ->
            async(Dispatchers.IO) {
                runCatching {
                    val t0 = System.currentTimeMillis()
                    val c = URL("https://$ip/dns-query?dns=$q").openConnection() as HttpURLConnection
                    c.connectTimeout = 2_500; c.readTimeout = 2_500
                    c.setRequestProperty("Accept", "application/dns-message")
                    try {
                        val ok = c.responseCode == 200 && c.inputStream.use { input ->
                            val response = input.readBytes()
                            response.size >= 12 && response[0] == 0.toByte() && response[1] == 0.toByte() &&
                                (response[2].toInt() and 0x80) != 0 && (response[3].toInt() and 0x0f) == 0 &&
                                ((response[6].toInt() and 0xff) * 256 + (response[7].toInt() and 0xff)) > 0
                        }
                        if (ok) ip to (System.currentTimeMillis() - t0) else null
                    } finally { c.disconnect() }
                }.getOrNull()
            }
        }.awaitAll().filterNotNull().sortedBy { it.second }.map { it.first }
    }

    fun connectAsync(ctx: Context, proxyMode: Boolean = false): Job {
        init(ctx)
        job?.cancel()
        return scope.launch {
            if (mode == "adaptive") {
                connectAdaptive(proxyMode)
                return@launch
            }
            adaptiveSession = false
            val order = when (val m = mode) {
                "auto" -> learned()?.let { l -> TECHNIQUES.sortedBy { if (it.id == l) 0 else 1 } } ?: TECHNIQUES
                else -> TECHNIQUES.filter { it.id == m }.ifEmpty { TECHNIQUES.take(1) }
            }
            _attempts.value = order.map { Attempt(it.id, Outcome.WAITING) }
            _sites.value = PROBE_NAMES.map { Site(it, null) }
            _state.value = State.Connecting(order.first().id, 0)
            val resolvers = scoutDns()
            _dns.value = resolvers
            val dnsMessage = if (resolvers.isNotEmpty()) {
                "DoH resolvers that answered: ${resolvers.joinToString()}"
            } else if (allowSystemDnsFallback) {
                "no DoH resolver answered; using configured resolvers + system DNS"
            } else {
                "no DoH resolver answered; system fallback disabled"
            }
            com.mlmvpn.scanner.engines.gst.GstLog.i(LOG, dnsMessage)
            for ((i, t) in order.withIndex()) {
                _state.value = State.Connecting(t.id, i + 1)
                mark(t.id, Outcome.TRYING)
                com.mlmvpn.scanner.engines.gst.GstLog.i(LOG, "technique ${t.id} (${i + 1}/${order.size})")
                if (!MmaXray.launch(app, config(t, resolvers), NODE_ID, proxyMode)) {
                    mark(t.id, Outcome.NO_TUNNEL)
                    com.mlmvpn.scanner.engines.gst.GstLog.w(LOG, "${t.id}: the tunnel did not start")
                    continue
                }
                val opened = probe()
                com.mlmvpn.scanner.engines.gst.GstLog.i(LOG, "${t.id}: $opened of ${PROBES.size} test sites opened " +
                    _sites.value.joinToString(" ") { "${it.name}=${if (it.ok == true) "ok" else "no"}" })
                mark(t.id, if (opened > 0) Outcome.OPENED else Outcome.NONE_OPENED, opened)
                if (opened > 0 || mode != "auto") {
                    if (opened > 0) learn(t.id)
                    _state.value = State.Connected(t.id, opened, PROBES.size)
                    return@launch
                }
            }
            MmaXray.stop(app, NODE_ID)
            val noTunnel = _attempts.value.all { it.outcome == Outcome.NO_TUNNEL }
            _state.value = State.Failed(
                if (noTunnel) com.mlmvpn.scanner.utils.tr("تونل روی این گوشی بالا نیامد؛ گزارش پایین صفحه علت را نشان می‌دهد.",
                    "The tunnel did not start on this phone; the log below shows why.")
                else com.mlmvpn.scanner.utils.tr("هیچ روشی سایت‌های آزمایشی را باز نکرد؛ احتمالاً نشانی (IP) آن‌ها مسدود است و روشی با سرور لازم است.",
                    "No technique opened the test sites; their addresses are probably blocked and a method with a server is needed."))
        }.also { job = it }
    }

    private fun mark(id: String, outcome: Outcome, opened: Int = 0) {
        _attempts.value = _attempts.value.map { if (it.id == id) Attempt(id, outcome, opened) else it }
    }

    /** How many probe sites open through the running tunnel's HTTP inbound. */
    private suspend fun probe(urls: List<String> = PROBES, names: List<String> = PROBE_NAMES): Int = coroutineScope {
        val proxy = Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", LocalPort.get(app) + 10000))
        _sites.value = names.map { Site(it, null) }
        val results = urls.mapIndexed { i, u ->
            async(Dispatchers.IO) {
                val t0 = System.currentTimeMillis()
                val ok = runCatching {
                    val c = URL(u).openConnection(proxy) as HttpURLConnection
                    c.connectTimeout = 6_000; c.readTimeout = 6_000; c.instanceFollowRedirects = false
                    try { c.responseCode in 200..399 } finally { c.disconnect() }
                }.getOrDefault(false)
                val site = Site(names[i], ok, if (ok) System.currentTimeMillis() - t0 else 0)
                synchronized(this@DirectEngine) { _sites.value = _sites.value.mapIndexed { j, s0 -> if (j == i) site else s0 } }
                ok
            }
        }.awaitAll()
        results.count { it }
    }

    /** Experimental multi-target selection, followed by a fresh verification of the final config. */
    private suspend fun connectAdaptive(proxyMode: Boolean) {
        adaptiveSession = true
        val order = learned()?.let { id -> TECHNIQUES.sortedBy { if (it.id == id) 0 else 1 } } ?: TECHNIQUES
        _attempts.value = order.map { Attempt(it.id, Outcome.WAITING) }
        _sites.value = ADAPTIVE_NAMES.map { Site(it, null) }
        _state.value = State.Connecting("adaptive", 0)
        val resolvers = scoutDns(adaptive = true)
        _dns.value = resolvers
        com.mlmvpn.scanner.engines.gst.GstLog.i(LOG, "Adaptive: ${resolvers.size} independent DoH responders; system DNS fallback ${if (allowSystemDnsFallback) "enabled" else "disabled"}")
        val samples = mutableListOf<AdaptivePlanner.Sample>()
        for ((i, technique) in order.withIndex()) {
            _state.value = State.Connecting(technique.id, i + 1)
            mark(technique.id, Outcome.TRYING)
            if (!MmaXray.launch(app, config(technique, resolvers, adaptive = true), NODE_ID, proxyMode)) {
                mark(technique.id, Outcome.NO_TUNNEL)
                continue
            }
            val opened = probe(ADAPTIVE_PROBES, ADAPTIVE_NAMES)
            samples += AdaptivePlanner.Sample(technique.id, _sites.value.map { if (it.ok == true) it.ms else null })
            mark(technique.id, if (opened > 0) Outcome.OPENED else Outcome.NONE_OPENED, opened)
        }
        val plan = AdaptivePlanner.choose(samples, ADAPTIVE_NAMES.size)
        if (plan == null) {
            MmaXray.stop(app, NODE_ID)
            adaptiveSession = false
            _state.value = State.Failed(com.mlmvpn.scanner.utils.tr(
                "روش تطبیقی هیچ مقصدی را باز نکرد؛ این شبکه یا آی‌پی مقصد ممکن است مسدود باشد.",
                "Adaptive mode could not open any target; the network or destination IP may be blocked."))
            return
        }
        val fallback = TECHNIQUES.first { it.id == plan.fallback }
        val routes = ADAPTIVE_DOMAINS.mapIndexedNotNull { i, domain ->
            val chosen = plan.perSite[i] ?: return@mapIndexedNotNull null
            TECHNIQUES.firstOrNull { it.id == chosen }?.let { domain to it }
        }.toMap()
        _state.value = State.Connecting("adaptive", order.size + 1)
        val started = MmaXray.launch(app, config(fallback, resolvers, adaptive = true, siteRoutes = routes), NODE_ID, proxyMode)
        val verified = if (started) probe(ADAPTIVE_PROBES, ADAPTIVE_NAMES) else 0
        if (verified == 0) {
            MmaXray.stop(app, NODE_ID)
            adaptiveSession = false
            _state.value = State.Failed(com.mlmvpn.scanner.utils.tr(
                "پیکربندی تطبیقی نهایی پاسخ نداد؛ اتصال تأیید نشد.",
                "The final adaptive configuration did not respond; connection was not verified."))
            return
        }
        learn(fallback.id)
        com.mlmvpn.scanner.engines.gst.GstLog.i(LOG, "Adaptive: fallback=${fallback.id}, routes=" + routes.entries.joinToString { "${it.key}=${it.value.id}" } + "; verified=$verified/${ADAPTIVE_NAMES.size}")
        _state.value = State.Connected("adaptive", verified, ADAPTIVE_NAMES.size)
    }

    fun disconnectAsync(ctx: Context) {
        init(ctx)
        job?.cancel()
        MmaXray.stop(app, NODE_ID)
        adaptiveSession = false
        _state.value = State.Idle
    }

    fun isOurs(): Boolean = MmaXray.isOurs(NODE_ID)
}
