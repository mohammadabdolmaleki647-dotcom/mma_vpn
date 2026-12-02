package com.mlmvpn.scanner.engines.argo

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.Proxy
import java.security.SecureRandom

/**
 * Argo's server pool: where servers come from, what is known about each, and the tests that rank
 * them.
 *
 * Sources:
 *  - the official public list ("snowcfg", three mirrors, ECDSA-signed),
 *  - the official falcon-origin list (for users who build their own falcon),
 *  - public Telegram channels that post bridge blocks and falcon domains (read through t.me/s/),
 *  - anything the user pastes or adds (a bridge block, a falcon domain, a channel or a URL).
 *
 * Falcons are domains on Cloudflare in front of an Argo origin, so they can be dialled through any
 * clean Cloudflare edge: [scanCleanIp] finds one that completes TLS for that name from this network.
 *
 * Persisted as JSON under files/argo/ (pool.json, sources.json, prefs.json).
 */
object ArgoPool {

    private const val TAG = "ArgoPool"
    private const val MAX_ITEMS = 600

    data class Item(
        val id: String,
        val kind: String,          // public | bridge | falcon
        val host: String,
        val port: Int = 443,
        val protocol: String = "A",
        val source: String = "",
        val profile: String = "",
        val addedAt: Long = System.currentTimeMillis(),
        val testedAt: Long = 0,
        val ok: Boolean? = null,
        val ms: Long = 0,
        val fails: Int = 0,
        val fatal: Boolean = false,
        val error: String = "",
        val sigOk: Boolean = false,
    ) {
        fun endpoint() = ArgoProtocol.Endpoint(id, kind, host, port, protocol)
        fun toJson(): JSONObject = JSONObject().put("id", id).put("kind", kind).put("host", host).put("port", port)
            .put("protocol", protocol).put("source", source).put("profile", profile).put("addedAt", addedAt)
            .put("testedAt", testedAt).put("ok", ok ?: JSONObject.NULL).put("ms", ms).put("fails", fails)
            .put("fatal", fatal).put("error", error).put("sigOk", sigOk)

        companion object {
            fun of(o: JSONObject) = Item(
                o.getString("id"), o.optString("kind", "public"), o.getString("host"), o.optInt("port", 443),
                o.optString("protocol", "A"), o.optString("source"), o.optString("profile"), o.optLong("addedAt"),
                o.optLong("testedAt"), if (o.isNull("ok") || !o.has("ok")) null else o.optBoolean("ok"), o.optLong("ms"),
                o.optInt("fails"), o.optBoolean("fatal"), o.optString("error"), o.optBoolean("sigOk"),
            )
        }
    }

    data class Source(val id: String, val type: String, val value: List<String>, val label: String, val builtin: Boolean, val enabled: Boolean = true)

    data class Absorbed(val bridges: Int, val falcons: Int, val bad: Int)

    private fun tg(ch: String) = Source("tg:$ch", "telegram", listOf(ch), "کانال تلگرام @$ch", builtin = true)

    val BUILTIN: List<Source> = listOf(
        Source("argo:config", "snowcfg", listOf(
            "https://s3.amazonaws.com/argovpn/browse/data6.br",
            "https://raw.githubusercontent.com/legend-wizard/browse/refs/heads/main/data6.br",
            "https://akeptumbesnow.com/repo6",
        ), "فهرست رسمی سرورهای عمومی آرگو", builtin = true),
        Source("argo:falcon", "falcon-servers", listOf("https://raw.githubusercontent.com/ArgoConfBot/ARG/master/lib.br"),
            "فهرست رسمی سرورهای فالکن (برای ساخت فالکن شخصی)", builtin = true),
        tg("argooo_vpn"), tg("ARGO_VPNN"), tg("falconchi"), tg("argo_falcon"), tg("falcon_argo"),
        tg("argovpn_falcon"), tg("argo_bridge"), tg("ArgoVPNs"), tg("vvpnfc"), tg("falconsazi"), tg("pol_argo"),
        // Round 32: more channels that post bridge blocks or falcon domains (checked 2026-11-25).
        tg("argo_vpn_bridge"), tg("argo_bridges"), tg("bridge_argo"), tg("ArgoBridge"), tg("ArgoFree"),
        tg("falconvpn_ir"), tg("argo_config"),
        Source("gh:bannedbook-ssvpn", "url", listOf("https://github.com/bannedbook/ssvpn/issues"), "گیت‌هاب — ایشوهای bannedbook/ssvpn", builtin = true),
    )

    /** Cloudflare's published IPv4 ranges (the edges a falcon can be dialled through). */
    private val CF_V4 = listOf("173.245.48.0/20", "103.21.244.0/22", "103.22.200.0/22", "103.31.4.0/22", "141.101.64.0/18",
        "108.162.192.0/18", "190.93.240.0/20", "188.114.96.0/20", "197.234.240.0/22", "198.41.128.0/17", "162.158.0.0/15",
        "104.16.0.0/13", "104.24.0.0/14", "172.64.0.0/13", "131.0.72.0/22")

    private lateinit var dir: File
    private val _items = MutableStateFlow<List<Item>>(emptyList())
    val items: StateFlow<List<Item>> = _items
    private val _sources = MutableStateFlow<List<Source>>(BUILTIN)
    val sources: StateFlow<List<Source>> = _sources
    private val _busy = MutableStateFlow<String?>(null)
    /** What the pool is doing right now, for the UI ("updating", "testing 3/40"...). */
    val busy: StateFlow<String?> = _busy

    @Volatile var falconOrigins: List<ArgoProtocol.FalconOrigin> = emptyList(); private set
    @Volatile var cleanIp: String = ""; private set

    @Synchronized
    fun init(ctx: Context) {
        if (::dir.isInitialized) return
        dir = File(ctx.applicationContext.filesDir, "argo").apply { mkdirs() }
        runCatching {
            val arr = JSONArray(File(dir, "pool.json").readText())
            _items.value = (0 until arr.length()).mapNotNull { runCatching { Item.of(arr.getJSONObject(it)) }.getOrNull() }
        }
        runCatching {
            val arr = JSONArray(File(dir, "sources.json").readText())
            val user = (0 until arr.length()).map { arr.getJSONObject(it) }.map { o ->
                Source(o.getString("id"), o.getString("type"), listOf(o.getString("value")), o.optString("label"), false, o.optBoolean("enabled", true))
            }
            _sources.value = BUILTIN + user
        }
        // Built-in sources the user switched off (Round 32).
        runCatching {
            val arr = JSONArray(File(dir, "disabled.json").readText())
            val off = (0 until arr.length()).map { arr.getString(it) }.toSet()
            _sources.value = _sources.value.map { if (it.builtin && it.id in off) it.copy(enabled = false) else it }
        }
        runCatching { cleanIp = JSONObject(File(dir, "prefs.json").readText()).optString("cleanIp") }
    }

    private fun save() {
        runCatching { File(dir, "pool.json").writeText(JSONArray(_items.value.map { it.toJson() }).toString()) }
    }

    /** A source on or off; a built-in one is remembered by id. */
    fun setEnabled(id: String, on: Boolean) {
        _sources.value = _sources.value.map { if (it.id == id) it.copy(enabled = on) else it }
        saveSources()
    }

    private fun saveSources() {
        runCatching {
            File(dir, "disabled.json").writeText(JSONArray(_sources.value.filter { it.builtin && !it.enabled }.map { it.id }).toString())
        }
        val user = _sources.value.filter { !it.builtin }
        runCatching {
            File(dir, "sources.json").writeText(JSONArray(user.map {
                JSONObject().put("id", it.id).put("type", it.type).put("value", it.value.first()).put("label", it.label).put("enabled", it.enabled)
            }).toString())
        }
    }

    fun setCleanIp(ip: String) {
        cleanIp = ip.trim()
        runCatching { File(dir, "prefs.json").writeText(JSONObject().put("cleanIp", cleanIp).toString()) }
    }

    private fun idOf(kind: String, host: String, port: Int) = "$kind:$host:$port"

    @Synchronized
    private fun addItem(kind: String, host: String, port: Int, protocol: String, source: String, profile: String = "", sigOk: Boolean = false): Boolean {
        val id = idOf(kind, host, port)
        if (_items.value.any { it.id == id }) return false
        val next = (_items.value + Item(id, kind, host, port, protocol, source, profile, sigOk = sigOk))
        _items.value = if (next.size > MAX_ITEMS) next.sortedByDescending { it.addedAt }.take(MAX_ITEMS) else next
        return true
    }

    @Synchronized
    private fun put(item: Item) {
        _items.value = _items.value.map { if (it.id == item.id) item else it }
    }

    fun remove(id: String) {
        synchronized(this) { _items.value = _items.value.filterNot { it.id == id } }
        save()
    }

    fun clearDead() {
        synchronized(this) { _items.value = _items.value.filterNot { it.fatal || it.fails >= 3 } }
        save()
    }

    /** Parse pasted/posted text: bridge blocks and falcon domains. */
    fun absorbText(text: String, source: String = "user", falcons: Boolean = true): Absorbed {
        var bridges = 0; var bad = 0
        ArgoProtocol.extractBridgeBlocks(text).forEach { block ->
            runCatching { ArgoProtocol.decodeBridgeBlock(block) }
                .onSuccess { b -> if (addItem("bridge", b.host, b.port, b.protocol, source, sigOk = b.sigOk)) bridges++ }
                .onFailure { bad++ }
        }
        // Outside the blocks: falcon domains (URLs allowed).
        val rest = Regex("-+\\s*BEGIN ARGO VPN BRIDGE BLOCK[\\s\\S]*?END ARGO VPN BRIDGE BLOCK\\s*-+", RegexOption.IGNORE_CASE).replace(text, "\n")
        var falconCount = 0
        if (falcons) ArgoProtocol.extractFalconHosts(rest, urls = true).forEach { h -> if (addItem("falcon", h, 443, "A", source)) falconCount++ }
        if (bridges + falconCount > 0) save()
        return Absorbed(bridges, falconCount, bad)
    }

    /** Add a user source: a Telegram channel (@name or t.me link), or any URL. */
    fun addSource(input: String): Source? {
        val s = input.trim()
        val ch = Regex("^(?:@|https?://t\\.me/(?:s/)?)([A-Za-z0-9_]{4,64})/?$").find(s)?.groupValues?.get(1)
        val src = when {
            ch != null -> Source("tg:$ch", "telegram", listOf(ch), "کانال تلگرام @$ch", builtin = false)
            s.startsWith("http://") || s.startsWith("https://") -> Source("url:${s.hashCode()}", "url", listOf(s), s, builtin = false)
            else -> return null
        }
        if (_sources.value.any { it.id == src.id }) return null
        _sources.value = _sources.value + src
        saveSources()
        return src
    }

    fun removeSource(id: String) {
        _sources.value = _sources.value.filterNot { it.id == id && !it.builtin }
        saveSources()
    }

    // ------------------------------------------------------------------ harvesting

    /** Read every enabled source (through [proxy] when a tunnel is up). Returns the number of new servers. */
    suspend fun update(proxy: Proxy? = null, onlyOfficial: Boolean = false): Int = withContext(Dispatchers.IO) {
        _busy.value = "update"
        var added = 0
        try {
            coroutineScope {
                _sources.value.filter { it.enabled && (!onlyOfficial || it.type == "snowcfg") }.map { src ->
                    async { runCatching { harvest(src, proxy) }.onFailure { Log.w(TAG, "source ${src.id}: ${it.message}") }.getOrDefault(0) }
                }.awaitAll().forEach { added += it }
            }
            save()
        } finally {
            _busy.value = null
        }
        added
    }

    private fun harvest(src: Source, proxy: Proxy?): Int = when (src.type) {
        "snowcfg" -> {
            var n = 0
            for (url in src.value) {
                val (code, body) = ArgoNet.fetchText(url, proxy)
                if (code != 200) continue
                val cfg = runCatching { ArgoProtocol.decodeSnowcfg(body) }.getOrNull() ?: continue
                if (!cfg.sigOk) continue
                ArgoProtocol.publicServersOf(cfg.params).forEach { s ->
                    if (addItem("public", s.host, s.port, "A", src.id, s.profile, sigOk = true)) n++
                }
                break
            }
            n
        }
        "falcon-servers" -> {
            for (url in src.value) {
                val (code, body) = ArgoNet.fetchText(url, proxy)
                if (code != 200) continue
                val list = runCatching { ArgoProtocol.decodeFalconServers(body) }.getOrNull().orEmpty()
                if (list.isNotEmpty()) { falconOrigins = list; break }
            }
            0
        }
        "telegram" -> {
            val (code, html) = ArgoNet.fetchText("https://t.me/s/" + java.net.URLEncoder.encode(src.value.first(), "UTF-8"), proxy, 20_000)
            if (code != 200) 0 else absorbText(telegramText(html), src.id).let { it.bridges + it.falcons }
        }
        else -> {
            val (code, body) = ArgoNet.fetchText(githubRaw(src.value.first()), proxy)
            if (code != 200) 0 else absorbText(htmlToText(body), src.id).let { it.bridges + it.falcons }
        }
    }

    private fun githubRaw(u: String): String {
        val m = Regex("^https?://github\\.com/([^/]+)/([^/]+)/(?:blob|raw)/(.+)$", RegexOption.IGNORE_CASE).find(u) ?: return u
        return "https://raw.githubusercontent.com/${m.groupValues[1]}/${m.groupValues[2]}/${m.groupValues[3]}"
    }

    /** The message texts of a t.me/s/ page, newest last, as plain text. */
    fun telegramText(html: String): String {
        val parts = Regex("<div class=\"tgme_widget_message_text[^\"]*\"[^>]*>([\\s\\S]*?)</div>").findAll(html).map { it.groupValues[1] }.toList()
        return (if (parts.isEmpty()) listOf(html) else parts).joinToString("\n\n") { htmlToText(it) }
    }

    private fun htmlToText(h: String): String = h
        .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("</(p|div|pre|code|li)>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("<[^>]+>"), "")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&nbsp;", " ").replace("&amp;", "&")

    // ------------------------------------------------------------------ testing

    /** The address a falcon is dialled through: the chosen clean edge, or "" (resolve normally). */
    fun connectIpFor(item: Item): String = if (item.kind == "falcon") cleanIp else ""

    /** Authenticate [targets] (all non-fatal items by default), [parallel] at a time. */
    suspend fun test(targets: List<Item> = _items.value.filterNot { it.fatal }, parallel: Int = 6): List<Item> = withContext(Dispatchers.IO) {
        val sem = Semaphore(parallel)
        var done = 0
        _busy.value = "test 0/${targets.size}"
        try {
            coroutineScope {
                targets.map { item ->
                    async {
                        sem.withPermit {
                            val a = ArgoNet.authenticate(item.host, item.port, connectIpFor(item), item.protocol)
                            val next = item.copy(
                                testedAt = System.currentTimeMillis(), ok = a.ok, ms = if (a.ok) a.ms else 0,
                                fails = if (a.ok) 0 else item.fails + 1, fatal = a.fatal, error = a.error,
                            )
                            put(next)
                            synchronized(this@ArgoPool) { done++ }
                            _busy.value = "test $done/${targets.size}"
                            next
                        }
                    }
                }.awaitAll()
            }
        } finally {
            save()
            _busy.value = null
        }
    }

    /** Best first: alive by latency, then untested (bridges and fresh items first), then failing. */
    fun ranked(): List<Item> = _items.value.filterNot { it.fatal }.sortedWith(
        compareBy<Item>({ when (it.ok) { true -> 0; null -> 1; false -> 2 } }, { if (it.ok == true) it.ms else 0 },
            { when (it.kind) { "bridge" -> 0; "public" -> 1; else -> 2 } }, { it.fails }, { -it.addedAt })
    )

    /**
     * Find a Cloudflare edge that completes TLS for [sni] from this network: [samples] random IPs
     * from the published ranges, the fastest few kept. Saved as [cleanIp] when found.
     */
    suspend fun scanCleanIp(sni: String, samples: Int = 60, parallel: Int = 12): String? = withContext(Dispatchers.IO) {
        _busy.value = "clean"
        try {
            val rnd = SecureRandom()
            val ips = (0 until samples).map {
                val (base, bits) = CF_V4[rnd.nextInt(CF_V4.size)].split('/')
                val b = base.split('.').map { p -> p.toLong() }
                val start = (b[0] shl 24) or (b[1] shl 16) or (b[2] shl 8) or b[3]
                val size = 1L shl (32 - bits.toInt())
                val ip = start + 1 + (rnd.nextLong().let { v -> if (v < 0) -v else v } % (size - 2))
                "${ip shr 24 and 255}.${ip shr 16 and 255}.${ip shr 8 and 255}.${ip and 255}"
            }.distinct()
            val sem = Semaphore(parallel)
            val results = coroutineScope {
                ips.map { ip -> async { sem.withPermit { ip to ArgoNet.tlsHandshakeMs(ip, sni) } } }.awaitAll()
            }.filter { it.second > 0 }.sortedBy { it.second }
            // Of the fastest handshakes, the first that also passes Argo's own handshake.
            val falcon = _items.value.firstOrNull { it.host == sni }
            val best = results.take(5).firstOrNull { (ip, _) ->
                falcon == null || ArgoNet.authenticate(sni, 443, ip, falcon.protocol, 6_000).ok
            }?.first
            if (best != null) setCleanIp(best)
            best
        } finally {
            _busy.value = null
        }
    }
}
