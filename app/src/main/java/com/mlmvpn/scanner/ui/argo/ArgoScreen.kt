package com.mlmvpn.scanner.ui.argo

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
import androidx.compose.foundation.lazy.items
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mlmvpn.scanner.engines.argo.ArgoEngine
import com.mlmvpn.scanner.engines.argo.ArgoPool
import com.mlmvpn.scanner.ui.mma.EngineHero
import com.mlmvpn.scanner.ui.mma.HeroPhase
import com.mlmvpn.scanner.ui.mma.LiveSessionCard
import com.mlmvpn.scanner.ui.mma.TrafficChart
import com.mlmvpn.scanner.ui.mma.SettingsSectionTitle
import com.mlmvpn.scanner.ui.mma.ListSectionTitle
import com.mlmvpn.scanner.ui.mma.MmaAccent
import com.mlmvpn.scanner.ui.mma.MmaAmber
import com.mlmvpn.scanner.ui.mma.MmaCard
import com.mlmvpn.scanner.ui.mma.MmaChip
import com.mlmvpn.scanner.ui.mma.MmaGreen
import com.mlmvpn.scanner.ui.mma.MmaNote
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
import com.mlmvpn.scanner.ui.mma.clipboardText
import com.mlmvpn.scanner.ui.mma.rememberVpnGate
import com.mlmvpn.scanner.ui.mma.toast
import com.mlmvpn.scanner.ui.theme.novaSurface
import com.mlmvpn.scanner.utils.tr
import kotlinx.coroutines.launch

/** Argo's own colour on its page: a warm orange next to the Nova violet. */
private val ArgoColor = Color(0xFFFF9F43)

/**
 * Argo (Round 32 redesign): the live orb and the one button, the pool in numbers, filters by kind
 * and state, every source with its own switch, and the bridge/falcon tools folded away until needed.
 */
@Composable
fun ArgoScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { ArgoEngine.init(context) }
    remember { runCatching { ArgoEngine.init(context) }; true }
    val scope = rememberCoroutineScope()
    val conn by ArgoEngine.conn.collectAsState()
    val log by ArgoEngine.log.collectAsState()
    val pool by ArgoPool.items.collectAsState()
    val sources by ArgoPool.sources.collectAsState()
    val busy by ArgoPool.busy.collectAsState()
    val withVpn = rememberVpnGate()
    var proxyMode by rememberSaveable { mutableStateOf(false) }
    var input by rememberSaveable { mutableStateOf("") }
    var tab by rememberSaveable { mutableStateOf("servers") }
    var kind by rememberSaveable { mutableStateOf("all") }
    var state by rememberSaveable { mutableStateOf("all") }
    var showTools by rememberSaveable { mutableStateOf(false) }
    var cleanIp by rememberSaveable { mutableStateOf(runCatching { ArgoPool.cleanIp }.getOrDefault("")) }
    val connected = conn is ArgoEngine.Conn.Connected
    val connecting = conn is ArgoEngine.Conn.Connecting

    val alive = pool.count { it.ok == true }
    val bridges = pool.count { it.kind == "bridge" }
    val falcons = pool.count { it.kind == "falcon" }
    val publics = pool.count { it.kind == "public" }

    val shown = remember(pool, kind, state) {
        ArgoPool.ranked().asSequence()
            .filter { kind == "all" || it.kind == kind }
            .filter {
                when (state) {
                    "ok" -> it.ok == true
                    "new" -> it.ok == null
                    "bad" -> it.ok == false
                    else -> true
                }
            }
            .take(200).toList()
    }

    fun connect(id: String? = null) {
        if (proxyMode) ArgoEngine.connectAsync(context, id, proxyMode = true)
        else withVpn { ArgoEngine.connectAsync(context, id) }
    }

    MmaScreen(guideId = "argo", title = tr("آرگو", "Argo"), onBack = onBack) {
        // ── the orb and the one button ────────────────────────────────────────────────────────
        item {
            val (phase, title, detail) = when (val c = conn) {
                is ArgoEngine.Conn.Idle -> Triple(HeroPhase.IDLE, tr("آماده", "Ready"),
                    tr("${pool.size} سرور در فهرست · $alive سالم", "${pool.size} servers in the pool · $alive alive"))
                is ArgoEngine.Conn.Connecting -> Triple(HeroPhase.BUSY, tr("در حال اتصال…", "Connecting…"),
                    when (c.step) {
                        "update" -> tr("دریافت فهرست سرورها", "Fetching the server list")
                        "auth" -> tr("احراز هویت با ${c.host} (تلاش ${c.attempt})", "Authenticating with ${c.host} (try ${c.attempt})")
                        else -> tr("راه‌اندازی تونل", "Starting the tunnel")
                    })
                is ArgoEngine.Conn.Connected -> Triple(HeroPhase.UP, tr("وصل", "Connected"), "${kindLabel(c.kind)} · ${c.host} · ${c.ms} ms")
                is ArgoEngine.Conn.Failed -> Triple(HeroPhase.FAIL, tr("ناموفق", "Failed"), c.error)
            }
            EngineHero(
                phase = phase, title = title, detail = detail, accent = ArgoColor,
                primaryLabel = if (connected || connecting) tr("قطع اتصال", "Disconnect") else tr("اتصال خودکار", "Auto connect"),
                onPrimary = { if (connected || connecting) ArgoEngine.disconnectAsync(context) else connect() },
                badge = "A",
            )
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MmaStat(alive.toString(), tr("سالم", "Alive"), MmaGreen, Modifier.weight(1f)) { tab = "servers"; state = "ok" }
                MmaStat(publics.toString(), tr("عمومی", "Public"), MmaSky, Modifier.weight(1f)) { tab = "servers"; kind = "public" }
                MmaStat(bridges.toString(), tr("پل", "Bridges"), ArgoColor, Modifier.weight(1f)) { tab = "servers"; kind = "bridge" }
                MmaStat(falcons.toString(), tr("فالکن", "Falcons"), MmaAccent, Modifier.weight(1f)) { tab = "servers"; kind = "falcon" }
            }
        }
        item { LiveSessionCard(active = connected) }
        item { TrafficChart(active = connected, accent = ArgoColor) }
        item { SettingsSectionTitle() }
        item {
            MmaCard {
                MmaToggleRow(
                    tr("فقط پروکسی (بدون VPN)", "Proxy only (no VPN)"),
                    tr("آرگو فقط یک پروکسی محلی باز می‌کند و VPN گوشی روشن نمی‌شود.", "Argo opens a local proxy only; the phone's VPN stays off."),
                    checked = proxyMode,
                ) { proxyMode = it }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MmaSecondary(tr("به‌روزرسانی فهرست", "Update list"), enabled = busy == null, modifier = Modifier.weight(1f)) {
                        scope.launch { val n = ArgoEngine.update(); toast(context, tr("$n سرور تازه", "$n new servers")) }
                    }
                    MmaSecondary(
                        if (kind == "all" && state == "all") tr("آزمایش همه", "Test all") else tr("آزمایش همین‌ها (${shown.size})", "Test these (${shown.size})"),
                        enabled = busy == null && shown.isNotEmpty(), modifier = Modifier.weight(1f),
                    ) { scope.launch { ArgoPool.test(shown) } }
                }
                busy?.let { b ->
                    Spacer(Modifier.height(10.dp))
                    val m = Regex("""test (\d+)/(\d+)""").find(b)
                    if (m != null) MmaProgress(busyLabel(b), m.groupValues[1].toInt(), m.groupValues[2].toInt(), ArgoColor)
                    else Text(busyLabel(b), fontSize = 13.sp, color = MmaAmber)
                }
            }
        }

        // ── tools: add a bridge/falcon/source, clean IP ───────────────────────────────────────
        item {
            MmaCard {
                Row(Modifier.fillMaxWidth().clickable { showTools = !showTools }, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        MmaTitle(tr("ابزارها", "Tools"), tr("افزودن پل، فالکن یا منبع · آی‌پی تمیز برای فالکن‌ها", "Add a bridge, falcon or source · clean IP for falcons"))
                    }
                    Text(if (showTools) "▲" else "▼", color = MmaTextDim)
                }
                if (showTools) {
                    Spacer(Modifier.height(12.dp))
                    MmaNote(tr("اختیاری است — بدون آن هم آرگو خودش سرور پیدا می‌کند. بلاک «BEGIN ARGO VPN BRIDGE BLOCK»، دامنهٔ فالکن، کانال تلگرام (@name) یا نشانی یک صفحه.",
                        "Optional — Argo finds servers on its own without it. A «BEGIN ARGO VPN BRIDGE BLOCK», a falcon domain, a Telegram channel (@name) or a page URL."))
                    OutlinedTextField(
                        value = input, onValueChange = { input = it }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), minLines = 2, maxLines = 6,
                        colors = com.mlmvpn.scanner.ui.theme.iosFieldColors(),
                    )
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MmaSecondary(tr("چسباندن", "Paste"), modifier = Modifier.weight(1f)) { input = clipboardText(context) }
                        MmaSecondary(tr("افزودن", "Add"), enabled = input.isNotBlank(), modifier = Modifier.weight(1f)) {
                            val t = input.trim()
                            val src = if (!t.contains('\n') && (t.startsWith("@") || t.startsWith("http"))) ArgoPool.addSource(t) else null
                            if (src != null) {
                                toast(context, tr("منبع افزوده شد", "Source added"))
                                scope.launch { ArgoEngine.update() }
                            } else {
                                val a = ArgoPool.absorbText(t)
                                toast(context, tr("${a.bridges} پل، ${a.falcons} فالکن" + (if (a.bad > 0) "، ${a.bad} بلاک خراب" else ""),
                                    "${a.bridges} bridges, ${a.falcons} falcons" + (if (a.bad > 0) ", ${a.bad} bad blocks" else "")))
                            }
                            input = ""
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    MmaTitle(tr("آی‌پی تمیز کلادفلر برای فالکن‌ها", "Clean Cloudflare IP for falcons"),
                        tr("فعلی: ${cleanIp.ifBlank { "خودکار (DNS)" }}", "Now: ${cleanIp.ifBlank { "automatic (DNS)" }}"))
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val falcon = pool.firstOrNull { it.kind == "falcon" && !it.fatal }
                        MmaSecondary(tr("جست‌وجوی آی‌پی تمیز", "Find a clean IP"), enabled = falcon != null && busy == null, modifier = Modifier.weight(1f)) {
                            scope.launch {
                                val ip = ArgoPool.scanCleanIp(falcon!!.host)
                                if (ip != null) cleanIp = ip
                                toast(context, ip?.let { tr("پیدا شد: $it", "Found: $it") } ?: tr("پیدا نشد", "None found"))
                            }
                        }
                        MmaSecondary(tr("پاک کردن", "Clear"), enabled = cleanIp.isNotBlank(), modifier = Modifier.weight(1f)) { ArgoPool.setCleanIp(""); cleanIp = "" }
                    }
                }
            }
        }
        item { ListSectionTitle(tr("لیست سرورها", "Servers"), pool.size) }
        // ── servers / sources switch ─────────────────────────────────────────────────────────
        item {
            Row(
                Modifier.fillMaxWidth().novaSurface(RoundedCornerShape(999.dp)).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Segment(tr("سرورها (${pool.size})", "Servers (${pool.size})"), tab == "servers", Modifier.weight(1f)) { tab = "servers" }
                Segment(tr("منابع (${sources.count { it.enabled }}/${sources.size})", "Sources (${sources.count { it.enabled }}/${sources.size})"), tab == "sources", Modifier.weight(1f)) { tab = "sources" }
            }
        }

        if (tab == "servers") {
            item {
                Column {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MmaChip(tr("همه", "All"), kind == "all") { kind = "all" }
                        MmaChip(tr("عمومی $publics", "Public $publics"), kind == "public", MmaSky) { kind = "public" }
                        MmaChip(tr("پل $bridges", "Bridge $bridges"), kind == "bridge", ArgoColor) { kind = "bridge" }
                        MmaChip(tr("فالکن $falcons", "Falcon $falcons"), kind == "falcon", MmaAccent) { kind = "falcon" }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MmaChip(tr("هر وضعیت", "Any state"), state == "all") { state = "all" }
                        MmaChip(tr("سالم", "Alive"), state == "ok", MmaGreen) { state = "ok" }
                        MmaChip(tr("آزمایش‌نشده", "Untested"), state == "new", MmaAmber) { state = "new" }
                        MmaChip(tr("ناموفق", "Failed"), state == "bad", MmaRed) { state = "bad" }
                        MmaChip(tr("حذف مرده‌ها", "Remove dead"), false, MmaRed) {
                            ArgoPool.clearDead(); toast(context, tr("سرورهای مرده حذف شدند", "Dead servers removed"))
                        }
                    }
                }
            }
            if (shown.isEmpty()) item {
                MmaCard {
                    MmaNote(
                        if (pool.isEmpty()) tr("فهرست خالی است. «به‌روزرسانی فهرست» را بزنید؛ سرورهای عمومی، پل‌ها و فالکن‌ها از منابع خوانده می‌شوند.",
                            "The pool is empty. Tap Update list; public servers, bridges and falcons are read from the sources.")
                        else tr("با این فیلتر سروری نیست.", "No server matches this filter."),
                    )
                }
            }
            items(shown, key = { it.id }) { s ->
                val active = (conn as? ArgoEngine.Conn.Connected)?.id == s.id
                ServerRow(s, active = active, enabled = !connecting, onConnect = { connect(s.id) }, onRemove = { ArgoPool.remove(s.id) })
            }
        } else {
            val groups = listOf(
                tr("فهرست‌های رسمی", "Official lists") to sources.filter { it.builtin && it.type != "telegram" },
                tr("کانال‌های تلگرام", "Telegram channels") to sources.filter { it.builtin && it.type == "telegram" },
                tr("افزودهٔ شما", "Yours") to sources.filter { !it.builtin },
            ).filter { it.second.isNotEmpty() }
            groups.forEach { (title, list) ->
                item(key = "g:$title") {
                    MmaCard {
                        MmaTitle(title, tr("${list.count { it.enabled }} از ${list.size} روشن", "${list.count { it.enabled }} of ${list.size} on"))
                        Spacer(Modifier.height(6.dp))
                        list.forEach { s ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(if (s.type == "telegram") "✈" else "◆", color = if (s.enabled) ArgoColor else MmaTextDim, modifier = Modifier.width(24.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(sourceTitle(s), fontSize = 13.5.sp, color = MmaText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val n = pool.count { it.source == s.id }
                                    Text(tr("$n سرور از این منبع", "$n servers from it"), fontSize = 11.sp, color = MmaTextDim)
                                }
                                if (!s.builtin) {
                                    Text("✕", color = MmaRed, modifier = Modifier.clip(CircleShape).clickable { ArgoPool.removeSource(s.id) }.padding(8.dp))
                                }
                                MmaSwitch(s.enabled) { ArgoPool.setEnabled(s.id, it) }
                            }
                        }
                    }
                }
            }
        }

        if (log.isNotEmpty()) item {
            MmaCard {
                MmaTitle(tr("گزارش آرگو", "Argo log"))
                Spacer(Modifier.height(8.dp))
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF0A0907)).padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    log.takeLast(14).forEach { Text(it, fontSize = 11.sp, lineHeight = 15.sp, fontFamily = FontFamily.Monospace, color = Color.White.copy(alpha = 0.85f)) }
                }
                Spacer(Modifier.height(8.dp))
                // The whole log, timestamps and all: what to send when a session keeps dropping.
                val logCtx = androidx.compose.ui.platform.LocalContext.current
                MmaSecondary(tr("کپی کل گزارش", "Copy the whole log")) {
                    val cm = logCtx.getSystemService(android.content.ClipboardManager::class.java)
                    cm?.setPrimaryClip(android.content.ClipData.newPlainText("Argo log", log.joinToString("\n")))
                    android.widget.Toast.makeText(logCtx, tr("کپی شد", "Copied"), android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
        item {
            MmaNote(tr("آرگو سرویس رایگان تیم «فیلترشکن‌ها» است و MMA ارتباطی با سازندگان آن ندارد.",
                "Argo is a free service by the Filtershekanha team; MMA is not affiliated with its makers."))
        }
    }
}

@Composable
private fun Segment(text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(999.dp))
            .background(if (selected) MmaAccent.copy(alpha = 0.30f) else Color.Transparent)
            .clickable(onClick = onClick).padding(vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, fontSize = 13.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, color = if (selected) Color.White else MmaTextDim, maxLines = 1) }
}

@Composable
private fun ServerRow(s: ArgoPool.Item, active: Boolean, enabled: Boolean, onConnect: () -> Unit, onRemove: () -> Unit) {
    val kc = when (s.kind) { "bridge" -> ArgoColor; "falcon" -> MmaAccent; else -> MmaSky }
    val (sc, st) = when {
        active -> MmaGreen to tr("وصل", "On")
        s.ok == true -> MmaGreen to "${s.ms} ms"
        s.ok == false -> MmaRed to tr("ناموفق", "Failed")
        else -> MmaAmber to tr("آزمایش‌نشده", "Untested")
    }
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier.fillMaxWidth().novaSurface(shape)
            .then(if (active) Modifier.border(1.5.dp, MmaGreen, shape) else Modifier)
            .clickable(enabled = enabled, onClick = onConnect)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(36.dp).clip(CircleShape).background(kc.copy(alpha = 0.18f)).border(1.dp, kc.copy(alpha = 0.6f), CircleShape),
            contentAlignment = Alignment.Center,
        ) { Text(when (s.kind) { "bridge" -> "B"; "falcon" -> "F"; else -> "P" }, color = kc, fontWeight = FontWeight.Black, fontSize = 14.sp) }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(s.host, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MmaText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${kindLabel(s.kind)} · ${if (s.protocol == "B") "gRPC" else "WS"}" + (if (s.ok == false && s.error.isNotBlank()) " · ${s.error.take(48)}" else ""),
                fontSize = 11.5.sp, color = MmaTextDim, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(st, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = sc)
        Text("✕", color = MmaTextDim, modifier = Modifier.clip(CircleShape).clickable(onClick = onRemove).padding(8.dp))
    }
}

private fun sourceTitle(s: ArgoPool.Source): String = when {
    s.type == "telegram" -> "@" + s.value.first()
    s.id == "argo:config" -> tr("فهرست رسمی سرورهای عمومی آرگو", "Argo's official public server list")
    s.id == "argo:falcon" -> tr("فهرست رسمی سرورهای فالکن", "Argo's official falcon server list")
    s.id == "gh:bannedbook-ssvpn" -> tr("گیت‌هاب — bannedbook/ssvpn", "GitHub — bannedbook/ssvpn")
    else -> s.label.ifBlank { s.value.first() }
}

private fun kindLabel(k: String) = when (k) {
    "bridge" -> tr("پل", "Bridge")
    "falcon" -> tr("فالکن", "Falcon")
    else -> tr("عمومی", "Public")
}

private fun busyLabel(b: String) = when {
    b == "update" -> tr("در حال دریافت منابع…", "Reading the sources…")
    b == "clean" -> tr("در حال جست‌وجوی آی‌پی تمیز…", "Looking for a clean IP…")
    b.startsWith("test") -> tr("آزمایش ${b.removePrefix("test ")}", "Testing ${b.removePrefix("test ")}")
    else -> b
}
