package com.mlmvpn.scanner.ui.direct

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mlmvpn.scanner.engines.direct.DirectEngine
import com.mlmvpn.scanner.ui.mma.EngineHero
import com.mlmvpn.scanner.ui.mma.EngineLogCard
import com.mlmvpn.scanner.ui.mma.HeroPhase
import com.mlmvpn.scanner.ui.mma.LiveSessionCard
import com.mlmvpn.scanner.ui.mma.MmaCard
import com.mlmvpn.scanner.ui.mma.MmaGreen
import com.mlmvpn.scanner.ui.mma.MmaNote
import com.mlmvpn.scanner.ui.mma.MmaRed
import com.mlmvpn.scanner.ui.mma.MmaScreen
import com.mlmvpn.scanner.ui.mma.StepList
import com.mlmvpn.scanner.ui.mma.StepState
import com.mlmvpn.scanner.ui.mma.rememberVpnGate
import com.mlmvpn.scanner.utils.tr
import com.mlmvpn.scanner.ui.mma.*
import com.mlmvpn.scanner.ui.theme.Nova

/**
 * «اتصال مستقیم» -- serverless SNI-fragmenting connection (MMA rewrite on Xray).
 *
 * Round 30: the page shows the work -- which encrypted-DNS resolvers answered from this network,
 * each technique as it is tried, which test sites opened, the running session and the log.
 */
@Composable
fun DirectScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { DirectEngine.init(context) }
    val state by DirectEngine.state.collectAsState()
    val attempts by DirectEngine.attempts.collectAsState()
    val sites by DirectEngine.sites.collectAsState()
    val dns by DirectEngine.dns.collectAsState()
    val withVpn = rememberVpnGate()
    var mode by remember { mutableStateOf(runCatching { DirectEngine.init(context); DirectEngine.mode }.getOrDefault("auto")) }
    var since by remember { mutableStateOf<Long?>(null) }
    var dohProvider by remember { mutableStateOf(runCatching { DirectEngine.init(context); DirectEngine.dohProvider }.getOrDefault("auto")) }
    var dnsFallback by remember { mutableStateOf(runCatching { DirectEngine.init(context); DirectEngine.allowSystemDnsFallback }.getOrDefault(true)) }
    val active = state is DirectEngine.State.Connected || state is DirectEngine.State.Connecting
    LaunchedEffect(state is DirectEngine.State.Connected) {
        since = if (state is DirectEngine.State.Connected) System.currentTimeMillis() else null
    }

    fun name(id: String) = if (id == "adaptive") tr("نبض تطبیقی (آزمایشی)", "Adaptive Pulse (experimental)") else DirectEngine.TECHNIQUES.firstOrNull { it.id == id }?.let { tr(it.faName, it.enName) } ?: id

    MmaScreen(guideId = "direct", title = tr("اتصال مستقیم", "Direct connection"), onBack = onBack) {
        item {
            val (phase, title, detail) = when (val s = state) {
                is DirectEngine.State.Idle -> Triple(HeroPhase.IDLE, tr("قطع", "Disconnected"),
                    tr("بی‌سرور: تلاش برای عبور از فیلتر نام؛ آی‌پی تغییر نمی‌کند", "Serverless: attempts to evade name filtering; your IP does not change"))
                is DirectEngine.State.Connecting -> Triple(HeroPhase.BUSY,
                    if (s.attempt == 0) tr("سنجش DNS رمزدار…", "Measuring encrypted DNS…") else tr("روش ${s.attempt}: ${name(s.technique)}", "Technique ${s.attempt}: ${name(s.technique)}"), null)
                is DirectEngine.State.Connected -> Triple(HeroPhase.UP, tr("وصل", "Connected"),
                    name(s.technique) + tr(" · ${s.opened} از ${s.tested} سایت آزمایشی باز شد", " · ${s.opened} of ${s.tested} test sites opened"))
                is DirectEngine.State.Failed -> Triple(HeroPhase.FAIL, tr("ناموفق", "Failed"), s.error)
            }
            EngineHero(
                phase = phase, title = title, detail = detail, accent = Color(0xFF2EE59D),
                primaryLabel = if (active) tr("قطع اتصال", "Disconnect") else tr("اتصال", "Connect"),
                badge = "SNI",
                onPrimary = { if (active) DirectEngine.disconnectAsync(context) else withVpn { DirectEngine.connectAsync(context) } },
            )
        }
        item {
            val opened = sites.count { it.ok == true }
            EngineStatsRow(listOf(
                EngineStat(DirectEngine.TECHNIQUES.size.toString(), tr("روش", "Techniques"), Nova.Gold),
                EngineStat("$opened/${sites.size}", tr("سایت باز", "Sites open"), if (opened > 0) MmaGreen else MmaTextDim),
                EngineStat(dns.size.toString(), tr("DNS سالم", "DNS alive"), MmaSky),
                EngineStat(attempts.count { it.outcome == DirectEngine.Outcome.OPENED }.toString(), tr("موفق", "Worked"), MmaAmber),
            ))
        }
        item { LiveSessionCard(active = state is DirectEngine.State.Connected, since = since) }
        if (attempts.isNotEmpty()) {
            item {
                StepList(tr("روش‌ها به ترتیب امتحان", "Techniques, in the order tried"), attempts.map { a ->
                    Triple(
                        name(a.id),
                        when (a.outcome) {
                            DirectEngine.Outcome.WAITING -> null
                            DirectEngine.Outcome.TRYING -> tr("در حال امتحان…", "trying…")
                            DirectEngine.Outcome.NO_TUNNEL -> tr("تونل بالا نیامد", "the tunnel did not start")
                            DirectEngine.Outcome.NONE_OPENED -> tr("هیچ سایتی باز نشد", "no site opened")
                            DirectEngine.Outcome.OPENED -> tr("${a.opened} از ${sites.size} سایت باز شد", "${a.opened} of ${sites.size} sites opened")
                        },
                        when (a.outcome) {
                            DirectEngine.Outcome.WAITING -> StepState.PENDING
                            DirectEngine.Outcome.TRYING -> StepState.ACTIVE
                            DirectEngine.Outcome.OPENED -> StepState.DONE
                            else -> StepState.FAILED
                        },
                    )
                })
            }
        }
        item { TrafficChart(active = state is DirectEngine.State.Connected, accent = Color(0xFF2EE59D)) }
        item { SettingsSectionTitle() }
        item {
            MmaCard {
                Text(tr("روش", "Technique"), fontWeight = FontWeight.SemiBold)
                val options = listOf("auto", "adaptive") + DirectEngine.TECHNIQUES.map { it.id }
                options.forEach { id ->
                    Row(Modifier.fillMaxWidth().clickable { mode = id; DirectEngine.mode = id }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = mode == id, onClick = { mode = id; DirectEngine.mode = id })
                        Text(if (id == "auto") tr("خودکار (پیشنهادی)", "Automatic (recommended)") else name(id))
                    }
                }
                MmaNote(tr("نبض تطبیقی آزمایشی: برای اینستاگرام، تلگرام و X چند الگو را جداگانه می‌سنجد و برای هر دامنه روش پاسخ‌گو را انتخاب می‌کند؛ برای بقیه از بهترین روش عمومی استفاده می‌کند. در انتخاب DNS خودکار به گوگل یا کلادفلر وابسته نیست، ولی به DNS شبکه یا سرویس‌های عمومی دیگر و خود مقصدها وابسته است. ممکن است کند یا ناموفق باشد و IP را عوض نمی‌کند.",
                    "Experimental Adaptive Pulse tests several patterns separately for Instagram, Telegram and X, selecting a working pattern per domain and a fallback for other traffic. With automatic DNS its probes and DNS do not depend on Google or Cloudflare, but do depend on network DNS or other public resolvers and the destination services. It can be slow or fail and does not change your IP."))
                MmaNote(tr("«خودکار» روش‌ها را یکی‌یکی امتحان می‌کند و روشی را که سایت‌های مسدود را باز کرد برای همین شبکه به خاطر می‌سپارد. روش تازه از اتصال بعدی اعمال می‌شود.",
                    "«Automatic» tries the techniques one by one and remembers, for this network, the one that opened the blocked sites. A new technique applies from the next connect."))
            }
        }
        item {
            MmaCard {
                Text(tr("ارائه‌دهندهٔ DNS رمزدار برای اتصال مستقیم", "Encrypted DNS provider for Direct"), fontWeight = FontWeight.SemiBold)
                DirectEngine.dohProviders.keys.forEach { id ->
                    Row(Modifier.fillMaxWidth().clickable(enabled = !active) { dohProvider = id; DirectEngine.dohProvider = id }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = dohProvider == id, enabled = !active, onClick = { dohProvider = id; DirectEngine.dohProvider = id })
                        Text(if (id == "auto") tr("خودکار", "Automatic") else id)
                    }
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("پشتیبان DNS شبکه", "Network DNS fallback"), modifier = Modifier.weight(1f))
                    Switch(checked = dnsFallback, enabled = !active, onCheckedChange = {
                        dnsFallback = it
                        DirectEngine.allowSystemDnsFallback = it
                    })
                }
                MmaNote(tr("ابتدا اتصال مستقیم را قطع کنید؛ تنظیمات از اتصال بعدی و فقط برای Direct اعمال می‌شوند. با خاموش‌کردن پشتیبان، DNS شبکه از فهرست Xray حذف می‌شود و در دسترس‌نبودن DoH ممکن است نام‌ها باز نشوند. این گزینه پوشش همهٔ برنامه‌ها یا نبود نشت را تضمین نمی‌کند؛ برنامه‌ها ممکن است DNS خودشان را داشته باشند.",
                    "Disconnect Direct first; settings apply to the next Direct connection only. Disabling fallback removes network DNS from Xray's configured list and names may fail if DoH is unavailable. This does not guarantee coverage of all apps or prevent leaks; apps may use their own DNS."))
            }
        }
        item { ListSectionTitle(tr("سایت‌های آزمایشی و DNS", "Test sites and DNS"), sites.size) }
        item {
            MmaCard {
                Text(tr("سایت‌های آزمایشی", "Test sites"), fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    sites.forEach { s ->
                        val c = when (s.ok) { null -> Color.White.copy(alpha = 0.35f); true -> MmaGreen; false -> MmaRed }
                        Column(
                            Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(c.copy(alpha = 0.14f)).padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(when (s.ok) { null -> "…"; true -> "✓"; false -> "✕" }, color = c, fontWeight = FontWeight.Black)
                            Text(s.name, fontSize = 11.sp, maxLines = 1)
                            if (s.ok == true) Text("${s.ms}ms", fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                MmaNote(
                    if (dns.isEmpty()) tr("DNS رمزدار: هنوز سنجیده نشده (هنگام اتصال از همین شبکه سنجیده می‌شود)", "Encrypted DNS: not measured yet (measured from this network on connect)")
                    else tr("DNS رمزدار که از این شبکه جواب داد: ", "Encrypted DNS that answered from this network: ") + dns.joinToString(" · "),
                )
            }
        }
        item { EngineLogCard(setOf("Direct")) }
        item {
            MmaNote(tr("این روش سرور خروجی ندارد و IP گوشی را عوض نمی‌کند. شکستن ClientHello ممکن است برخی فیلترهای مبتنی بر نام را دور بزند، اما پنهان‌ماندن نام یا بازشدن سایت تضمین نیست. مسدودسازی IP و تحریم به مسیر دیگری نیاز دارند. QUIC رد می‌شود تا برنامه‌ها در صورت پشتیبانی به TCP برگردند؛ DNS شبکه هم ممکن است به‌عنوان پشتیبان استفاده شود.",
                "This method has no exit server and does not change your IP. Splitting ClientHello may evade some name-based filters, but neither name secrecy nor access is guaranteed. IP blocks and sanctions need another path. QUIC is refused to allow TCP fallback where supported; network DNS may be used as a fallback."))
        }
    }
}
