package com.mlmvpn.scanner.ui.mma

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mlmvpn.scanner.data.LiveStatus
import com.mlmvpn.scanner.data.SessionTraffic
import com.mlmvpn.scanner.ui.theme.Nova
import com.mlmvpn.scanner.utils.tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Round 35: every method's page is built in ONE order, the Argo order --
 *
 *   1. the connect control ([EngineHero])
 *   2. that method's configs/servers in numbers and their state ([EngineStatsRow])
 *   3. the connection: live ↓/↑ and the totals ([LiveSessionCard])
 *   4. a live chart of it ([TrafficChart])
 *   5. the method's settings          ([EngineSectionTitle] + its cards)
 *   6. the method's configs/servers   ([EngineSectionTitle] + its list)
 *
 * [EngineTop] draws 1–4 in one call so no page can get them in another order.
 */

/** One number tile of row 2: a value, what it counts, its colour. */
data class EngineStat(
    val value: String,
    val label: String,
    val color: Color = MmaText,
    val onClick: (() -> Unit)? = null,
)

@Composable
fun EngineStatsRow(stats: List<EngineStat>) {
    if (stats.isEmpty()) return
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        stats.take(4).forEach { s ->
            MmaStat(s.value, s.label, s.color, Modifier.weight(1f), s.onClick)
        }
    }
}

/**
 * A section heading between the cards of a page: «تنظیمات», «لیست کانفیگ‌ها». A gold tick, the
 * title, and a hairline that fades out -- the same on every page so the order reads at a glance.
 */
@Composable
fun EngineSectionTitle(title: String, trailing: String? = null) {
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.width(4.dp).height(18.dp).clip(RoundedCornerShape(2.dp))
                .background(Brush.verticalGradient(listOf(Nova.GoldLight, Nova.GoldDeep))),
        )
        Spacer(Modifier.width(10.dp))
        Text(title, fontWeight = FontWeight.Black, fontSize = 16.sp, color = MmaText)
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier.weight(1f).height(1.dp)
                .background(Brush.horizontalGradient(listOf(Nova.Gold.copy(alpha = 0.45f), Color.Transparent))),
        )
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            Text(trailing, fontSize = 12.sp, color = MmaTextDim, maxLines = 1)
        }
    }
}

/** «تنظیمات» -- row 5's heading. */
@Composable
fun SettingsSectionTitle() = EngineSectionTitle(tr("تنظیمات", "Settings"))

/** «لیست کانفیگ‌ها» / «لیست سرورها» -- row 6's heading. */
@Composable
fun ListSectionTitle(title: String = tr("لیست کانفیگ‌ها", "Configs"), count: Int? = null) =
    EngineSectionTitle(title, count?.let { tr("$it مورد", "$it") })

/**
 * Rows 1–4 of every method's page, always in this order. [between] goes under the live card and
 * above the chart (a method's own live detail: Psiphon's route, URnetwork's providers…).
 */
@Composable
fun EngineTop(
    phase: HeroPhase,
    title: String,
    detail: String?,
    accent: Color,
    primaryLabel: String,
    onPrimary: () -> Unit,
    stats: List<EngineStat>,
    live: Boolean,
    since: Long? = null,
    badge: String? = null,
    art: Int? = null,
    between: (@Composable () -> Unit)? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        EngineHero(phase, title, detail, accent, primaryLabel, onPrimary, badge, art)
        EngineStatsRow(stats)
        LiveSessionCard(active = live, since = since)
        between?.invoke()
        TrafficChart(active = live, accent = accent)
    }
}

// ------------------------------------------------------------------------------------------------
// The chart
// ------------------------------------------------------------------------------------------------

/**
 * The last minute of the running session, one point a second, shared by every page so the line
 * does not start over when the user moves from one method's page to another. Samples only while
 * a chart is on screen.
 */
object TrafficHistory {
    const val POINTS = 60

    /** One second: bytes/s down and up. */
    data class Point(val down: Long, val up: Long)

    private val _points = MutableStateFlow<List<Point>>(List(POINTS) { Point(0, 0) })
    val points: StateFlow<List<Point>> = _points

    /** Bumped on every new point; the chart scrolls one step per tick. */
    private val _tick = MutableStateFlow(0L)
    val tick: StateFlow<Long> = _tick

    private var watchers = 0
    private var job: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Synchronized
    fun acquire() {
        watchers++
        if (job?.isActive == true) return
        job = scope.launch {
            var prev: SessionTraffic.Count? = null
            while (isActive) {
                val c = SessionTraffic.count
                val p = prev
                val point = if (c != null && p != null && c.atMs != p.atMs) {
                    val dt = (c.atMs - p.atMs).coerceAtLeast(1)
                    Point((c.rx - p.rx).coerceAtLeast(0) * 1000 / dt, (c.tx - p.tx).coerceAtLeast(0) * 1000 / dt)
                } else if (c != null && p != null && android.os.SystemClock.uptimeMillis() - c.atMs < 2_600) {
                    // The Xray family counts every two seconds: hold the last rate between counts.
                    _points.value.last()
                } else {
                    Point(0, 0)
                }
                if (c == null) prev = null else if (c.atMs != p?.atMs) prev = c
                _points.value = (_points.value + point).takeLast(POINTS)
                _tick.value = _tick.value + 1
                delay(1_000)
                synchronized(this@TrafficHistory) { if (watchers <= 0) { job = null; return@launch } }
            }
        }
    }

    @Synchronized
    fun release() { watchers = (watchers - 1).coerceAtLeast(0) }
}

/**
 * Row 4: the live ↓/↑ line chart. Glides one step each second (the line moves continuously
 * between samples, it does not jump), the scale eases to the new peak, and the newest point
 * pulses. Before a connection it shows a calm baseline and says the chart starts on connect.
 */
@Composable
fun TrafficChart(active: Boolean, accent: Color = Nova.Gold, height: Dp = 132.dp) {
    DisposableEffect(Unit) {
        TrafficHistory.acquire()
        onDispose { TrafficHistory.release() }
    }
    val points by TrafficHistory.points.collectAsState()
    val tick by TrafficHistory.tick.collectAsState()
    val peakRaw = remember(points) { points.maxOf { maxOf(it.down, it.up) }.coerceAtLeast(32_000L) }
    val peak by animateFloatAsState(peakRaw.toFloat() * 1.15f, tween(700), label = "peak")
    // 0 → 1 over each second: the slide between two samples.
    val glide = remember { androidx.compose.animation.core.Animatable(1f) }
    androidx.compose.runtime.LaunchedEffect(tick) {
        glide.snapTo(0f)
        glide.animateTo(1f, tween(1_000, easing = androidx.compose.animation.core.LinearEasing))
    }
    val clock = rememberMotionClock(active)
    val down = MmaGreen
    val up = MmaSky
    val avgDown = remember(points) { points.takeLast(20).map { it.down }.average().toLong() }
    val maxDown = remember(points) { points.maxOf { it.down } }
    val maxUp = remember(points) { points.maxOf { it.up } }

    MmaCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("نمودار ترافیک", "Traffic chart"), fontWeight = FontWeight.SemiBold, color = MmaText, modifier = Modifier.weight(1f))
            Legend(down, "↓")
            Spacer(Modifier.width(10.dp))
            Legend(up, "↑")
        }
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height(height)) {
            Canvas(Modifier.fillMaxWidth().height(height)) {
                val w = size.width
                val h = size.height
                val grid = Color.White.copy(alpha = 0.07f)
                val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 8f))
                for (i in 1..3) {
                    val y = h * i / 4f
                    drawLine(grid, Offset(0f, y), Offset(w, y), strokeWidth = 1f, pathEffect = dash)
                }
                val n = points.size
                if (n < 2) return@Canvas
                val step = w / (n - 2).coerceAtLeast(1)
                val shift = step * glide.value
                val top = peak.coerceAtLeast(1f)
                fun yOf(v: Long) = h - 4.dp.toPx() - (v / top).coerceIn(0f, 1f) * (h - 10.dp.toPx())

                fun line(sel: (TrafficHistory.Point) -> Long): Path {
                    val path = Path()
                    var px = 0f
                    var py = 0f
                    for (i in 0 until n) {
                        val x = i * step - shift
                        val y = yOf(sel(points[i]))
                        if (i == 0) path.moveTo(x, y) else {
                            val cx = (px + x) / 2f
                            path.cubicTo(cx, py, cx, y, x, y)
                        }
                        px = x; py = y
                    }
                    return path
                }

                val dPath = line { it.down }
                val fill = Path().apply {
                    addPath(dPath)
                    lineTo((n - 1) * step - shift, h)
                    lineTo(-shift, h)
                    close()
                }
                drawPath(fill, Brush.verticalGradient(listOf(down.copy(alpha = 0.30f), down.copy(alpha = 0.0f))))
                drawPath(dPath, down, style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round))
                drawPath(line { it.up }, up, style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round))

                // The newest point: a dot with a soft pulse.
                val lx = (n - 1) * step - shift
                val ly = yOf(points.last().down)
                val pulse = 0.5f + 0.5f * kotlin.math.sin(clock.value * 4f)
                if (active) {
                    drawCircle(down.copy(alpha = 0.25f * pulse + 0.1f), radius = 4.dp.toPx() + 6.dp.toPx() * pulse, center = Offset(lx, ly))
                }
                drawCircle(down, radius = 3.dp.toPx(), center = Offset(lx, ly))
            }
            if (!active) {
                Text(
                    tr("پس از اتصال، نمودار زنده اینجا کشیده می‌شود", "The live chart is drawn here once connected"),
                    fontSize = 12.sp, color = MmaTextDim, textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 12.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(tr("اوج ↓ ", "Peak ↓ ") + LiveStatus.rate(maxDown), fontSize = 11.5.sp, color = MmaTextDim, fontFamily = FontFamily.Monospace)
            Text(tr("میانگین ↓ ", "Avg ↓ ") + LiveStatus.rate(avgDown), fontSize = 11.5.sp, color = MmaTextDim, fontFamily = FontFamily.Monospace)
            Text(tr("اوج ↑ ", "Peak ↑ ") + LiveStatus.rate(maxUp), fontSize = 11.5.sp, color = MmaTextDim, fontFamily = FontFamily.Monospace)
        }
    }
}

@Composable
private fun Legend(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(4.dp))
        Text(label, fontSize = 12.sp, color = color, fontWeight = FontWeight.Bold)
    }
}

// ------------------------------------------------------------------------------------------------
// Any method, by its home id: state and the connect button, the way the home page does it
// ------------------------------------------------------------------------------------------------

/** The live connection as the home page sees it. */
@Composable
fun rememberMethodConn(): com.mlmvpn.scanner.widget.WidgetLive.Conn {
    val context = LocalContext.current
    remember { runCatching { com.mlmvpn.scanner.widget.WidgetLive.now(context) } }
    val conn by com.mlmvpn.scanner.widget.WidgetLive.conn.collectAsState()
    return conn
}

/** What the power ring of method [id] shows for [conn]. */
fun heroPhaseOf(conn: com.mlmvpn.scanner.widget.WidgetLive.Conn, id: String): HeroPhase = when {
    conn.method == id && conn.up -> HeroPhase.UP
    conn.method == id && conn.busy -> HeroPhase.BUSY
    else -> HeroPhase.IDLE
}

/**
 * Connects method [id] the way its home tile does (the same readiness check, the same services),
 * or disconnects it when it is the one up. [onSetup] runs when the method needs something done on
 * its page first; the reason is shown as a toast.
 */
@Composable
fun rememberMethodToggle(id: String, onSetup: () -> Unit = {}): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val gate = rememberVpnGate()
    return remember(id) {
        {
            val now = runCatching { com.mlmvpn.scanner.widget.WidgetLive.now(context) }
                .getOrDefault(com.mlmvpn.scanner.widget.WidgetLive.Conn())
            if (now.method == id && now.busy) {
                if (id == "hysteria2") com.mlmvpn.scanner.engines.hysteria2.Hysteria2Engine.disconnectAsync(context)
                com.mlmvpn.scanner.widget.WidgetConnect.disconnect(context)
            } else if (com.mlmvpn.scanner.data.ScanGuard.isScanBusy()) {
                Toast.makeText(context, tr("اول اسکن در حال اجرا را متوقف کنید.", "Stop the running scan first."), Toast.LENGTH_SHORT).show()
            } else if (!com.mlmvpn.scanner.ui.tunnel.TunnelController.hasNetwork(context)) {
                Toast.makeText(context, tr("گوشی به هیچ شبکه‌ای وصل نیست.", "The phone is not on any network."), Toast.LENGTH_SHORT).show()
            } else {
                scope.launch {
                    val ready = com.mlmvpn.scanner.widget.WidgetConnect.readiness(context, id)
                    when (ready) {
                        is com.mlmvpn.scanner.widget.WidgetConnect.Ready.Setup -> {
                            if (ready.reason.isNotBlank()) Toast.makeText(context, ready.reason, Toast.LENGTH_LONG).show()
                            onSetup()
                        }
                        is com.mlmvpn.scanner.widget.WidgetConnect.Ready.No ->
                            Toast.makeText(context, ready.reason, Toast.LENGTH_LONG).show()
                        else -> gate {
                            if (id == "hysteria2") {
                                scope.launch {
                                    if (now.busy) com.mlmvpn.scanner.widget.WidgetConnect.disconnect(context)
                                    withContext(Dispatchers.IO) {
                                        var waited = 0
                                        while (!com.mlmvpn.scanner.widget.WidgetConnect.allDown(context) && waited < 6_000) {
                                            delay(250); waited += 250
                                        }
                                        com.mlmvpn.scanner.ui.tunnel.TunnelExclusion.releaseForXray(context)
                                    }
                                    com.mlmvpn.scanner.engines.hysteria2.Hysteria2Engine.autoConnectAsync(context)
                                }
                            } else {
                                com.mlmvpn.scanner.widget.WidgetConnectService.start(context, id, null)
                            }
                        }
                    }
                }
            }
            Unit
        }
    }
}

/** The hero's words for a method's state, the same on every page. */
fun heroTitle(phase: HeroPhase, name: String, other: String? = null): String = when (phase) {
    HeroPhase.UP -> tr("وصل است · $name", "Connected · $name")
    HeroPhase.BUSY -> tr("در حال اتصال…", "Connecting…")
    HeroPhase.FAIL -> tr("وصل نشد", "Could not connect")
    HeroPhase.IDLE -> if (other != null) tr("الان «$other» وصل است", "$other is connected now") else tr("آماده‌ی اتصال", "Ready to connect")
}

fun heroButton(phase: HeroPhase): String = when (phase) {
    HeroPhase.UP -> tr("قطع اتصال", "Disconnect")
    HeroPhase.BUSY -> tr("لغو", "Cancel")
    else -> tr("اتصال", "Connect")
}

/**
 * Rows 1–4 for method [id] with no engine-specific wiring: state from the home page's live
 * connection, the button through [rememberMethodToggle]. For pages whose engine has no screen
 * state of its own to show.
 */
@Composable
fun MethodTop(
    id: String,
    name: String,
    accent: Color,
    stats: List<EngineStat>,
    idleDetail: String? = null,
    art: Int? = null,
    onSetup: () -> Unit = {},
    between: (@Composable () -> Unit)? = null,
) {
    val conn = rememberMethodConn()
    val phase = heroPhaseOf(conn, id)
    val toggle = rememberMethodToggle(id, onSetup)
    val otherApp = conn.method?.takeIf { it != id && conn.busy }
        ?.let { com.mlmvpn.scanner.widget.WidgetMethods.app(it) }
    val other = otherApp?.let { androidx.compose.ui.res.stringResource(it.labelRes) }
    EngineTop(
        phase = phase,
        title = heroTitle(phase, name, other),
        detail = if (phase == HeroPhase.IDLE) idleDetail else null,
        accent = accent,
        primaryLabel = heroButton(phase),
        onPrimary = toggle,
        stats = stats,
        live = phase == HeroPhase.UP,
        since = conn.since.takeIf { it > 0 && phase == HeroPhase.UP },
        art = art,
        between = between,
    )
}

/**
 * Rows 1–4 for a page that is a tool rather than a connection of its own (the Lab, the Config
 * Hunter…): it shows whatever is connected now, and its button disconnects that or starts Smart
 * Connect -- so every page still opens with the connect control, in the same order.
 */
@Composable
fun ToolTop(
    name: String,
    accent: Color,
    stats: List<EngineStat>,
    idleDetail: String? = null,
    art: Int? = null,
    between: (@Composable () -> Unit)? = null,
) {
    val conn = rememberMethodConn()
    val id = conn.method?.takeIf { conn.busy } ?: "smart"
    val phase = heroPhaseOf(conn, id)
    val toggle = rememberMethodToggle(id)
    val label = com.mlmvpn.scanner.widget.WidgetMethods.app(id)?.let { androidx.compose.ui.res.stringResource(it.labelRes) } ?: name
    EngineTop(
        phase = phase,
        title = if (phase == HeroPhase.IDLE) tr("آماده‌ی اتصال هوشمند", "Ready for Smart Connect") else heroTitle(phase, label),
        detail = if (phase == HeroPhase.IDLE) idleDetail else null,
        accent = accent,
        primaryLabel = if (phase == HeroPhase.IDLE) tr("اتصال هوشمند", "Smart Connect") else heroButton(phase),
        onPrimary = toggle,
        stats = stats,
        live = phase == HeroPhase.UP,
        since = conn.since.takeIf { it > 0 && phase == HeroPhase.UP },
        art = art,
        between = between,
    )
}
