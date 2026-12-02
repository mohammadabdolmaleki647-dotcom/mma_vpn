package com.mlmvpn.scanner.ui.hysteria2

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mlmvpn.scanner.engines.hysteria2.Hysteria2Engine
import com.mlmvpn.scanner.ui.mma.EngineHero
import com.mlmvpn.scanner.ui.mma.EngineLogCard
import com.mlmvpn.scanner.ui.mma.HeroPhase
import com.mlmvpn.scanner.ui.mma.LiveSessionCard
import com.mlmvpn.scanner.ui.mma.MmaCard
import com.mlmvpn.scanner.ui.mma.MmaGreen
import com.mlmvpn.scanner.ui.mma.MmaNote
import com.mlmvpn.scanner.ui.mma.MmaScreen
import com.mlmvpn.scanner.ui.mma.StatTiles
import com.mlmvpn.scanner.ui.mma.StepList
import com.mlmvpn.scanner.ui.mma.StepState
import com.mlmvpn.scanner.ui.mma.rememberVpnGate
import com.mlmvpn.scanner.utils.tr
import com.mlmvpn.scanner.ui.mma.*
import com.mlmvpn.scanner.ui.theme.Nova
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/**
 * Hysteria 2, one tap: the engine finds free public servers, tests them with the real binary and
 * connects the fastest. Nothing to type -- there is no address, password or config field here.
 *
 * Round 30: a real page instead of a status line -- the live orb, the search in numbers, the four
 * steps as a timeline, the fastest servers found, the running session and the engine's own log.
 */
@Composable
fun Hysteria2Screen(onBack: () -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { Hysteria2Engine.init(context) }
    val state by Hysteria2Engine.state.collectAsState()
    val output by Hysteria2Engine.output.collectAsState()
    val search by Hysteria2Engine.search.collectAsState()
    val step by Hysteria2Engine.step.collectAsState()
    val best by Hysteria2Engine.best.collectAsState()
    val lists by Hysteria2Engine.lists.collectAsState()
    val current by Hysteria2Engine.current.collectAsState()
    val withVpn = rememberVpnGate()
    val active = state is Hysteria2Engine.State.Connected || state is Hysteria2Engine.State.Connecting
    val failed = state is Hysteria2Engine.State.Failed
    val uiPrefs = remember { context.getSharedPreferences("hysteria2_ui", android.content.Context.MODE_PRIVATE) }
    var proxyOnly by remember { mutableStateOf(uiPrefs.getBoolean("proxy_only", false)) }
    fun withVpnOrProxy() {
        if (proxyOnly) Hysteria2Engine.autoConnectAsync(context, proxyMode = true)
        else withVpn { Hysteria2Engine.autoConnectAsync(context) }
    }

    MmaScreen(guideId = "hysteria2", title = tr("تونل هیستریا ۲", "Hysteria 2 tunnel"), onBack = onBack) {
        item {
            val (phase, title, detail) = when (val s = state) {
                is Hysteria2Engine.State.Idle -> Triple(HeroPhase.IDLE, tr("آماده", "Ready"),
                    tr("یک لمس: سرورهای رایگان پیدا، آزموده و سریع‌ترین وصل می‌شود", "One tap: free servers are found, tested and the fastest connected"))
                is Hysteria2Engine.State.Connecting -> Triple(HeroPhase.BUSY, s.phase, null)
                is Hysteria2Engine.State.Connected -> Triple(HeroPhase.UP, tr("وصل", "Connected"), s.detail)
                is Hysteria2Engine.State.Failed -> Triple(HeroPhase.FAIL, tr("ناموفق", "Failed"), s.error)
            }
            EngineHero(
                phase = phase, title = title, detail = detail, accent = Color(0xFFE8B04B),
                primaryLabel = if (active) tr("قطع اتصال", "Disconnect") else if (failed) tr("دوباره امتحان کن", "Try again") else tr("اتصال خودکار", "Connect automatically"),
                badge = "HY2",
                onPrimary = {
                    if (active) Hysteria2Engine.disconnectAsync(context)
                    else withVpnOrProxy()
                },
            )
        }
        item {
            EngineStatsRow(listOf(
                EngineStat("${search.found}", tr("پیدا شده", "Found"), Nova.Gold),
                EngineStat("${search.tested}", tr("آزموده", "Tested"), MmaSky),
                EngineStat("${search.working}", tr("سالم", "Working"), MmaGreen),
                EngineStat(if (search.bestMs > 0) "${search.bestMs}" else "—", tr("بهترین ms", "Best ms"), MmaAmber),
            ))
        }
        item { LiveSessionCard(active = state is Hysteria2Engine.State.Connected, since = current?.second) }
        item {
            fun st(n: Int) = when {
                step > n || (step == 4 && n == 4) -> StepState.DONE
                step == n -> StepState.ACTIVE
                failed && step == 0 && n == 1 && search.found == 0 -> StepState.FAILED
                failed && n == 2 && search.found > 0 && search.working == 0 -> StepState.FAILED
                failed && n == 3 && search.working > 0 -> StepState.FAILED
                else -> StepState.PENDING
            }
            StepList(tr("مراحل", "Steps"), listOf(
                Triple(tr("گرفتن فهرست‌های رایگان", "Fetching the free lists"),
                    lists.takeIf { it.isNotEmpty() }?.joinToString(" · ") { "${it.first}: ${it.second}" }, st(1)),
                Triple(tr("آزمودن سرورها با خود هیستریا", "Testing servers with Hysteria itself"),
                    if (search.tested > 0) tr("${search.tested} از ${search.found} · ${search.working} سالم", "${search.tested} of ${search.found} · ${search.working} working") else null, st(2)),
                Triple(tr("بالا آوردن تونل", "Starting the tunnel"), null, st(3)),
                Triple(tr("وصل", "Connected"), current?.first, st(4)),
            ))
        }
        item { TrafficChart(active = state is Hysteria2Engine.State.Connected) }
        item { SettingsSectionTitle() }
        item {
            MmaCard {
                MmaToggleRow(
                    tr("فقط پروکسی (بدون VPN)", "Proxy only (no VPN)"),
                    tr("هیستریا فقط یک پروکسی محلی باز می‌کند و VPN گوشی روشن نمی‌شود.", "Hysteria opens a local proxy only; the phone's VPN stays off."),
                    checked = proxyOnly,
                ) { proxyOnly = it; uiPrefs.edit().putBoolean("proxy_only", it).apply() }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MmaSecondary(tr("جست‌وجوی دوباره", "Search again"), enabled = !active, modifier = Modifier.weight(1f)) {
                        withVpnOrProxy()
                    }
                    MmaSecondary(tr("فراموشی آخرین سرور", "Forget last server"), enabled = !active, modifier = Modifier.weight(1f)) {
                        Hysteria2Engine.savePrefs(context, Hysteria2Engine.Config("", "", "", "", false))
                        toast(context, tr("آخرین سرور فراموش شد", "Last server forgotten"))
                    }
                }
            }
        }
        item { ListSectionTitle(tr("لیست سرورها", "Servers"), best.size) }
        if (best.isEmpty()) item {
            MmaCard {
                MmaNote(tr("هنوز جست‌وجویی نشده. «اتصال خودکار» را بزنید؛ سرورهای رایگان پیدا و آزموده می‌شوند و سریع‌ترین‌ها اینجا می‌آیند.",
                    "No search yet. Tap Connect; free servers are found and tested and the fastest are listed here."))
                if (lists.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    MmaNote(lists.joinToString(" · ") { "${it.first}: ${it.second}" })
                }
            }
        }
        if (best.isNotEmpty()) {
            item {
                MmaCard {
                    Text(tr("سریع‌ترین سرورهای این جست‌وجو", "Fastest servers of this search"), fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    best.forEachIndexed { i, (name, ms) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                            Text("${i + 1}. $name", modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                fontWeight = if (name == current?.first) FontWeight.Bold else FontWeight.Normal,
                                color = if (name == current?.first) MmaGreen else Color.Unspecified)
                            Text("${ms}ms", fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
        if (output.isNotBlank()) {
            item {
                MmaCard {
                    Text(tr("آخرین خروجی هیستریا", "Hysteria's last output"), fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(output, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp)
                }
            }
        }
        item { EngineLogCard(setOf("Hysteria2")) }
        item {
            MmaNote(tr(
                "هیستریا ۲ روی QUIC (UDP) برای خطوط پرنویز ساخته شده و برای فیلترینگ شبیه HTTP/3 است. سرورها از فهرست‌های عمومی و رایگان گیت‌هاب می‌آیند (MMA سروری ندارد)، هر کدام با خود هیستریا واقعاً آزموده می‌شود و آخرین سرور سالم دفعهٔ بعد اول امتحان می‌شود. اگر روی اینترنت شما UDP به خارج بسته باشد، هیچ سروری جواب نمی‌دهد؛ آن وقت روش دیگری بزنید.",
                "Hysteria 2 is QUIC (UDP) built for lossy lines, looking like HTTP/3 to a censor. Servers come from free public GitHub lists (MMA runs no server); each is really tested with Hysteria itself, and the last working one is tried first next time. If UDP abroad is blocked on your line no server answers; use another method then.",
            ))
        }
    }
}
