package com.mlmvpn.scanner.ui.configs

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mlmvpn.scanner.MyVpnService
import com.mlmvpn.scanner.R
import com.mlmvpn.scanner.data.NodeManager
import com.mlmvpn.scanner.engines.configs.ConfigsHub
import com.mlmvpn.scanner.ui.createNodeFromUri
import com.mlmvpn.scanner.ui.mma.MmaAccent
import com.mlmvpn.scanner.ui.mma.MmaAmber
import com.mlmvpn.scanner.ui.mma.MmaCard
import com.mlmvpn.scanner.ui.mma.MmaChip
import com.mlmvpn.scanner.ui.mma.MmaGreen
import com.mlmvpn.scanner.ui.mma.MmaNote
import com.mlmvpn.scanner.ui.mma.MmaPrimary
import com.mlmvpn.scanner.ui.mma.MmaProgress
import com.mlmvpn.scanner.ui.mma.MmaRed
import com.mlmvpn.scanner.ui.mma.MmaScreen
import com.mlmvpn.scanner.ui.mma.MmaSecondary
import com.mlmvpn.scanner.ui.mma.MmaSky
import com.mlmvpn.scanner.ui.mma.MmaStat
import com.mlmvpn.scanner.ui.mma.MmaSwitch
import com.mlmvpn.scanner.ui.mma.MmaText
import com.mlmvpn.scanner.ui.mma.MmaTextDim
import com.mlmvpn.scanner.ui.mma.MmaTitle
import com.mlmvpn.scanner.ui.mma.MmaToggleRow
import com.mlmvpn.scanner.ui.mma.copyText
import com.mlmvpn.scanner.ui.mma.rememberVpnGate
import com.mlmvpn.scanner.ui.mma.toast
import com.mlmvpn.scanner.ui.theme.iosFieldColors
import com.mlmvpn.scanner.ui.theme.novaSurface
import com.mlmvpn.scanner.utils.tr
import com.mlmvpn.scanner.ui.mma.*

/** The node id a config connected from this screen runs under (ActiveEngines lights «کانفیگز» for it). */
const val CONFIGS_NODE_PREFIX = "configs_"

/** One colour per kind, used on chips and rows alike. */
private fun kindColor(k: ConfigsHub.Kind): Color = when (k) {
    ConfigsHub.Kind.VLESS -> Color(0xFF7C6CFF)
    ConfigsHub.Kind.VMESS -> Color(0xFF4CC9F0)
    ConfigsHub.Kind.TROJAN -> Color(0xFFFF7AB6)
    ConfigsHub.Kind.SS -> Color(0xFFFFB547)
    ConfigsHub.Kind.HY2 -> Color(0xFF2EE59D)
}

private fun kindsOf(s: String): Set<ConfigsHub.Kind> =
    s.split(',').mapNotNull { n -> ConfigsHub.Kind.entries.firstOrNull { it.name == n } }.toSet()

private fun kindsStr(k: Set<ConfigsHub.Kind>) = k.joinToString(",") { it.name }

/**
 * «کانفیگز» (Round 31, redesigned in Round 32): the library [ConfigsHub] keeps -- every free config
 * found on public GitHub lists and Telegram channels, tested with a real core.
 *
 * Round 32 hands the user the controls: which sources to read (each switch, or «فقط همین» to fetch
 * one source alone), which kinds a round tests and how many/how fast, and filters for the list --
 * kinds (several at once), state, source, country, search and sort -- with copy, share, test and
 * delete acting on exactly what the filters show.
 */
@Composable
fun ConfigsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { ConfigsHub.init(context) }
    remember { ConfigsHub.init(context); true }

    val items by ConfigsHub.items.collectAsState()
    val sources by ConfigsHub.sources.collectAsState()
    val status by ConfigsHub.status.collectAsState()
    val settings by ConfigsHub.settings.collectAsState()
    val nodeId by MyVpnService.connectedNodeIdFlow.collectAsState()
    val phase by MyVpnService.connectionPhaseFlow.collectAsState()

    // View filters (saved across rotation / tab switches).
    var kindSel by rememberSaveable { mutableStateOf("") }
    var show by rememberSaveable { mutableStateOf("all") }
    var srcSel by rememberSaveable { mutableStateOf<String?>(null) }
    var country by rememberSaveable { mutableStateOf<String?>(null) }
    var sort by rememberSaveable { mutableStateOf("smart") }
    var query by rememberSaveable { mutableStateOf("") }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var panel by rememberSaveable { mutableStateOf<String?>(null) }
    var srcType by rememberSaveable { mutableStateOf("all") }
    var newSource by rememberSaveable { mutableStateOf("") }
    var limit by rememberSaveable { mutableStateOf(150) }
    val vpnGate = rememberVpnGate()
    val kinds = kindsOf(kindSel)

    val busy = status is ConfigsHub.Status.Fetching || status is ConfigsHub.Status.Testing
    val working = items.count { it.working }
    val dead = items.count { it.dead }
    val untested = items.count { com.mlmvpn.scanner.engines.configs.UntestedPolicy.eligible(it.delay, it.testedAt) }

    // On the first visit, or when the last fetch is a day old, the library fills itself.
    LaunchedEffect(Unit) {
        val age = System.currentTimeMillis() - ConfigsHub.lastRefresh(context)
        if (!ConfigsHub.busy && (ConfigsHub.items.value.isEmpty() || age > 24 * 60 * 60_000L)) ConfigsHub.refreshAsync()
    }

    fun connect(item: ConfigsHub.Item) = vpnGate {
        val intent = Intent(context, MyVpnService::class.java).apply {
            putExtra("NODE_URI", item.uri)
            putExtra("NODE_ID", CONFIGS_NODE_PREFIX + item.key)
            putExtra("MTU_PROFILE", com.mlmvpn.scanner.utils.NetworkSettings.Method.V2RAY.id)
            putExtra("PROXY_MODE", com.mlmvpn.scanner.utils.NetworkSettings.proxyMode(context))
            putExtra("LOCAL_PORT", com.mlmvpn.scanner.utils.LocalPort.getString(context))
        }
        com.mlmvpn.scanner.utils.SafeStart.service(context, intent)
        toast(context, tr("در حال اتصال به ${item.name}…", "Connecting to ${item.name}…"))
    }

    // Everything the filters let through (the actions act on all of it); the list draws [limit].
    val filtered = remember(items, kindSel, show, srcSel, country, sort, query) {
        val q = query.trim().lowercase()
        val src = srcSel
        val cc = country
        val seq = items.asSequence()
            .filter { kinds.isEmpty() || it.kind in kinds }
            .filter {
                when (show) {
                    "ok" -> it.working
                    "new" -> com.mlmvpn.scanner.engines.configs.UntestedPolicy.eligible(it.delay, it.testedAt)
                    "dead" -> it.dead
                    else -> true
                }
            }
            .filter { src == null || src in it.sources }
            .filter { cc == null || ConfigsHub.countryOf(it.name) == cc }
            .filter { q.isEmpty() || it.name.lowercase().contains(q) || it.uri.lowercase().contains(q) }
        when (sort) {
            "ping" -> seq.sortedWith(compareBy({ if (it.working) 0 else 1 }, { if (it.working) it.delay else Int.MAX_VALUE }))
            "new" -> seq.sortedByDescending { it.foundAt }
            "name" -> seq.sortedBy { it.name.lowercase() }
            else -> seq.sortedWith(compareBy({ if (it.working) 0 else if (it.delay == 0) 1 else 2 }, { if (it.working) it.delay else 0 }, { -it.foundAt }))
        }.toList()
    }
    val shown = filtered.take(limit)
    val countries = remember(items) {
        items.mapNotNull { ConfigsHub.countryOf(it.name) }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(24)
    }
    val anyFilter = kinds.isNotEmpty() || show != "all" || srcSel != null || country != null || query.isNotBlank()

    MmaScreen(title = tr("کانفیگز", "Configs"), onBack = onBack, guideId = "configs") {
        // ── Round 35: connect · counts · connection · chart, then settings, then the list ─────────
        item {
            val mine = nodeId?.startsWith(CONFIGS_NODE_PREFIX) == true
            val heroPhase = when {
                mine && phase == MyVpnService.Phase.CONNECTED -> HeroPhase.UP
                mine && phase == MyVpnService.Phase.CONNECTING -> HeroPhase.BUSY
                mine && phase == MyVpnService.Phase.FAILED -> HeroPhase.FAIL
                else -> HeroPhase.IDLE
            }
            val current = if (mine) items.firstOrNull { CONFIGS_NODE_PREFIX + it.key == nodeId } else null
            EngineTop(
                phase = heroPhase,
                title = heroTitle(heroPhase, current?.name?.take(40) ?: tr("کانفیگز", "Configs")),
                detail = when (heroPhase) {
                    HeroPhase.IDLE -> if (working > 0) tr("سریع‌ترین کانفیگ سالم وصل می‌شود ($working سالم)", "The fastest working config is connected ($working working)")
                        else tr("هنوز کانفیگ سالمی نیست؛ با «اتصال» دریافت و تست شروع می‌شود", "No working config yet; Connect starts a fetch and test")
                    HeroPhase.UP -> current?.let { "${it.kind.label} · ${it.delay} ms" }
                    else -> null
                },
                accent = MmaAccent,
                primaryLabel = heroButton(heroPhase),
                onPrimary = {
                    if (heroPhase == HeroPhase.UP || heroPhase == HeroPhase.BUSY) {
                        com.mlmvpn.scanner.data.VpnSwitch.stopAll(context)
                    } else {
                        val best = items.filter { it.working }.minByOrNull { it.delay }
                        if (best != null) connect(best)
                        else {
                            if (!busy) ConfigsHub.refreshAsync()
                            toast(context, tr("در حال دریافت و تست؛ وقتی کانفیگ سالم پیدا شد دوباره «اتصال» را بزنید", "Fetching and testing; tap Connect again once a working config is found"))
                        }
                    }
                },
                stats = listOf(
                    EngineStat(working.toString(), tr("سالم", "Working"), MmaGreen) { show = if (show == "ok") "all" else "ok" },
                    EngineStat(untested.toString(), tr("تست‌نشده", "Untested"), MmaAmber) { show = if (show == "new") "all" else "new" },
                    EngineStat(dead.toString(), tr("خراب", "Dead"), MmaRed) { show = if (show == "dead") "all" else "dead" },
                    EngineStat(items.size.toString(), tr("همه", "All"), MmaSky) { show = "all" },
                ),
                live = heroPhase == HeroPhase.UP,
                badge = "CFG",
            )
        }
        item { SettingsSectionTitle() }
        // ── summary and the one button ───────────────────────────────────────────────────────
        item {
            MmaCard(accent = MmaAccent) {
                MmaTitle(
                    tr("کانفیگ رایگان برای همهٔ روش‌ها", "Free configs for every method"),
                    tr(
                        "از ${sources.count { it.type != ConfigsHub.SourceType.TELEGRAM }} فهرست گیت‌هاب و ${sources.count { it.type == ConfigsHub.SourceType.TELEGRAM }} کانال تلگرام جمع می‌شوند و هر کدام با یک هستهٔ واقعی تست می‌شود. سالم‌ها خودکار به «اتصال سریع» و «هیستریا ۲» هم می‌رسند و پل‌های آرگو به «آرگو». هیچ سرور MMA در کار نیست.",
                        "Collected from ${sources.count { it.type != ConfigsHub.SourceType.TELEGRAM }} GitHub lists and ${sources.count { it.type == ConfigsHub.SourceType.TELEGRAM }} Telegram channels, each tested with a real core. Working ones also feed Quick Connect and Hysteria 2, Argo bridges go to Argo. No MMA server is involved.",
                    ),
                )
                Spacer(Modifier.height(12.dp))
                when (val s = status) {
                    is ConfigsHub.Status.Fetching -> MmaProgress(tr("دریافت از منابع: ${s.done} از ${s.total}", "Fetching sources: ${s.done} of ${s.total}"), s.done, s.total)
                    is ConfigsHub.Status.Testing -> MmaProgress(tr("تست: ${s.done} از ${s.total} — ${s.working} سالم", "Testing: ${s.done} of ${s.total} — ${s.working} working"), s.done, s.total, MmaGreen)
                    is ConfigsHub.Status.Done -> Text(s.message, fontSize = 12.5.sp, color = MmaTextDim)
                    ConfigsHub.Status.Idle -> {
                        val last = ConfigsHub.lastRefresh(context)
                        if (last > 0) Text(tr("آخرین دریافت: ", "Last fetched: ") + ago(last), fontSize = 12.5.sp, color = MmaTextDim)
                    }
                }
                Spacer(Modifier.height(12.dp))
                MmaPrimary(
                    if (busy) tr("توقف", "Stop") else if (settings.autoTest) tr("دریافت و تست", "Fetch and test") else tr("دریافت", "Fetch"),
                    connected = busy,
                ) { if (busy) ConfigsHub.stop() else ConfigsHub.refreshAsync() }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MmaSecondary(tr("تست یک دور", "Test a round"), enabled = !busy && items.isNotEmpty(), modifier = Modifier.weight(1f)) {
                        ConfigsHub.testAsync()
                    }
                    MmaSecondary(tr("حذف خراب‌ها", "Remove dead"), enabled = !busy && dead > 0, modifier = Modifier.weight(1f)) {
                        val n = ConfigsHub.removeDead(context)
                        toast(context, tr("$n کانفیگ خراب حذف شد", "$n dead configs removed"))
                    }
                }
                Spacer(Modifier.height(8.dp))
                val testKinds = if (settings.kinds.isEmpty()) tr("همهٔ نوع‌ها", "all kinds") else settings.kinds.joinToString("، ") { it.label }
                Text(
                    tr("هر دور: ${settings.count} کانفیگ · ${settings.parallel} هم‌زمان · $testKinds", "Each round: ${settings.count} configs · ${settings.parallel} at once · $testKinds"),
                    fontSize = 11.5.sp, color = MmaTextDim,
                )
            }
        }

        // ── the two panels: test settings, sources ───────────────────────────────────────────
        item {
            Row(
                Modifier.fillMaxWidth().novaSurface(RoundedCornerShape(999.dp)).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Segment(tr("تنظیمات تست", "Test settings"), panel == "test", Modifier.weight(1f)) { panel = if (panel == "test") null else "test" }
                Segment(
                    tr("منابع ${sources.count { it.enabled }}/${sources.size}", "Sources ${sources.count { it.enabled }}/${sources.size}"),
                    panel == "src", Modifier.weight(1f),
                ) { panel = if (panel == "src") null else "src" }
            }
        }

        if (panel == "test") item {
            MmaCard {
                MmaTitle(tr("کدام نوع‌ها تست شوند", "Which kinds to test"), tr("چند تا را با هم انتخاب کنید؛ هیچ‌کدام یعنی همه.", "Pick one or several; none means all."))
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MmaChip(tr("همه", "All"), settings.kinds.isEmpty()) { ConfigsHub.updateSettings(context) { it.copy(kinds = emptySet()) } }
                    ConfigsHub.Kind.entries.forEach { k ->
                        MmaChip(k.label, k in settings.kinds, kindColor(k)) {
                            ConfigsHub.updateSettings(context) { s -> s.copy(kinds = if (k in s.kinds) s.kinds - k else s.kinds + k) }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                MmaTitle(tr("چند کانفیگ در هر دور", "Configs per round"))
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(50, 100, 160, 300, 500, 1000).forEach { n ->
                        MmaChip(n.toString(), settings.count == n) { ConfigsHub.updateSettings(context) { it.copy(count = n) } }
                    }
                }
                Spacer(Modifier.height(14.dp))
                MmaTitle(tr("چند تا هم‌زمان", "How many at once"), tr("بیشتر سریع‌تر است ولی گوشی و اینترنت را بیشتر درگیر می‌کند.", "More is faster but works the phone and the line harder."))
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(2, 4, 8, 12, 16, 24).forEach { n ->
                        MmaChip(n.toString(), settings.parallel == n, MmaSky) { ConfigsHub.updateSettings(context) { it.copy(parallel = n) } }
                    }
                }
                Spacer(Modifier.height(10.dp))
                MmaToggleRow(
                    tr("تست خودکار بعد از دریافت", "Test right after fetching"),
                    stringResource(R.string.configs_auto_test_untested),
                    checked = settings.autoTest,
                ) { on -> ConfigsHub.updateSettings(context) { it.copy(autoTest = on) } }
                Spacer(Modifier.height(10.dp))
                MmaTitle(tr("تست دوباره", "Test again"))
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MmaChip(tr("فقط تست‌نشده‌ها", "Untested only"), false, MmaAmber) { if (!busy) ConfigsHub.testAsync(ConfigsHub.TestMode.UNTESTED) }
                    MmaChip(tr("سالم‌ها از نو", "Working again"), false, MmaGreen) { if (!busy) ConfigsHub.testAsync(ConfigsHub.TestMode.WORKING) }
                    MmaChip(tr("خراب‌ها، فرصت دوباره", "Dead, once more"), false, MmaRed) { if (!busy) ConfigsHub.testAsync(ConfigsHub.TestMode.DEAD) }
                    MmaChip(tr("همه، تازه‌ترها اول", "All, newest first"), false) { if (!busy) ConfigsHub.testAsync(ConfigsHub.TestMode.ALL) }
                }
            }
        }

        if (panel == "src") {
            item {
                MmaCard {
                    MmaTitle(
                        tr("منابع", "Sources"),
                        tr("کلید هر منبع یعنی «دریافت» آن را بخواند. «فقط همین» یک منبع را تنها دریافت و تست می‌کند.",
                            "A source's switch makes Fetch read it. «Only this» fetches and tests that one source alone."),
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MmaChip(tr("همه", "All"), srcType == "all") { srcType = "all" }
                        MmaChip(tr("گیت‌هاب", "GitHub"), srcType == "gh") { srcType = "gh" }
                        MmaChip(tr("تلگرام", "Telegram"), srcType == "tg", MmaSky) { srcType = "tg" }
                        MmaChip(tr("افزودهٔ من", "Mine"), srcType == "mine", MmaGreen) { srcType = "mine" }
                    }
                    Spacer(Modifier.height(8.dp))
                    val typeFilter = when (srcType) { "gh" -> ConfigsHub.SourceType.GITHUB; "tg" -> ConfigsHub.SourceType.TELEGRAM; else -> null }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MmaSecondary(tr("همه روشن", "All on"), modifier = Modifier.weight(1f)) { ConfigsHub.setAllEnabled(context, true, typeFilter) }
                        MmaSecondary(tr("همه خاموش", "All off"), modifier = Modifier.weight(1f)) { ConfigsHub.setAllEnabled(context, false, typeFilter) }
                    }
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = newSource, onValueChange = { newSource = it }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(), colors = iosFieldColors(),
                        placeholder = { Text(tr("@channel یا لینک فایل گیت‌هاب", "@channel or a GitHub file link"), color = MmaTextDim) },
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.configs_telegram_public_hint), color = MmaTextDim)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MmaSecondary(tr("افزودن منبع", "Add source"), enabled = newSource.isNotBlank(), modifier = Modifier.weight(1f)) {
                            if (ConfigsHub.addSource(context, newSource)) {
                                newSource = ""
                                toast(context, tr("اضافه شد؛ با «دریافت» خوانده می‌شود", "Added; Fetch reads it"))
                            } else {
                                toast(context, tr(
                                    "این منبع شناخته نشد یا از قبل هست. کانال: @name یا t.me/name — گیت‌هاب: لینک خود فایل",
                                    "Not understood or already there. Channel: @name or t.me/name — GitHub: the file's own link",
                                ))
                            }
                        }
                        MmaSecondary(tr("پیش‌فرض‌ها", "Defaults"), modifier = Modifier.weight(1f)) {
                            ConfigsHub.restoreDefaults(context)
                            toast(context, tr("منابع پیش‌فرض برگشتند", "Default sources restored"))
                        }
                    }
                }
            }
            val list = sources.filter {
                when (srcType) {
                    "gh" -> it.type != ConfigsHub.SourceType.TELEGRAM
                    "tg" -> it.type == ConfigsHub.SourceType.TELEGRAM
                    "mine" -> !it.builtin
                    else -> true
                }
            }
            list.forEach { s ->
                item(key = "src:" + s.id) {
                    SourceRow(
                        s,
                        count = items.count { s.id in it.sources },
                        busy = busy,
                        onToggle = { ConfigsHub.setEnabled(context, s.id, it) },
                        onOnly = { ConfigsHub.refreshAsync(onlySources = setOf(s.id)); srcSel = s.id },
                        onShow = { srcSel = if (srcSel == s.id) null else s.id; panel = null },
                        onRemove = { ConfigsHub.removeSource(context, s.id) },
                    )
                }
            }
        }

        item { ListSectionTitle(count = filtered.size) }
        // ── filters ──────────────────────────────────────────────────────────────────────────
        item {
            MmaCard {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), colors = iosFieldColors(),
                    placeholder = { Text(tr("جست‌وجو در نام یا نشانی…", "Search name or address…"), color = MmaTextDim) },
                )
                Spacer(Modifier.height(10.dp))
                Label(tr("نوع (چندتایی)", "Kind (several)"))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MmaChip(tr("همه ${items.size}", "All ${items.size}"), kinds.isEmpty()) { kindSel = "" }
                    ConfigsHub.Kind.entries.forEach { k ->
                        val n = items.count { it.kind == k }
                        if (n > 0) MmaChip("${k.label} $n", k in kinds, kindColor(k)) {
                            kindSel = kindsStr(if (k in kinds) kinds - k else kinds + k)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Label(tr("وضعیت", "State"))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MmaChip(tr("همه", "All"), show == "all") { show = "all" }
                    MmaChip(tr("سالم", "Working"), show == "ok", MmaGreen) { show = "ok" }
                    MmaChip(tr("تست‌نشده", "Untested"), show == "new", MmaAmber) { show = "new" }
                    MmaChip(tr("خراب", "Dead"), show == "dead", MmaRed) { show = "dead" }
                }
                Spacer(Modifier.height(8.dp))
                Label(tr("مرتب‌سازی", "Sort"))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MmaChip(tr("هوشمند", "Smart"), sort == "smart") { sort = "smart" }
                    MmaChip(tr("کمترین پینگ", "Lowest ping"), sort == "ping", MmaGreen) { sort = "ping" }
                    MmaChip(tr("تازه‌ترین", "Newest"), sort == "new", MmaSky) { sort = "new" }
                    MmaChip(tr("نام", "Name"), sort == "name") { sort = "name" }
                }
                if (countries.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Label(tr("کشور (از پرچم نام)", "Country (from the name's flag)"))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MmaChip(tr("همه", "All"), country == null) { country = null }
                        countries.forEach { (c, n) ->
                            MmaChip("${ConfigsHub.flagOf(c)} $c $n", country == c, MmaSky) { country = if (country == c) null else c }
                        }
                    }
                }
                if (srcSel != null) {
                    Spacer(Modifier.height(8.dp))
                    val label = sources.firstOrNull { it.id == srcSel }?.label ?: srcSel.orEmpty()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(tr("فقط از منبع: ", "Only from: "), fontSize = 12.sp, color = MmaTextDim)
                        MmaChip(label.take(38), true, MmaSky) { srcSel = null }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    tr("${filtered.size} کانفیگ با این فیلترها", "${filtered.size} configs match") +
                        (if (anyFilter) "" else tr(" (بدون فیلتر)", " (no filter)")),
                    fontSize = 12.5.sp, color = MmaText, fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MmaSecondary(tr("تست همین‌ها", "Test these"), enabled = !busy && filtered.isNotEmpty(), modifier = Modifier.weight(1f)) {
                        val keys = filtered.take(settings.count).map { it.key }
                        ConfigsHub.testAsync(mode = if (show == "new") ConfigsHub.TestMode.UNTESTED else ConfigsHub.TestMode.SMART, keys = keys)
                        if (filtered.size > settings.count) toast(context, tr("${settings.count} تای اول تست می‌شوند (تنظیمات تست)", "The first ${settings.count} are tested (Test settings)"))
                    }
                    MmaSecondary(tr("کپی همه", "Copy all"), enabled = filtered.isNotEmpty(), modifier = Modifier.weight(1f)) {
                        copyText(context, filtered.joinToString("\n") { it.uri })
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MmaSecondary(tr("اشتراک‌گذاری", "Share"), enabled = filtered.isNotEmpty(), modifier = Modifier.weight(1f)) {
                        val text = filtered.take(2_000).joinToString("\n") { it.uri }
                        runCatching {
                            context.startActivity(
                                Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), tr("اشتراک کانفیگ‌ها", "Share configs"))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }.onFailure { copyText(context, text) }
                    }
                    MmaSecondary(tr("حذف همین‌ها", "Delete these"), enabled = !busy && anyFilter && filtered.isNotEmpty(), modifier = Modifier.weight(1f)) {
                        val n = ConfigsHub.removeKeys(context, filtered.map { it.key })
                        toast(context, tr("$n کانفیگ حذف شد", "$n configs deleted"))
                    }
                }
                if (anyFilter) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        tr("پاک کردن فیلترها", "Clear filters"), fontSize = 12.5.sp, color = MmaSky,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                            kindSel = ""; show = "all"; srcSel = null; country = null; query = ""
                        }.padding(6.dp),
                    )
                }
            }
        }

        if (shown.isEmpty()) {
            item {
                MmaCard {
                    MmaNote(
                        if (items.isEmpty()) tr(
                            "هنوز کانفیگی نیست. «دریافت و تست» را بزنید. اگر تلگرام یا گیت‌هاب روی این اینترنت باز نمی‌شود، اول با یکی از روش‌ها وصل شوید؛ دریافت از داخل همان تونل انجام می‌شود.",
                            "No configs yet. Tap Fetch and test. If Telegram or GitHub does not open on this line, connect with any method first; fetching then goes through that tunnel.",
                        ) else tr("با این فیلترها چیزی نیست.", "Nothing matches these filters."),
                    )
                }
            }
        }

        shown.forEach { cfg ->
            item(key = cfg.key) {
                val connected = nodeId == CONFIGS_NODE_PREFIX + cfg.key && phase == MyVpnService.Phase.CONNECTED
                ConfigRow(
                    item = cfg,
                    expanded = open == cfg.key,
                    connected = connected,
                    onClick = { open = if (open == cfg.key) null else cfg.key },
                    onConnect = { connect(cfg) },
                    onTest = { ConfigsHub.testOneAsync(context, cfg.key) },
                    onCopy = { copyText(context, cfg.uri) },
                    onSave = {
                        val n = NodeManager(context).addNodes(listOf(createNodeFromUri(cfg.uri)), tr("کانفیگز", "Configs"))
                        toast(context, if (n > 0) tr("به فهرست V2Ray اضافه شد", "Added to the V2Ray list") else tr("از قبل در فهرست هست", "Already in the list"))
                    },
                    onDelete = { ConfigsHub.remove(context, cfg.key) },
                )
            }
        }
        if (filtered.size > shown.size) item {
            MmaSecondary(tr("نمایش بیشتر (${filtered.size - shown.size} تای دیگر)", "Show more (${filtered.size - shown.size} more)"), modifier = Modifier.fillMaxWidth()) {
                limit += 150
            }
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(text, fontSize = 11.5.sp, color = MmaTextDim, modifier = Modifier.padding(bottom = 4.dp))
}

@Composable
private fun Segment(text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(999.dp))
            .background(if (selected) MmaAccent.copy(alpha = 0.30f) else Color.Transparent)
            .clickable(onClick = onClick).padding(vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            (if (selected) "▾ " else "▸ ") + text, fontSize = 13.sp, maxLines = 1,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, color = if (selected) Color.White else MmaTextDim,
        )
    }
}

@Composable
private fun SourceRow(
    s: ConfigsHub.Source,
    count: Int,
    busy: Boolean,
    onToggle: (Boolean) -> Unit,
    onOnly: () -> Unit,
    onShow: () -> Unit,
    onRemove: () -> Unit,
) {
    val tg = s.type == ConfigsHub.SourceType.TELEGRAM
    val c = if (tg) MmaSky else MmaAccent
    Row(
        Modifier.fillMaxWidth().novaSurface(RoundedCornerShape(16.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(32.dp).clip(CircleShape).background(c.copy(alpha = if (s.enabled) 0.20f else 0.06f)),
            contentAlignment = Alignment.Center,
        ) { Text(if (tg) "✈" else "⌂", color = if (s.enabled) c else MmaTextDim, fontSize = 14.sp) }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(s.label, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, color = if (s.enabled) MmaText else MmaTextDim)
            val line = when {
                s.lastError != null -> tr("جواب نداد: ", "failed: ") + s.lastError
                s.lastOk > 0 -> tr("${s.lastCount} لینک · $count در کتابخانه · ", "${s.lastCount} links · $count kept · ") + ago(s.lastOk)
                else -> if (s.builtin) tr("پیش‌فرض · هنوز خوانده نشده", "built-in · not read yet") else tr("افزودهٔ شما", "yours")
            }
            Text(line, fontSize = 11.sp, color = if (s.lastError != null) MmaRed else MmaTextDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 2.dp)) {
                Text(tr("فقط همین", "Only this"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    color = if (busy) MmaTextDim else MmaSky,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(enabled = !busy, onClick = onOnly).padding(vertical = 2.dp, horizontal = 2.dp))
                if (count > 0) Text(tr("نمایش کانفیگ‌ها", "Show configs"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MmaGreen,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onShow).padding(vertical = 2.dp, horizontal = 2.dp))
                if (!s.builtin) Text(tr("حذف", "Remove"), fontSize = 12.sp, color = MmaRed,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onRemove).padding(vertical = 2.dp, horizontal = 2.dp))
            }
        }
        MmaSwitch(s.enabled, onChange = onToggle)
    }
}

@Composable
private fun ConfigRow(
    item: ConfigsHub.Item,
    expanded: Boolean,
    connected: Boolean,
    onClick: () -> Unit,
    onConnect: () -> Unit,
    onTest: () -> Unit,
    onCopy: () -> Unit,
    onSave: () -> Unit,
    onDelete: () -> Unit,
) {
    val (color, label) = when {
        connected -> MmaGreen to tr("وصل", "On")
        item.working -> MmaGreen to "${item.delay} ms"
        item.dead -> MmaRed to tr("خراب", "Dead")
        else -> MmaAmber to tr("تست‌نشده", "Untested")
    }
    val kc = kindColor(item.kind)
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth().novaSurface(shape)
            .then(if (connected) Modifier.border(1.5.dp, MmaGreen, shape) else Modifier)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.clip(RoundedCornerShape(8.dp)).background(kc.copy(alpha = 0.18f)).border(1.dp, kc.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 6.dp, vertical = 3.dp),
            ) { Text(shortKind(item.kind), color = kc, fontWeight = FontWeight.Black, fontSize = 10.5.sp) }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(item.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MmaText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    item.kind.label + " · " + tr("${item.sources.size} منبع", "${item.sources.size} sources") +
                        (if (item.testedAt > 0) " · " + ago(item.testedAt) else ""),
                    fontSize = 11.sp, color = MmaTextDim,
                )
            }
            Box(Modifier.size(7.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(6.dp))
            Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = color)
        }
        if (expanded) {
            Spacer(Modifier.height(10.dp))
            Text(
                item.uri.take(140) + if (item.uri.length > 140) "…" else "", fontSize = 10.5.sp, fontFamily = FontFamily.Monospace,
                color = MmaTextDim, maxLines = 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFF0A0907)).padding(8.dp),
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                MmaChip(tr("اتصال", "Connect"), true, MmaGreen, onConnect)
                MmaChip(tr("تست", "Test"), false, onClick = onTest)
                MmaChip(tr("کپی", "Copy"), false, onClick = onCopy)
                MmaChip(tr("به فهرست V2Ray", "To V2Ray list"), false, onClick = onSave)
                MmaChip(tr("حذف", "Delete"), false, MmaRed, onDelete)
            }
        }
    }
}

private fun shortKind(k: ConfigsHub.Kind) = when (k) {
    ConfigsHub.Kind.VLESS -> "VLESS"
    ConfigsHub.Kind.VMESS -> "VMESS"
    ConfigsHub.Kind.TROJAN -> "TROJAN"
    ConfigsHub.Kind.SS -> "SS"
    ConfigsHub.Kind.HY2 -> "HY2"
}

private fun ago(at: Long): String {
    val m = ((System.currentTimeMillis() - at) / 60_000L).coerceAtLeast(0)
    return when {
        m < 1 -> tr("همین حالا", "just now")
        m < 60 -> tr("$m دقیقه پیش", "$m min ago")
        m < 24 * 60 -> tr("${m / 60} ساعت پیش", "${m / 60} h ago")
        else -> tr("${m / (24 * 60)} روز پیش", "${m / (24 * 60)} d ago")
    }
}
