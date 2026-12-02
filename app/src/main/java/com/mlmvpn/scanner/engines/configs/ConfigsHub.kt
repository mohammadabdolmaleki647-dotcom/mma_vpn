package com.mlmvpn.scanner.engines.configs

import android.content.Context
import com.mlmvpn.scanner.engines.hunter.HunterEngine
import com.mlmvpn.scanner.utils.tr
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
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * «کانفیگز» (Round 31): one place that finds free configs for every method in the app.
 *
 * It reads public GitHub lists and public Telegram channels (through their `t.me/s/` preview page:
 * no account, no API key), pulls every link out of them (HunterEngine's extractor: plain text,
 * HTML, base64 subscriptions), keeps them in one de-duplicated library, and tests each one with
 * a real core -- QuickScanner.measure, the same full proxied request Quick Connect makes, run in
 * the isolated `:xmeasure` process. Nothing goes through any server of ours: there is none.
 *
 * The other methods take from it:
 *  - Quick Connect races the configs seen working here as well as its pool ([quickCandidates]);
 *  - Hysteria 2 tries the hy2 links found here first ([links]);
 *  - any config can be connected straight from the screen, or copied into the V2Ray list.
 *
 * The user's own sources sit beside the built-in ones: a GitHub address (a repo file, raw or
 * blob link) or a Telegram channel (`@name`, `t.me/name`). Built-in ones can be switched off,
 * not deleted, so «پیش‌فرض» always brings them back.
 */
object ConfigsHub {

    /** Ids of configs Quick Connect races from here; its screen counts them as its own. */
    const val QUICK_ID_PREFIX = "cfg_"

    enum class Kind(val label: String, val schemes: List<String>) {
        VLESS("VLESS", listOf("vless")),
        VMESS("VMess", listOf("vmess")),
        TROJAN("Trojan", listOf("trojan")),
        SS("Shadowsocks", listOf("ss")),
        HY2("Hysteria 2", listOf("hysteria2", "hy2"));

        companion object {
            fun of(uri: String): Kind? {
                val scheme = uri.substringBefore("://").lowercase()
                return entries.firstOrNull { scheme in it.schemes }
            }
        }
    }

    enum class SourceType { GITHUB, TELEGRAM, URL }

    data class Source(
        val id: String,
        val type: SourceType,
        /** A URL for GITHUB/URL, the bare channel name for TELEGRAM. */
        val value: String,
        val builtin: Boolean,
        val enabled: Boolean = true,
        val lastCount: Int = 0,
        val lastOk: Long = 0,
        val lastError: String? = null,
    ) {
        val label: String get() = when (type) {
            SourceType.TELEGRAM -> "@$value"
            SourceType.GITHUB -> value.removePrefix("https://").removePrefix("raw.githubusercontent.com/")
                .removePrefix("github.com/").removePrefix("cdn.jsdelivr.net/gh/")
            SourceType.URL -> value.removePrefix("https://").removePrefix("http://")
        }
    }

    /** One config in the library. [delay]: >0 ms working, -1 dead, 0 not tested yet. */
    data class Item(
        val uri: String,
        val kind: Kind,
        val name: String,
        val sources: Set<String>,
        val foundAt: Long,
        val delay: Int = 0,
        val testedAt: Long = 0,
    ) {
        val key: String get() = keyOf(uri)
        val working: Boolean get() = delay > 0
        val dead: Boolean get() = delay < 0
    }

    sealed class Status {
        object Idle : Status()
        data class Fetching(val done: Int, val total: Int) : Status()
        data class Testing(val done: Int, val total: Int, val working: Int) : Status()
        data class Done(val message: String) : Status()
    }

    // ── built-in sources, every one checked live on 2026-11-27 ──────────────────────────────────

    private val GITHUB_DEFAULTS = listOf(
        // Lists whose owners test what they publish come first.
        "https://raw.githubusercontent.com/4n0nymou3/multi-proxy-config-fetcher/main/configs/proxy_configs_tested.txt",
        "https://raw.githubusercontent.com/sakha1370/OpenRay/main/output/kind/hysteria2.txt",
        "https://raw.githubusercontent.com/sakha1370/OpenRay/main/output/kind/ss.txt",
        "https://raw.githubusercontent.com/sakha1370/OpenRay/main/output/kind/vless.txt",
        "https://raw.githubusercontent.com/sakha1370/OpenRay/main/output/kind/trojan.txt",
        "https://raw.githubusercontent.com/0xRadikal/Free-v2ray-Configs/main/protocols/hysteria2.txt",
        "https://raw.githubusercontent.com/V2RayRoot/V2RayConfig/refs/heads/main/Config/vless.txt",
        "https://raw.githubusercontent.com/roosterkid/openproxylist/main/V2RAY_RAW.txt",
        "https://raw.githubusercontent.com/Kwinshadow/TelegramV2rayCollector/main/sublinks/mix.txt",
        "https://raw.githubusercontent.com/F0rc3Run/F0rc3Run/main/splitted-by-protocol/shadowsocks.txt",
        // Large hourly collections: many links, fewer of them alive.
        "https://raw.githubusercontent.com/MatinGhanbari/v2ray-configs/main/subscriptions/v2ray/all_sub.txt",
        "https://raw.githubusercontent.com/barry-far/V2ray-Config/main/All_Configs_Sub.txt",
        // Round 32: more lists, picked so every kind has several of its own (checked live 2026-11-25).
        "https://raw.githubusercontent.com/MatinGhanbari/v2ray-configs/main/subscriptions/filtered/subs/hysteria2.txt",
        "https://raw.githubusercontent.com/MatinGhanbari/v2ray-configs/main/subscriptions/filtered/subs/trojan.txt",
        "https://raw.githubusercontent.com/Argh94/V2RayAutoConfig/main/configs/Hysteria2.txt",
        "https://raw.githubusercontent.com/Leon406/SubCrawler/master/sub/share/hysteria2",
        "https://raw.githubusercontent.com/NiREvil/vless/main/sub/SSTime",
        "https://raw.githubusercontent.com/ShatakVPN/ConfigForge-V2Ray/main/configs/all.txt",
        "https://raw.githubusercontent.com/peasoft/NoMoreWalls/master/list_raw.txt",
        "https://raw.githubusercontent.com/ermaozi/get_subscribe/main/subscribe/v2ray.txt",
        "https://raw.githubusercontent.com/barry-far/V2ray-Config/main/Splitted-By-Protocol/trojan.txt",
        "https://raw.githubusercontent.com/barry-far/V2ray-Config/main/Splitted-By-Protocol/ss.txt",
        "https://raw.githubusercontent.com/barry-far/V2ray-Config/main/Splitted-By-Protocol/vmess.txt",
        "https://raw.githubusercontent.com/0xRadikal/Free-v2ray-Configs/main/protocols/trojan.txt",
        "https://raw.githubusercontent.com/sakha1370/OpenRay/main/output/kind/vmess.txt",
        "https://raw.githubusercontent.com/V2RayRoot/V2RayConfig/refs/heads/main/Config/shadowsocks.txt",
        "https://raw.githubusercontent.com/V2RayRoot/V2RayConfig/refs/heads/main/Config/trojan.txt",
        "https://raw.githubusercontent.com/mahdibland/ShadowsocksAggregator/master/Eternity.txt",
        "https://raw.githubusercontent.com/youfoundamin/V2rayCollector/main/mixed_iran.txt",
        "https://raw.githubusercontent.com/10ium/free-config/main/HighSpeed.txt",
        "https://raw.githubusercontent.com/Danialsamadi/v2go/main/AllConfigsSub.txt",
        "https://raw.githubusercontent.com/MhdiTaheri/V2rayCollector_Py/main/sub/Mix/mix.txt",
        "https://raw.githubusercontent.com/coldwater-10/V2ray-Config-Lite/main/All_Configs_Sub.txt",
        "https://raw.githubusercontent.com/Surfboardv2ray/TGParse/main/splitted/mixed",
    )

    private val TELEGRAM_DEFAULTS = listOf(
        "Outline_Vpn", "prrofile_purple", "oneclickvpnkeys", "V2ray_Alpha", "proxy_mtm", "mehrosaboran",
        "V2rayNG_Fast", "vpnfail_v2ray", "ConfigsHUB", "FreeV2rays", "DirectVPN", "v2ray_outlineir",
        // Round 32 (each had links on its public page on 2026-11-25).
        "configV2rayNG", "Farah_VPN", "Hope_Net", "FreakConfig", "v2rayngvpn", "v2rayn2g", "free4allVPN",
        "PrivateVPNs", "VlessConfig", "proxystore11", "foxnt", "DarkVPNpro", "ELiV2RAY", "Outline_ir", "Config_Proxy",
    )

    fun defaultSources(): List<Source> =
        GITHUB_DEFAULTS.map { Source("gh:" + it.hashCode().toUInt().toString(16), SourceType.GITHUB, it, builtin = true) } +
            TELEGRAM_DEFAULTS.map { Source("tg:" + it.lowercase(), SourceType.TELEGRAM, it, builtin = true) }

    // ── state ───────────────────────────────────────────────────────────────────────────────────

    private const val PREFS = "mma_configs_hub"
    private const val KEY_SOURCES = "sources"
    private const val KEY_LAST_REFRESH = "last_refresh"
    private const val FILE = "configs_hub.json"
    /** The library's size limit: working ones are kept, the rest shared fairly between the kinds. */
    private const val MAX_ITEMS = 6_000
    /** How many configs one round tests by default (the rest wait for the next round). */
    private const val TEST_PER_ROUND = 160
    private const val TEST_PARALLEL = 8
    private const val KEY_TEST_COUNT = "test_count"
    private const val KEY_TEST_PARALLEL = "test_parallel"
    private const val KEY_TEST_KINDS = "test_kinds"
    private const val KEY_AUTO_TEST = "auto_test"
    /** A result older than this is tested again before it is trusted. */
    private const val STALE_MS = 6 * 60 * 60_000L
    private const val LOG = "Configs"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var app: Context? = null
    private var job: Job? = null

    private val _sources = MutableStateFlow<List<Source>>(emptyList())
    val sources: StateFlow<List<Source>> = _sources
    private val _items = MutableStateFlow<List<Item>>(emptyList())
    val items: StateFlow<List<Item>> = _items
    private val _status = MutableStateFlow<Status>(Status.Idle)
    val status: StateFlow<Status> = _status

    val busy: Boolean get() = job?.isActive == true

    fun init(context: Context) {
        if (app != null) return
        synchronized(this) {
            if (app != null) return
            val a = context.applicationContext
            app = a
            _sources.value = loadSources(a)
            _items.value = loadItems(a)
            _settings.value = loadSettings(a)
        }
    }

    fun lastRefresh(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_LAST_REFRESH, 0)

    // ── the user's test settings (Round 32) ─────────────────────────────────────────────────────

    /** What a round tests and how hard: which kinds (empty = all), how many, how many at once. */
    data class TestSettings(
        val kinds: Set<Kind> = emptySet(),
        val count: Int = TEST_PER_ROUND,
        val parallel: Int = TEST_PARALLEL,
        /** Test right after a fetch. */
        val autoTest: Boolean = true,
    )

    private val _settings = MutableStateFlow(TestSettings())
    val settings: StateFlow<TestSettings> = _settings

    private fun loadSettings(a: Context): TestSettings {
        val p = a.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val kinds = p.getString(KEY_TEST_KINDS, "").orEmpty().split(',').mapNotNull { n -> Kind.entries.firstOrNull { it.name == n } }.toSet()
        return TestSettings(
            kinds = kinds,
            count = p.getInt(KEY_TEST_COUNT, TEST_PER_ROUND).coerceIn(10, 2_000),
            parallel = p.getInt(KEY_TEST_PARALLEL, TEST_PARALLEL).coerceIn(1, 32),
            autoTest = p.getBoolean(KEY_AUTO_TEST, true),
        )
    }

    fun updateSettings(context: Context, f: (TestSettings) -> TestSettings) {
        init(context)
        val n = f(_settings.value)
        _settings.value = n
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_TEST_KINDS, n.kinds.joinToString(",") { it.name })
            .putInt(KEY_TEST_COUNT, n.count).putInt(KEY_TEST_PARALLEL, n.parallel)
            .putBoolean(KEY_AUTO_TEST, n.autoTest).apply()
    }

    // ── sources ─────────────────────────────────────────────────────────────────────────────────

    /**
     * A source line as the user typed it -> a source, or null when it is neither a Telegram
     * channel nor a web address. `github.com/<o>/<r>/blob/<b>/<path>` becomes its raw file; a bare
     * `github.com/<o>/<r>` is refused, because a repo page carries no configs of its own.
     */
    fun parseSource(raw: String): Source? {
        val s = raw.trim().removePrefix("«").removeSuffix("»").trim()
        if (s.isEmpty()) return null
        HunterEngine.telegramName(s)?.let { ch ->
            return Source("tg:" + ch.lowercase(), SourceType.TELEGRAM, ch, builtin = false)
        }
        // A private invite, internal group link, or unsupported Telegram URL must not be saved
        // as a generic web source: it cannot expose messages to an unauthenticated preview.
        val sourceHost = runCatching { java.net.URI(if (s.contains("://")) s else "https://$s").host?.lowercase() }.getOrNull()
        if (sourceHost in setOf("t.me", "www.t.me", "telegram.me", "www.telegram.me") || s.startsWith("tg://", true)) return null
        val url = if (s.startsWith("http://") || s.startsWith("https://")) s else "https://$s"
        val parsed = runCatching { java.net.URI(url) }.getOrNull() ?: return null
        val host = parsed.host?.lowercase() ?: return null
        if (!host.contains('.')) return null
        val fixed = when (host) {
            "github.com", "www.github.com" -> {
                val parts = parsed.path.trim('/').split('/')
                // owner/repo/(blob|raw)/branch/path...
                if (parts.size >= 5 && (parts[2] == "blob" || parts[2] == "raw")) {
                    "https://raw.githubusercontent.com/${parts[0]}/${parts[1]}/${parts.drop(3).joinToString("/")}"
                } else return null
            }
            else -> url
        }
        val type = if (host.endsWith("githubusercontent.com") || host.startsWith("github.com") || host.endsWith("github.com") ||
            host == "cdn.jsdelivr.net") SourceType.GITHUB else SourceType.URL
        return Source((if (type == SourceType.GITHUB) "gh:" else "url:") + fixed.hashCode().toUInt().toString(16), type, fixed, builtin = false)
    }

    /** Adds the user's source; false when it was not understood or is already there. */
    fun addSource(context: Context, raw: String): Boolean {
        init(context)
        val src = parseSource(raw) ?: return false
        val now = _sources.value
        if (now.any { it.id == src.id || it.value.equals(src.value, ignoreCase = true) }) return false
        _sources.value = now + src
        saveSources(context)
        return true
    }

    fun setEnabled(context: Context, id: String, on: Boolean) {
        init(context)
        _sources.value = _sources.value.map { if (it.id == id) it.copy(enabled = on) else it }
        saveSources(context)
    }

    /** Every source (or every one of [type]) on or off at once. */
    fun setAllEnabled(context: Context, on: Boolean, type: SourceType? = null) {
        init(context)
        _sources.value = _sources.value.map { if (type == null || it.type == type || (type == SourceType.GITHUB && it.type == SourceType.URL)) it.copy(enabled = on) else it }
        saveSources(context)
    }

    /** The user's own are removed; a built-in one can only be switched off. */
    fun removeSource(context: Context, id: String) {
        init(context)
        _sources.value = _sources.value.filterNot { it.id == id && !it.builtin }
        saveSources(context)
    }

    /** Built-in sources back on, the user's own kept. */
    fun restoreDefaults(context: Context) {
        init(context)
        val mine = _sources.value.filter { !it.builtin }
        val old = _sources.value.associateBy { it.id }
        _sources.value = defaultSources().map { d -> old[d.id]?.copy(enabled = true) ?: d } + mine
        saveSources(context)
    }

    // ── what the other methods take ─────────────────────────────────────────────────────────────

    /** Links of [kind] for another engine: working ones (fastest first), then untested recent ones. */
    fun links(context: Context, kind: Kind, untested: Int = 40): List<String> {
        init(context)
        val all = _items.value.filter { it.kind == kind }
        return all.filter { it.working }.sortedBy { it.delay }.map { it.uri } +
            all.filter { it.delay == 0 }.sortedByDescending { it.foundAt }.take(untested).map { it.uri }
    }

    /**
     * Quick Connect's candidates: [base] (its pool and saved list) plus up to [extra] configs seen
     * working here in the last [STALE_MS], fastest first. Ids carry [QUICK_ID_PREFIX].
     */
    fun quickCandidates(context: Context, base: List<Pair<String, String>>, extra: Int = 12): List<Pair<String, String>> {
        init(context)
        val known = base.mapTo(HashSet()) { it.second }
        val now = System.currentTimeMillis()
        val mine = _items.value.asSequence()
            .filter { it.working && now - it.testedAt < STALE_MS && it.kind != Kind.HY2 && it.uri !in known }
            .sortedBy { it.delay }
            .take(extra)
            .map { (QUICK_ID_PREFIX + it.key) to it.uri }
            .toList()
        return base + mine
    }

    // ── refresh and test ────────────────────────────────────────────────────────────────────────

    /**
     * Fetch every enabled source -- or only [onlySources] (the «فقط از این منبع» button, on or off) --
     * merge, then (when [test]) test a round. A fetch of chosen sources tests only what they carry.
     */
    fun refreshAsync(test: Boolean = _settings.value.autoTest, onlySources: Set<String>? = null): Job? {
        val a = app ?: return null
        if (busy) return job
        return scope.launch {
            try {
                refresh(a, onlySources)
                if (test) testRound(a, TestMode.UNTESTED, sources = onlySources)
            } catch (e: kotlinx.coroutines.CancellationException) {
                _status.value = Status.Idle
                throw e
            } catch (e: Exception) {
                _status.value = Status.Done(tr("خطا: ", "Error: ") + (e.message ?: e.javaClass.simpleName))
            }
        }.also { job = it }
    }

    /** Which configs a round picks. */
    enum class TestMode { SMART, UNTESTED, WORKING, DEAD, ALL }

    /**
     * Test without fetching. [keys] tests exactly those configs (the «تست همین‌ها» button: whatever
     * the filters show); otherwise [mode] picks from the library, limited to [sources] and to the
     * kinds chosen in the settings.
     */
    fun testAsync(mode: TestMode = TestMode.SMART, keys: Collection<String>? = null, sources: Set<String>? = null): Job? {
        val a = app ?: return null
        if (busy) return job
        return scope.launch {
            try {
                testRound(a, mode, keys = keys?.toHashSet(), sources = sources)
            } catch (e: kotlinx.coroutines.CancellationException) {
                _status.value = Status.Idle
                throw e
            }
        }.also { job = it }
    }

    fun stop() {
        job?.cancel()
        job = null
        _status.value = Status.Idle
    }

    private suspend fun refresh(a: Context, only: Set<String>? = null) = coroutineScope {
        val list = if (only != null) _sources.value.filter { it.id in only } else _sources.value.filter { it.enabled }
        if (list.isEmpty()) {
            _status.value = Status.Done(tr("هیچ منبعی روشن نیست", "No source is on"))
            return@coroutineScope
        }
        val done = AtomicInteger(0)
        _status.value = Status.Fetching(0, list.size)
        val gate = Semaphore(4)
        val results = list.map { src ->
            async(Dispatchers.IO) {
                gate.withPermit {
                    val r = runCatching { fetchSource(a, src) }.getOrElse { Result.failure(it) }
                    _status.value = Status.Fetching(done.incrementAndGet(), list.size)
                    src to r
                }
            }
        }.awaitAll()
        val now = System.currentTimeMillis()
        val byKey = LinkedHashMap<String, Item>()
        _items.value.forEach { byKey[it.key] = it }
        var fresh = 0
        val updatedSources = _sources.value.associateBy { it.id }.toMutableMap()
        for ((src, r) in results) {
            val links = r.getOrNull()
            if (links == null) {
                val why = r.exceptionOrNull()?.message ?: tr("جواب نداد", "no answer")
                updatedSources[src.id] = src.copy(lastError = why.take(80))
                com.mlmvpn.scanner.engines.gst.GstLog.w(LOG, "${src.label}: $why")
                continue
            }
            updatedSources[src.id] = src.copy(lastCount = links.size, lastOk = now, lastError = null)
            com.mlmvpn.scanner.engines.gst.GstLog.i(LOG, "${src.label}: ${links.size} links")
            for (uri in links) {
                val kind = Kind.of(uri) ?: continue
                val k = keyOf(uri)
                val old = byKey[k]
                if (old == null) {
                    byKey[k] = Item(uri, kind, nameOf(uri), setOf(src.id), now)
                    fresh++
                } else if (src.id !in old.sources) {
                    byKey[k] = old.copy(sources = old.sources + src.id)
                }
            }
        }
        _sources.value = _sources.value.map { updatedSources[it.id] ?: it }
        saveSources(a)
        _items.value = trim(byKey.values.toList())
        saveItems(a)
        a.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(KEY_LAST_REFRESH, now).apply()
        val failed = results.count { it.second.isFailure }
        _status.value = Status.Done(tr(
            "$fresh کانفیگ تازه · ${_items.value.size} در کل" + if (failed > 0) " · $failed منبع جواب نداد" else "",
            "$fresh new · ${_items.value.size} in all" + if (failed > 0) " · $failed sources failed" else "",
        ))
    }

    /**
     * One round: working-but-stale first (keep the good ones honest), then the newest untested,
     * then old dead ones a second chance. Real requests through a real core, [TEST_PARALLEL] at once.
     */
    private suspend fun testRound(
        a: Context,
        mode: TestMode,
        keys: Set<String>? = null,
        sources: Set<String>? = null,
    ) = coroutineScope {
        val now = System.currentTimeMillis()
        val set = _settings.value
        val all = if (keys != null) _items.value.filter { it.key in keys } else _items.value.filter { item ->
            (set.kinds.isEmpty() || item.kind in set.kinds) && (sources == null || item.sources.any { it in sources })
        }
        val queue = when {
            mode == TestMode.UNTESTED -> all.filter { UntestedPolicy.eligible(it.delay, it.testedAt) }.sortedByDescending { it.foundAt }
            keys != null -> all.sortedWith(compareBy({ if (it.delay == 0) 0 else 1 }, { -it.foundAt }))
            mode == TestMode.WORKING -> all.filter { it.working }.sortedBy { it.delay }
            mode == TestMode.DEAD -> all.filter { it.dead }.sortedByDescending { it.foundAt }
            mode == TestMode.ALL -> all.sortedByDescending { it.foundAt }
            else -> fair(
                all.filter { it.working && now - it.testedAt > STALE_MS / 6 }.sortedBy { it.delay } +
                    all.filter { UntestedPolicy.eligible(it.delay, it.testedAt) }.sortedByDescending { it.foundAt } +
                    all.filter { it.dead && now - it.testedAt > STALE_MS }.sortedByDescending { it.foundAt },
                set.count,
            )
        }.take(set.count)
        if (queue.isEmpty()) {
            _status.value = Status.Done(tr("چیزی برای تست نمانده", "Nothing left to test"))
            return@coroutineScope
        }
        val done = AtomicInteger(0)
        val working = AtomicInteger(0)
        val tested = AtomicInteger(0)
        _status.value = Status.Testing(0, queue.size, 0)
        val gate = Semaphore(set.parallel)
        queue.map { item ->
            async(Dispatchers.IO) {
                gate.withPermit {
                    // A row may have been tested independently while waiting for a permit.
                    if (mode == TestMode.UNTESTED && _items.value.none { it.key == item.key && UntestedPolicy.eligible(it.delay, it.testedAt) }) {
                        _status.value = Status.Testing(done.incrementAndGet(), queue.size, working.get())
                        return@withPermit
                    }
                    val ms = try { com.mlmvpn.scanner.quick.QuickScanner.measure(a, item.uri) }
                        catch (e: kotlinx.coroutines.CancellationException) { throw e }
                        catch (e: Exception) { -1 }
                    tested.incrementAndGet()
                    if (ms > 0) working.incrementAndGet()
                    update(item.key) { it.copy(delay = if (ms > 0) ms else -1, testedAt = System.currentTimeMillis()) }
                    _status.value = Status.Testing(done.incrementAndGet(), queue.size, working.get())
                }
            }
        }.awaitAll()
        saveItems(a)
        com.mlmvpn.scanner.engines.gst.GstLog.i(LOG, "tested ${tested.get()}: ${working.get()} working")
        _status.value = Status.Done(tr(
            "${tested.get()} تست شد · ${working.get()} سالم",
            "${tested.get()} tested · ${working.get()} working",
        ))
    }

    /** One config, tested now (the row's own button). */
    fun testOneAsync(context: Context, key: String) {
        init(context)
        val a = app ?: return
        val item = _items.value.firstOrNull { it.key == key } ?: return
        scope.launch {
            val ms = runCatching { com.mlmvpn.scanner.quick.QuickScanner.measure(a, item.uri) }.getOrDefault(-1)
            update(key) { it.copy(delay = if (ms > 0) ms else -1, testedAt = System.currentTimeMillis()) }
            saveItems(a)
        }
    }

    fun remove(context: Context, key: String) {
        init(context)
        _items.value = _items.value.filterNot { it.key == key }
        saveItems(context)
    }

    /** Drops every config tested dead; returns how many. */
    fun removeDead(context: Context): Int {
        init(context)
        val before = _items.value.size
        _items.value = _items.value.filterNot { it.dead }
        saveItems(context)
        return before - _items.value.size
    }

    fun clearAll(context: Context) {
        init(context)
        _items.value = emptyList()
        saveItems(context)
    }

    private fun update(key: String, f: (Item) -> Item) {
        synchronized(this) {
            _items.value = _items.value.map { if (it.key == key) f(it) else it }
        }
    }

    // ── fetching ────────────────────────────────────────────────────────────────────────────────

    /** The URLs to try for a source, in order: GitHub raw, then its jsDelivr copy. */
    internal fun urlsOf(src: Source): List<String> = when (src.type) {
        SourceType.TELEGRAM -> listOf("https://t.me/s/${src.value}")
        SourceType.URL -> listOf(src.value)
        SourceType.GITHUB -> {
            val m = Regex("""^https://raw\.githubusercontent\.com/([^/]+)/([^/]+)/(?:refs/heads/)?([^/]+)/(.+)$""").find(src.value)
            if (m != null) {
                val (o, r, b, p) = m.destructured
                listOf(src.value, "https://cdn.jsdelivr.net/gh/$o/$r@$b/$p")
            } else listOf(src.value)
        }
    }

    private fun fetchSource(a: Context, src: Source): Result<List<String>> {
        var lastError: String? = null
        for (url in urlsOf(src)) {
            val body = runCatching { get(a, url) }.onFailure { lastError = it.message }.getOrNull() ?: continue
            // Argo bridge blocks and falcon domains posted on the same pages go to Argo's pool (Round 32).
            // Bridges only: a lone domain line in a config channel is not a falcon.
            if (src.type == SourceType.TELEGRAM && body.contains("ARGO VPN BRIDGE BLOCK", ignoreCase = true)) runCatching {
                val argo = com.mlmvpn.scanner.engines.argo.ArgoPool
                argo.init(a)
                argo.absorbText(argo.telegramText(body), "cfg:" + src.id, falcons = false)
            }
            val links = if (src.type == SourceType.TELEGRAM) {
                if (!body.contains("tgme_widget_message") && !body.contains("data-post=")) {
                    lastError = tr("پیش‌نمایش عمومی در دسترس نیست؛ گروه خصوصی یا لینک دعوت خوانده نمی‌شود", "Public preview unavailable; private groups and invite links cannot be read")
                    continue
                }
                val found = HunterEngine.extractTelegramLinks(body).toMutableList()
                var before = HunterEngine.oldestTelegramPost(body, src.value)
                // Preview pages normally contain only the newest posts. Read at most two older
                // pages; if an older page fails, retain the configs already found.
                repeat(2) {
                    val cursor = before ?: return@repeat
                    val older = runCatching { get(a, "https://t.me/s/${src.value}?before=$cursor") }.getOrNull()
                        ?: run { before = null; return@repeat }
                    found += HunterEngine.extractTelegramLinks(older)
                    before = HunterEngine.oldestTelegramPost(older, src.value)?.takeIf { it < cursor }
                }
                found
            } else HunterEngine.harvestPage(body)
            return Result.success(links.map { cleanLink(it) }.filter { Kind.of(it) != null }.distinct())
        }
        return Result.failure(Exception(lastError ?: tr("جواب نداد", "no answer")))
    }

    /** Straight, or through the app's running tunnel when one is up (UpdateNet decides). */
    private fun get(a: Context, url: String): String? {
        val client = com.mlmvpn.scanner.update.UpdateNet.client(a, connectSeconds = 12, readSeconds = 30)
        val req = Request.Builder().url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 13; MMA) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36")
            .build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw Exception("HTTP ${r.code}")
            val body = r.body ?: return null
            // A ceiling: the largest list is ~2 MB, and a phone has no business reading 20.
            if (body.contentLength() > 12L * 1024 * 1024) throw Exception(tr("فایل خیلی بزرگ است", "file too large"))
            return body.string()
        }
    }

    // ── pure helpers ────────────────────────────────────────────────────────────────────────────

    /** A link without the HTML or Telegram junk a channel post leaves on its end. */
    fun cleanLink(raw: String): String = raw.trim().trimEnd('.', ',', ';', '!', '?', ')', ']', '}', '،', '…')

    /** The identity of a config: the link without its name (the same server under two names is one). */
    fun keyOf(uri: String): String {
        val noName = uri.substringBefore('#').trim()
        return noName.hashCode().toUInt().toString(16) + noName.length.toString(16)
    }

    /** A short display name: the link's own #name, else its host. */
    fun nameOf(uri: String): String {
        val frag = uri.substringAfter('#', "")
        if (frag.isNotBlank()) return runCatching { java.net.URLDecoder.decode(frag.replace("+", "%2B"), "UTF-8") }.getOrDefault(frag).take(48)
        val kind = Kind.of(uri)
        if (kind == Kind.VMESS) {
            runCatching {
                val json = String(android.util.Base64.decode(uri.substringAfter("://").trim(), android.util.Base64.DEFAULT))
                JSONObject(json).optString("ps").takeIf { it.isNotBlank() }?.let { return it.take(48) }
            }
        }
        val rest = uri.substringAfter("://").substringBefore('?').substringBefore('#')
        return rest.substringAfter('@').substringBeforeLast(':').take(48).ifBlank { kind?.label ?: "config" }
    }

    /**
     * The first [n] of [queue] with every kind given its turn: the kinds take one each in rounds,
     * each in its own order. Without this a round of 160 was all VLESS (3,000 of the 4,000 found)
     * and the other kinds were never tested.
     */
    internal fun fair(queue: List<Item>, n: Int): List<Item> {
        val byKind = queue.groupBy { it.kind }.values.map { ArrayDeque(it) }
        val out = ArrayList<Item>(minOf(n, queue.size))
        while (out.size < n && byKind.any { it.isNotEmpty() }) {
            for (q in byKind) { if (out.size >= n) break; q.removeFirstOrNull()?.let(out::add) }
        }
        return out
    }

    private fun trim(list: List<Item>): List<Item> {
        if (list.size <= MAX_ITEMS) return list
        val working = list.filter { it.working }
        val rest = fair(list.filter { !it.working }.sortedByDescending { it.foundAt }, (MAX_ITEMS - working.size).coerceAtLeast(0))
        return working + rest
    }

    /** Several configs removed at once (the «حذف همین‌ها» button). */
    fun removeKeys(context: Context, keys: Collection<String>): Int {
        init(context)
        val set = keys.toHashSet()
        val before = _items.value.size
        _items.value = _items.value.filterNot { it.key in set }
        saveItems(context)
        return before - _items.value.size
    }

    /**
     * The country a config's name declares with a flag emoji (two regional-indicator letters), as an
     * ISO code ("DE"), or null. Most public lists name their configs this way.
     */
    fun countryOf(name: String): String? {
        val cps = name.codePoints().toArray()
        for (i in 0 until cps.size - 1) {
            val a = cps[i]; val b = cps[i + 1]
            if (a in 0x1F1E6..0x1F1FF && b in 0x1F1E6..0x1F1FF) {
                return String(charArrayOf('A' + (a - 0x1F1E6), 'A' + (b - 0x1F1E6)))
            }
        }
        return null
    }

    /** The flag emoji for an ISO country code. */
    fun flagOf(code: String): String {
        if (code.length != 2) return code
        val sb = StringBuilder()
        code.uppercase().forEach { c -> sb.appendCodePoint(0x1F1E6 + (c - 'A')) }
        return sb.toString()
    }

    // ── storage ─────────────────────────────────────────────────────────────────────────────────

    private fun loadSources(a: Context): List<Source> {
        val raw = a.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_SOURCES, null)
            ?: return defaultSources()
        val saved = runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Source(
                    id = o.getString("id"),
                    type = SourceType.valueOf(o.getString("type")),
                    value = o.getString("value"),
                    builtin = o.optBoolean("builtin"),
                    enabled = o.optBoolean("enabled", true),
                    lastCount = o.optInt("n"),
                    lastOk = o.optLong("ok"),
                    lastError = o.optString("err").takeIf { it.isNotBlank() },
                )
            }
        }.getOrNull() ?: return defaultSources()
        // A built-in source added by a newer version shows up; one this version dropped goes.
        val defaults = defaultSources()
        val savedById = saved.associateBy { it.id }
        return defaults.map { d -> savedById[d.id]?.copy(value = d.value, builtin = true) ?: d } + saved.filter { !it.builtin }
    }

    private fun saveSources(a: Context) {
        val arr = JSONArray()
        _sources.value.forEach { s ->
            arr.put(JSONObject().put("id", s.id).put("type", s.type.name).put("value", s.value)
                .put("builtin", s.builtin).put("enabled", s.enabled).put("n", s.lastCount).put("ok", s.lastOk)
                .put("err", s.lastError ?: ""))
        }
        a.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_SOURCES, arr.toString()).apply()
    }

    private fun loadItems(a: Context): List<Item> = runCatching {
        val f = File(a.filesDir, FILE)
        if (!f.exists()) return emptyList()
        val arr = JSONArray(f.readText())
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            val uri = o.getString("u")
            val kind = Kind.of(uri) ?: return@mapNotNull null
            val src = o.optJSONArray("s")
            Item(
                uri = uri, kind = kind, name = o.optString("n").ifBlank { nameOf(uri) },
                sources = if (src == null) emptySet() else (0 until src.length()).map { src.getString(it) }.toSet(),
                foundAt = o.optLong("f"), delay = o.optInt("d"), testedAt = o.optLong("t"),
            )
        }
    }.getOrDefault(emptyList())

    @Synchronized
    private fun saveItems(a: Context) {
        runCatching {
            val arr = JSONArray()
            _items.value.forEach { it ->
                arr.put(JSONObject().put("u", it.uri).put("n", it.name).put("s", JSONArray(it.sources.toList()))
                    .put("f", it.foundAt).put("d", it.delay).put("t", it.testedAt))
            }
            val f = File(a.filesDir, FILE)
            val tmp = File(a.filesDir, "$FILE.tmp")
            tmp.writeText(arr.toString())
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        }
    }
}
