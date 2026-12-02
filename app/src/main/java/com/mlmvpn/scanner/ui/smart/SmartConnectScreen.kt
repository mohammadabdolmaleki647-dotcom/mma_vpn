package com.mlmvpn.scanner.ui.smart

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mlmvpn.scanner.data.LastEngineReplay
import com.mlmvpn.scanner.data.NetMemory
import com.mlmvpn.scanner.ui.mma.EngineHero
import com.mlmvpn.scanner.ui.mma.HeroPhase
import com.mlmvpn.scanner.ui.mma.LiveSessionCard
import com.mlmvpn.scanner.ui.mma.MmaCard
import com.mlmvpn.scanner.ui.mma.MmaGreen
import com.mlmvpn.scanner.ui.mma.MmaNote
import com.mlmvpn.scanner.ui.mma.MmaScreen
import com.mlmvpn.scanner.ui.mma.MmaSecondary
import com.mlmvpn.scanner.ui.mma.rememberVpnGate
import com.mlmvpn.scanner.ui.mma.toast
import com.mlmvpn.scanner.utils.tr
import com.mlmvpn.scanner.ui.mma.*
import com.mlmvpn.scanner.ui.theme.Nova
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Smart connect: what worked on THIS network (NetMemory), one tap to bring it back. */
@Composable
fun SmartConnectScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val withVpn = rememberVpnGate()
    var tick by remember { mutableIntStateOf(0) }
    val info = remember(tick) { NetMemory.describeCurrent(context) }
    // Round 30: what is up right now, read the way the widgets and the Orbit read it.
    var conn by remember { mutableStateOf(com.mlmvpn.scanner.widget.WidgetLive.Conn()) }
    LaunchedEffect(Unit) {
        while (true) {
            conn = runCatching { com.mlmvpn.scanner.widget.WidgetLive.now(context) }.getOrDefault(com.mlmvpn.scanner.widget.WidgetLive.Conn())
            delay(1_000)
        }
    }

    val entries = remember(tick, conn.up) { runCatching { NetMemory.entries(context) }.getOrDefault(emptyList()) }

    MmaScreen(guideId = "smart", title = tr("اتصال هوشمند", "Smart connect"), onBack = onBack) {
        item {
            val netLine = if (info == null) tr("شبکه‌ای پیدا نشد", "No network") else {
                val (net, what) = info
                net + " · " + (what?.let { tr("آخرین بار «$it» کار کرد", "«$it» worked last") }
                    ?: tr("هنوز سابقه‌ای ندارد؛ آخرین روش موفق کلی استفاده می‌شود", "no history yet; the last working method overall is used"))
            }
            EngineHero(
                phase = when { conn.up -> HeroPhase.UP; conn.busy -> HeroPhase.BUSY; info == null -> HeroPhase.FAIL; else -> HeroPhase.IDLE },
                title = when { conn.up -> tr("وصل", "Connected"); conn.busy -> tr("در حال اتصال…", "Connecting…"); else -> tr("آماده", "Ready") },
                detail = netLine,
                accent = MmaGreen,
                primaryLabel = if (conn.busy) tr("قطع اتصال", "Disconnect") else tr("اتصال هوشمند", "Smart connect"),
                badge = "AI",
                onPrimary = {
                    if (conn.busy) com.mlmvpn.scanner.widget.WidgetConnect.disconnect(context)
                    else withVpn {
                        scope.launch {
                            val ok = LastEngineReplay.replay(context)
                            if (!ok) toast(context, tr("هنوز روشی ثبت نشده؛ یک بار با یکی از روش‌ها وصل شوید", "Nothing recorded yet; connect once with any method"))
                        }
                    }
                },
            )
        }
        item {
            val known = entries.size
            val here = entries.firstOrNull { it.current }
            EngineStatsRow(listOf(
                EngineStat(known.toString(), tr("شبکهٔ شناخته", "Networks"), Nova.Gold),
                EngineStat(if (here != null) "✓" else "—", tr("این شبکه", "This network"), if (here != null) MmaGreen else MmaTextDim),
                EngineStat(entries.sumOf { it.count }.toString(), tr("اتصال موفق", "Successes"), MmaSky),
                EngineStat(if (conn.up) tr("وصل", "On") else tr("قطع", "Off"), tr("وضعیت", "State"), if (conn.up) MmaGreen else MmaTextDim),
            ))
        }
        item { LiveSessionCard(active = conn.up, since = conn.since.takeIf { it > 0 }) }
        item { TrafficChart(active = conn.up, accent = MmaGreen) }
        item { SettingsSectionTitle() }
        item {
            MmaCard {
                Text(tr("حافظهٔ شبکه‌ها", "Network memory"), fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MmaSecondary(tr("فراموشیِ این شبکه", "Forget this network"), modifier = Modifier.weight(1f)) { NetMemory.forgetCurrent(context); tick++ }
                    MmaSecondary(tr("پاک کردن همه", "Clear all"), modifier = Modifier.weight(1f)) { NetMemory.clearAll(context); tick++ }
                }
                Spacer(Modifier.height(10.dp))
                MmaNote(tr("هر بار که اتصالی موفق شود، MMA آن را برای همان شبکه به خاطر می‌سپارد: برای وای‌فای بر اساس روتر و برای اینترنت همراه بر اساس اپراتور (همراه اول، ایرانسل، رایتل…). کاشی تنظیمات سریع، «اتصال هوشمند» و ویجت اول سراغ روشی می‌روند که روی شبکهٔ فعلی کار کرده است. نام شبکه یا آی‌پی هرگز ذخیره نمی‌شود؛ فقط یک هش.",
                    "Every time a connection succeeds MMA remembers it for that network: Wi-Fi by its router, mobile data by its operator (MCI, Irancell, RighTel…). The Quick Settings tile, «Smart connect» and the widget try what worked on the current network first. No network name or IP is stored -- only a hash."))
            }
        }
        item { ListSectionTitle(tr("شبکه‌های به‌خاطرسپرده", "Remembered networks"), entries.size) }
        if (entries.isEmpty()) item {
            MmaCard { MmaNote(tr("هنوز چیزی ثبت نشده؛ یک بار با یکی از روش‌ها وصل شوید.", "Nothing recorded yet; connect once with any method.")) }
        }
        items(entries.size) { i ->
            val e = entries[i]
            MmaCard(accent = if (e.current) MmaGreen else null) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (e.kind == "wifi") "📶" else "📱", modifier = Modifier.width(30.dp))
                    Column(Modifier.weight(1f)) {
                        Text(e.label.ifBlank { tr("شبکه", "Network") } + if (e.current) tr("  · همین شبکه", "  · this one") else "",
                            fontWeight = FontWeight.SemiBold, color = if (e.current) MmaGreen else MmaText, maxLines = 1)
                        Text(tr("کار کرد: ", "Worked: ") + e.what + tr(" · ${e.count} بار", " · ${e.count}×"), fontSize = 12.sp, color = MmaTextDim, maxLines = 1)
                    }
                }
            }
        }
    }
}
