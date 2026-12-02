package com.mlmvpn.scanner.ui.lab

import com.mlmvpn.scanner.ui.mma.*
import com.mlmvpn.scanner.R
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mlmvpn.scanner.ui.mma.MmaAmber
import com.mlmvpn.scanner.ui.mma.MmaCard
import com.mlmvpn.scanner.ui.mma.MmaGreen
import com.mlmvpn.scanner.ui.mma.MmaNote
import com.mlmvpn.scanner.ui.mma.MmaRed
import com.mlmvpn.scanner.ui.mma.MmaScreen
import com.mlmvpn.scanner.ui.mma.MmaSecondary
import com.mlmvpn.scanner.ui.mma.MmaStatus
import com.mlmvpn.scanner.utils.DnsGuard
import com.mlmvpn.scanner.utils.NodeBench
import com.mlmvpn.scanner.engines.direct.DirectEngine
import com.mlmvpn.scanner.utils.ShapeMode
import com.mlmvpn.scanner.utils.WhiteWindow
import com.mlmvpn.scanner.utils.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Lab: four instruments that answer "is this network honest, and what works on it" --
 * DNS hijack detection, a TCP benchmark with pruning, the whitelist-window scanner, and the
 * quiet-mode traffic shaper. Everything here is a measurement; nothing changes your connection.
 */
@Composable
fun LabScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // -- DNS guard ------------------------------------------------------------
    var dnsVerdict by remember { mutableStateOf<DnsGuard.Verdict?>(null) }
    var dnsBusy by remember { mutableStateOf(false) }
    var dnsDetail by remember { mutableStateOf("") }

    // -- Quiet mode -----------------------------------------------------------
    // Same file DirectEngine reads (DirectEngine.PREFS_FILE): the switch and the engine meet here.
    val prefs = remember { context.getSharedPreferences(DirectEngine.PREFS_FILE, android.content.Context.MODE_PRIVATE) }
    var quiet by remember { mutableStateOf(prefs.getBoolean(ShapeMode.PREF, false)) }
    val sessionSeed = remember { (System.currentTimeMillis() / 86_400_000L).toInt() }

    // -- Benchmark ------------------------------------------------------------
    var benchInput by rememberSaveable { mutableStateOf("1.1.1.1:443\n8.8.8.8:53") }
    var benchResults by remember { mutableStateOf<List<NodeBench.Result>>(emptyList()) }
    var benchBusy by remember { mutableStateOf(false) }

    // -- Bench history ----------------------------------------------------------
    // One record per finished run (avg/best/count), capped at 60: the sparkline below is the
    // "is my line getting worse" view no single measurement can give.
    val histPrefs = remember { context.getSharedPreferences("lab_history", android.content.Context.MODE_PRIVATE) }
    var benchHistory by remember {
        mutableStateOf(runCatching {
            val arr = org.json.JSONArray(histPrefs.getString("bench", "[]") ?: "[]")
            (0 until arr.length()).map { arr.getJSONObject(it) }
        }.getOrDefault(emptyList()))
    }

    // -- Speed test ------------------------------------------------------------
    var speedBusy by remember { mutableStateOf(false) }
    var speedBps by remember { mutableStateOf<Double?>(null) }
    var speedErr by remember { mutableStateOf<String?>(null) }

    // -- Whitelist window -----------------------------------------------------
    var whiteInput by rememberSaveable { mutableStateOf("") }
    var whiteResults by remember { mutableStateOf<List<Pair<WhiteWindow.Candidate, WhiteWindow.Verdict>>>(emptyList()) }
    var whiteBusy by remember { mutableStateOf(false) }

    MmaScreen(guideId = "lab", title = tr("آزمایشگاه", "Lab"), onBack = onBack) {
        // Round 35, the same order as every page: connect · counts · connection · chart · tools · results.
        item {
            ToolTop(
                name = tr("آزمایشگاه", "Lab"),
                accent = MmaAccent,
                stats = listOf(
                    EngineStat(benchResults.count { it.ok }.toString(), tr("گره سالم", "Nodes OK"), MmaGreen),
                    EngineStat(benchResults.size.toString(), tr("گره تست‌شده", "Nodes tested"), MmaSky),
                    EngineStat(speedBps?.let { String.format(java.util.Locale.US, "%.1f", it) } ?: "—", "Mbps", MmaAmber),
                    EngineStat(when (dnsVerdict) { DnsGuard.Verdict.CLEAN -> "✓"; null -> "—"; else -> "!" }, "DNS",
                        when (dnsVerdict) { DnsGuard.Verdict.CLEAN -> MmaGreen; null -> MmaTextDim; else -> MmaRed }),
                ),
                idleDetail = tr("ابزارهای سنجش شبکه؛ برای وصل شدن، اتصال هوشمند بهترین روش را خودش پیدا می‌کند.",
                    "Network test tools; to get online, Smart Connect finds the best method by itself."),
                art = R.drawable.ic_app_lab,
            )
        }
        item { SettingsSectionTitle() }
        item {
            MmaCard {
                Text(tr("محافظ DNS", "DNS guard"), fontWeight = FontWeight.SemiBold)
                MmaNote(tr(
                    "یک نام را هم از DNS خود شبکه و هم از یک DNS عمومی می‌پرسد و جواب‌ها را مقایسه می‌کند. تفاوت یا آی‌پی سیاه‌چاله (۱۰٫۱۰٫۳۴٫۳۴) یعنی جواب دستکاری شده.",
                    "Asks one name of the network's own DNS and of a public one and compares. A difference -- or the blackhole IP 10.10.34.34 -- means the answer was rewritten.",
                ))
                Spacer(Modifier.height(8.dp))
                when (dnsVerdict) {
                    DnsGuard.Verdict.CLEAN -> MmaStatus(MmaGreen, tr("سالم", "Clean"), dnsDetail)
                    DnsGuard.Verdict.HIJACK -> MmaStatus(MmaRed, tr("هایجک!", "Hijacked!"), dnsDetail)
                    DnsGuard.Verdict.DIFFERENT -> MmaStatus(MmaAmber, tr("متفاوت", "Different"), dnsDetail)
                    DnsGuard.Verdict.DEAD, DnsGuard.Verdict.NO_NETWORK -> MmaStatus(MmaRed, tr("جوابی نمی‌آید", "No answer"), dnsDetail)
                    null -> MmaStatus(MmaAmber, tr("بررسی نشده", "Not checked"), null)
                }
                Spacer(Modifier.height(8.dp))
                MmaSecondary(tr("بررسی", "Check"), enabled = !dnsBusy) {
                    dnsBusy = true
                    scope.launch {
                        val (v, d) = withContext(Dispatchers.IO) {
                            val sys = DnsGuard.systemResolvers(context).firstOrNull()
                            val pub = DnsGuard.PUBLIC_RESOLVER
                            val a = sys?.let { DnsGuard.query("example.com", it) }
                            val b = DnsGuard.query("example.com", pub)
                            val verdict = DnsGuard.verdict(a, b)
                            val text = "شبکه: ${sys ?: "—"} → ${a?.ips?.joinToString()?.ifBlank { "بدون IP" } ?: "بدون جواب"}" +
                                "\nعمومی: $pub → ${b?.ips?.joinToString()?.ifBlank { "بدون IP" } ?: "بدون جواب"}" +
                                (if (a?.rttMs != null) " · ${a.rttMs}ms" else "")
                            verdict to text
                        }
                        dnsVerdict = v; dnsDetail = d; dnsBusy = false
                    }
                }
            }
        }
        item {
            MmaCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("حالت سکوت", "Quiet mode"), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Switch(checked = quiet, onCheckedChange = {
                        quiet = it
                        prefs.edit().putBoolean(ShapeMode.PREF, it).apply()
                    })
                }
                MmaNote(tr(
                    "الگوی شکستن ClientHello را به‌جای یک الگوی ثابت، برای هر روز عوض می‌کند تا فیلتر نتواند اثرانگشت ترافیکمان را یاد بگیرد. فقط موتور اتصال مستقیم (Direct) از آن استفاده می‌کند.",
                    "Rotates the ClientHello split pattern daily instead of one fixed shape, so the filter cannot learn our traffic fingerprint. Used by the Direct engine.",
                ))
                Spacer(Modifier.height(6.dp))
                Text(
                    tr("الگوی امروز: ", "Today's shape: ") + ShapeMode.describe(ShapeMode.params(sessionSeed)),
                    fontSize = 12.sp, color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            MmaCard {
                Text(tr("بنچمارک گره‌ها", "Node benchmark"), fontWeight = FontWeight.SemiBold)
                MmaNote(tr(
                    "به هر `آی‌پی:پورت` وصل می‌شود و تاخیر دست دادن TCP را می‌سنجد؛ بعد مرتب می‌کند و مرده‌ها و کندتر از ۸۰۰ میلی‌ثانیه را حذف (پرچین) می‌کند.",
                    "TCP-connects to each `ip:port` and measures handshake latency, then ranks and prunes the dead and anything over 800 ms.",
                ))
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = benchInput, onValueChange = { benchInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("host:port\nhost:port …", fontSize = 13.sp) },
                    minLines = 2, maxLines = 5, textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp),
                )
                Spacer(Modifier.height(8.dp))
                MmaSecondary(tr(if (benchBusy) "در حال اندازه‌گیری…" else "اندازه‌گیری", if (benchBusy) "Measuring…" else "Measure"), enabled = !benchBusy) {
                    val targets = NodeBench.parseTargets(benchInput)
                    if (targets.isEmpty()) { return@MmaSecondary }
                    benchBusy = true
                    scope.launch {
                        val raw = withContext(Dispatchers.IO) { NodeBench.run(targets) }
                        benchResults = NodeBench.rank(raw)
                        runCatching {
                            val ok = raw.filter { it.rttMs != null }
                            if (ok.isNotEmpty()) {
                                val avg = ok.mapNotNull { it.rttMs }.average().toInt()
                                val best = ok.minOf { it.rttMs!! }
                                val arr = org.json.JSONArray(histPrefs.getString("bench", "[]") ?: "[]")
                                arr.put(
                                    org.json.JSONObject()
                                        .put("t", System.currentTimeMillis())
                                        .put("avg", avg)
                                        .put("best", best)
                                        .put("n", ok.size),
                                )
                                while (arr.length() > 60) arr.remove(arr.length() - 1)
                                histPrefs.edit().putString("bench", arr.toString()).apply()
                                benchHistory = (0 until arr.length()).map { arr.getJSONObject(it) }
                            }
                        }
                        benchBusy = false
                    }
                }
                if (benchResults.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    val kept = NodeBench.prune(benchResults)
                    Text(
                        tr("پرچین: ${kept.size} از ${benchResults.size} گره زنده ماند", "Pruned: ${kept.size} of ${benchResults.size} alive"),
                        fontSize = 12.sp, fontWeight = FontWeight.Medium,
                    )
                    benchResults.take(8).forEach { r ->
                        Text(
                            (if (r.ok) "${r.rttMs} ms" else tr("مرده", "dead")) + "  ·  ${r.target}",
                            fontSize = 13.sp,
                            color = if (r.ok) MmaGreen else MmaRed,
                        )
                    }
                }
                if (benchHistory.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        tr("تاریخچهٔ کیفیت اتصال", "Connection quality history"),
                        fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(6.dp))
                    val maxAvg = (benchHistory.maxOfOrNull { it.optInt("avg") } ?: 1).coerceAtLeast(1)
                    Row(
                        modifier = Modifier.fillMaxWidth().height(56.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        benchHistory.takeLast(30).forEach { h ->
                            val avg = h.optInt("avg")
                            val color = when {
                                avg <= 200 -> MmaGreen
                                avg <= 500 -> MmaAmber
                                else -> MmaRed
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height((8 + 48.0 * avg / maxAvg).dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(color),
                            )
                        }
                    }
                    val lastRun = benchHistory.lastOrNull()
                    if (lastRun != null) {
                        Text(
                            tr("آخرین: میانگین ", "Last: avg ") + "${lastRun.optInt("avg")}ms" +
                                tr(" · بهترین ", " · best ") + "${lastRun.optInt("best")}ms" +
                                tr(" · ", " · ") + tr("از ", "of ") + "${lastRun.optInt("n")}",
                            fontSize = 12.sp,
                            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        item {
            MmaCard {
                Text(tr("تست سرعت", "Speed test"), fontWeight = FontWeight.SemiBold)
                MmaNote(tr(
                    "یک بستهٔ ۲۵ مگابایتی را از سرعت‌سنج کلادفلر می‌کشد و سرعت دانلود را روی همان مسیر اتصال فعلی می‌سنجد؛ با تونل روشن، از داخل خودِ تونل.",
                    "Pulls a 25 MB payload from Cloudflare's speed endpoint and measures download over the path your connection already takes -- inside the tunnel when the VPN is up.",
                ))
                Spacer(Modifier.height(8.dp))
                MmaSecondary(tr(if (speedBusy) "در حال اندازه‌گیری…" else "شروع", if (speedBusy) "Measuring…" else "Start"), enabled = !speedBusy) {
                    speedBusy = true
                    speedBps = null
                    speedErr = null
                    scope.launch {
                        val r = withContext(Dispatchers.IO) {
                            runCatching {
                                val client = okhttp3.OkHttpClient.Builder()
                                    .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
                                    .readTimeout(45, java.util.concurrent.TimeUnit.SECONDS)
                                    .build()
                                val req = okhttp3.Request.Builder()
                                    .url("https://speed.cloudflare.com/__down?bytes=25000000")
                                    .header("User-Agent", "MMA-Speedtest")
                                    .build()
                                client.newCall(req).execute().use { resp ->
                                    if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                                    val body = resp.body ?: throw IllegalStateException("empty body")
                                    val t0 = android.os.SystemClock.elapsedRealtime()
                                    var total = 0L
                                    val buf = ByteArray(65536)
                                    body.byteStream().use { input ->
                                        while (true) {
                                            val n = input.read(buf)
                                            if (n <= 0) break
                                            total += n
                                        }
                                    }
                                    val secs = (android.os.SystemClock.elapsedRealtime() - t0) / 1000.0
                                    if (total < 1_000_000L || secs <= 0.05) throw IllegalStateException("payload too small")
                                    total * 8.0 / 1_000_000.0 / secs
                                }
                            }
                        }
                        r.onSuccess { speedBps = it }
                        r.onFailure { speedErr = it.message ?: it.javaClass.simpleName }
                        speedBusy = false
                    }
                }
                Spacer(Modifier.height(6.dp))
                val done = speedBps
                when {
                    done != null -> MmaStatus(
                        MmaGreen,
                        tr("دانلود: ", "Download: ") + String.format(java.util.Locale.US, "%.1f", done) + " " + tr("مگابیت بر ثانیه", "Mbps"),
                        null,
                    )
                    speedErr != null -> MmaStatus(MmaRed, tr("تست ناموفق", "Failed"), speedErr)
                    speedBusy -> MmaStatus(MmaAmber, tr("در حال کشیدن بسته…", "Pulling the payload…"), null)
                    else -> MmaStatus(MmaAmber, tr("اندازه‌گیری نشده", "Not measured"), null)
                }
            }
        }
        item {
            MmaCard {
                Text(tr("اسکنر پنجرهٔ سفید", "Whitelist-window scanner"), fontWeight = FontWeight.SemiBold)
                MmaNote(tr(
                    "در لیست سفید بعضی `آی‌پی` فقط با یک SNI خاص باز می‌شوند (مثال مستند: 104.19.229.21 فقط با hcaptcha.com). اینجا با همان SNI دست‌کاری‌شده دست می‌دهد تا پنجره پیدا شود؛ گواهی بررسی نمی‌شود چون موضوع فیلتر است، نه سایت.",
                    "Under a whitelist some IPs open only for one SNI (documented: 104.19.229.21 only for hcaptcha.com). This shakes hands with that chosen SNI to find the window; the certificate is never checked -- the subject is the filter, not the site.",
                ))
                Spacer(Modifier.height(8.dp))
                whiteResults.forEach { (c, v) ->
                    val color = when (v) { WhiteWindow.Verdict.OPEN -> MmaGreen; WhiteWindow.Verdict.TIMEOUT -> MmaAmber; else -> MmaRed }
                    Text("$v  ·  $c", fontSize = 13.sp, color = color)
                }
                if (whiteResults.isNotEmpty()) {
                    Text(WhiteWindow.summarize(whiteResults), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = whiteInput, onValueChange = { whiteInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("ip sni  (یکی در هر خط)", fontSize = 13.sp) },
                    minLines = 1, maxLines = 4, textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp),
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MmaSecondary(tr("اسکن شناخته‌شده", "Scan known"), enabled = !whiteBusy) {
                        whiteBusy = true
                        scope.launch {
                            val cs = WhiteWindow.WELL_KNOWN
                            whiteResults = withContext(Dispatchers.IO) { cs.map { it to WhiteWindow.probe(it) } }
                            whiteBusy = false
                        }
                    }
                    MmaSecondary(tr("اسکن لیست", "Scan list"), enabled = !whiteBusy && whiteInput.isNotBlank()) {
                        val cs = WhiteWindow.parseCandidates(whiteInput)
                        if (cs.isEmpty()) return@MmaSecondary
                        whiteBusy = true
                        scope.launch {
                            whiteResults = withContext(Dispatchers.IO) { cs.map { it to WhiteWindow.probe(it) } }
                            whiteBusy = false
                        }
                    }
                }
            }
        }
    }
}
