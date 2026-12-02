package com.mlmvpn.scanner.ui.game

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.mlmvpn.scanner.engines.game.GameDnsList
import com.mlmvpn.scanner.engines.game.GameDnsSettings
import com.mlmvpn.scanner.engines.game.booster.session.GameBoostController
import com.mlmvpn.scanner.engines.game.booster.session.GameNetwork
import com.mlmvpn.scanner.ui.settings.IosScreen
import com.mlmvpn.scanner.utils.tr
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

@Composable
fun GameDnsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf(GameDnsSettings.selected(context)) }
    var sources by remember { mutableStateOf(GameDnsSettings.sources(context)) }
    var list by remember {
        val preset = GameDnsList.servers.map { GameDnsSettings.Candidate(it.ip, it.name) }
        mutableStateOf((preset + listOfNotNull(GameDnsSettings.selected(context)?.let { GameDnsSettings.Candidate(it, "custom") })).distinctBy { it.ip })
    }
    var sourceCounts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var showSources by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<Map<String, Long?>>(emptyMap()) }
    var sourceInput by remember { mutableStateOf("") }
    var ipInput by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val boost by GameBoostController.state.collectAsState()
    val active = boost.phase.let { it == com.mlmvpn.scanner.engines.game.booster.session.BoostPhase.MEASURING ||
        it == com.mlmvpn.scanner.engines.game.booster.session.BoostPhase.APPLYING ||
        it == com.mlmvpn.scanner.engines.game.booster.session.BoostPhase.ACTIVE }

    IosScreen(title = tr("دی‌ان‌اس بازی", "Game DNS"), onBack = onBack) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(tr("انتخاب DNS فقط برای بازیِ بوست‌شده و مسیر مستقیم است؛ برای WARP یا تونل دیگر قابل ترکیب نیست. بعد از تغییر دوباره بوست را شروع کنید.",
                "DNS selection applies only to the boosted game on the direct route; it cannot be combined with WARP or other tunnels. Restart the boost after changing it."))
            Spacer(Modifier.height(8.dp))
            Text(tr("زمان یک درخواست DNS است، نه پینگ بازی. این تست UDP رمزگذاری نشده و ممکن است توسط شبکه دست‌کاری شود. فهرست‌ها قابل اعتماد تضمینی نیستند و ممکن است آدرس غیر DNS داشته باشند؛ DNS انتخابی درخواست‌ها را می‌بیند. فقط منبع مورداعتماد انتخاب کنید.",
                "Time is for one unencrypted UDP DNS query, not game ping. Networks can intercept it; Listings are unverified and may include non-DNS addresses; your resolver sees queries. Select only sources you trust."))
            TextButton(enabled = !active, onClick = { GameDnsSettings.select(context, null); selected = null }) {
                Text(if (selected == null) tr("✓ خودکار", "✓ Automatic") else tr("خودکار", "Automatic"))
            }
            OutlinedTextField(value = ipInput, onValueChange = { ipInput = it.trim() }, singleLine = true,
                label = { Text(tr("IPv4 دلخواه", "Custom IPv4")) }, modifier = Modifier.fillMaxWidth())
            TextButton(enabled = !active, onClick = {
                if (GameDnsSettings.validIp(ipInput)) {
                    list = (list + GameDnsSettings.Candidate(ipInput, "custom")).distinctBy { it.ip }
                    GameDnsSettings.select(context, ipInput); selected = ipInput; ipInput = ""; message = ""
                } else message = tr("آدرس IPv4 معتبر وارد کنید.", "Enter a valid IPv4 address.")
            }) { Text(tr("افزودن و انتخاب", "Add and select")) }
            TextButton(onClick = { showSources = !showSources }) {
                Text(tr("منابع GitHub و تلگرام (${sources.size})", "GitHub and Telegram sources (${sources.size})") + if (showSources) " ▲" else " ▼")
            }
            if (showSources) sources.forEach { source ->
                Row(Modifier.fillMaxWidth()) {
                    val count = sourceCounts[source]
                    Text(source + (count?.let { " · $it" } ?: ""), modifier = Modifier.weight(1f), maxLines = 3)
                    TextButton(enabled = !busy, onClick = { GameDnsSettings.removeSource(context, source); sources = GameDnsSettings.sources(context) }) { Text("×") }
                }
            }
            OutlinedTextField(value = sourceInput, onValueChange = { sourceInput = it.trim() }, singleLine = true,
                label = { Text("https://raw.githubusercontent.com/… / https://t.me/s/…") }, modifier = Modifier.fillMaxWidth())
            TextButton(enabled = !busy, onClick = {
                if (GameDnsSettings.addSource(context, sourceInput)) { sources = GameDnsSettings.sources(context); sourceInput = ""; message = "" }
                else message = tr("آدرس نامعتبر است یا سقف ۶۴ منبع پر شده؛ فقط raw گیت‌هاب یا t.me/s مجاز است.", "Invalid address or the 64-source limit was reached. Use a GitHub raw URL or public t.me/s page.")
            }) { Text(tr("افزودن منبع", "Add source")) }
            Row {
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        val gate = Semaphore(4)
                        val bySource = sources.map { source -> async { gate.withPermit { source to GameDnsSettings.fetch(source) } } }.awaitAll()
                        sourceCounts = bySource.associate { it.first to it.second.size }
                        // Round-robin: one large source must not exhaust the display cap before others.
                        val all = mutableListOf<GameDnsSettings.Candidate>()
                        all += GameDnsList.servers.map { GameDnsSettings.Candidate(it.ip, it.name) }
                        all += listOfNotNull(selected?.let { GameDnsSettings.Candidate(it, "selected") })
                        for (i in 0 until (bySource.maxOfOrNull { it.second.size } ?: 0)) {
                            bySource.forEach { (_, entries) -> entries.getOrNull(i)?.let { all += it } }
                        }
                        val origins = linkedMapOf<String, MutableSet<String>>()
                        all.forEach { candidate -> origins.getOrPut(candidate.ip) { linkedSetOf() }.add(candidate.source) }
                        list = origins.entries.take(400).map { GameDnsSettings.Candidate(it.key, it.value.joinToString(" · ")) }
                        results = emptyMap()
                        val supplied = bySource.count { it.second.isNotEmpty() }
                        message = tr("$supplied منبع آدرس داد؛ بقیه خالی یا در دسترس نبودند. نتیجه‌ها تأییدشده نیستند.",
                            "$supplied sources returned addresses; the rest were empty or unreachable. Results are unverified.")
                        busy = false
                    }
                }) { Text(tr("دریافت منابع", "Fetch sources")) }
                TextButton(enabled = !busy, onClick = {
                    busy = true; results = emptyMap()
                    scope.launch {
                        val network = GameNetwork.pick(context)?.network
                        val gate = Semaphore(8)
                        val measured = list.map { item -> async { gate.withPermit { item.ip to GameDnsSettings.measure(item.ip, network) } } }.awaitAll()
                        results = measured.toMap(); busy = false
                    }
                }) { Text(tr("تست DNSها", "Test DNS")) }
            }
            if (busy) Text(tr("در حال بررسی…", "Working…"))
            if (message.isNotEmpty()) Text(message)
            if (active) Text(tr("برای تغییر، ابتدا بوست را متوقف کنید.", "Stop the boost before changing DNS."))
            list.forEach { item ->
                val reading = if (item.ip !in results) "—" else results[item.ip]?.let { "$it ms" } ?: tr("بی‌پاسخ", "No answer")
                Column(Modifier.fillMaxWidth().clickable(enabled = !active) {
                    GameDnsSettings.select(context, item.ip); selected = item.ip
                }.padding(vertical = 8.dp)) {
                    Text((if (selected == item.ip) "✓ " else "") + item.ip + " · " + reading)
                    Text(item.source, maxLines = 1)
                }
            }
        }
    }
}
