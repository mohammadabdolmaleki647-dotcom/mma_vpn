package com.mlmvpn.scanner.ui.home

import androidx.compose.ui.graphics.graphicsLayer
import com.mlmvpn.scanner.ui.mma.bounceClick
import android.text.format.DateUtils
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.composed
import com.mlmvpn.scanner.ui.mma.riseIn
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mlmvpn.scanner.R
import com.mlmvpn.scanner.data.LiveStatus
import com.mlmvpn.scanner.data.ScanGuard
import com.mlmvpn.scanner.engines.configs.ConfigsHub
import com.mlmvpn.scanner.engines.hysteria2.Hysteria2Engine
import com.mlmvpn.scanner.engines.scout.ScoutEngine
import com.mlmvpn.scanner.ui.mma.rememberVpnGate
import com.mlmvpn.scanner.ui.theme.Nova
import com.mlmvpn.scanner.ui.tunnel.TunnelController
import com.mlmvpn.scanner.ui.tunnel.TunnelExclusion
import com.mlmvpn.scanner.widget.WidgetConnect
import com.mlmvpn.scanner.widget.WidgetConnectService
import com.mlmvpn.scanner.widget.WidgetLive
import com.mlmvpn.scanner.widget.WidgetMethods
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * «شب طلایی» (Gold Night) -- the home screen from 1.5.0, built from the design the user picked.
 *
 * Black, gold glass and a gold-dotted world map. Three pages share one bottom bar:
 *  - Home: the name and the official channel up top, the live status pill (engine, exit IP,
 *    speed and totals), the gold power ring over the map, four figures, the best methods on this
 *    internet as a grid, Smart connect, and what MMA Scout measured here.
 *  - VPNs: every way of connecting, grouped.
 *  - Tools: everything else, grouped, under a Smart connect card.
 * «کانفیگ‌ها» and «تنظیمات» in the bar open their own screens.
 *
 * A tile: tap opens the method's page, hold connects it straight away (as the planets did).
 */
@Composable
fun GoldHome(
    isRunning: Boolean,
    showTraffic: Boolean,
    @Suppress("UNUSED_PARAMETER") trafficDown: Float,
    @Suppress("UNUSED_PARAMETER") trafficUp: Float,
    onOpen: (HomeApp) -> Unit,
    onOpenUpdate: () -> Unit = {},
    @Suppress("UNUSED_PARAMETER") onOpenSetting: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val gate = rememberVpnGate()

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            runCatching { ScoutEngine.init(context) }
            runCatching { ConfigsHub.init(context) }
        }
    }
    val scout by ScoutEngine.ui.collectAsState()
    val configItems by ConfigsHub.items.collectAsState()
    val workingConfigs = remember(configItems) { configItems.count { it.working } }
    val live = ActiveEngines.ids()

    var conn by remember { mutableStateOf(WidgetLive.Conn()) }
    LaunchedEffect(Unit) {
        while (true) {
            conn = withContext(Dispatchers.Default) { runCatching { WidgetLive.now(context) }.getOrDefault(WidgetLive.Conn()) }
            delay(1_000)
        }
    }

    val all = remember { (HomeDestinations.GRID_DEFAULT + HomeDestinations.DOCK).distinctBy { it.id } }
    val methods = remember(all) { all.filter { Orbit.isPlanet(it.id) } }
    val readings = remember(scout.run) { Orbit.readings(scout.run) }
    val ranked = remember(methods, readings) { Orbit.rank(methods, readings) }

    var tab by rememberSaveable { mutableStateOf(GoldTab.HOME) }
    BackHandler(enabled = tab != GoldTab.HOME) { tab = GoldTab.HOME }

    // Round 36: one frame clock, read only inside draw lambdas -- before, the whole home was
    // recomposed on every frame just to move the stars, which is what made the motion stutter.
    // It stops off screen and when the phone's "remove animations" setting is on.
    val clock = com.mlmvpn.scanner.ui.mma.rememberMotionClock()
    val time: () -> Float = remember(clock) { { clock.value } }

    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    fun byId(id: String) = all.firstOrNull { it.id == id }

    fun disconnect() {
        val now = runCatching { WidgetLive.now(context) }.getOrDefault(WidgetLive.Conn())
        if (now.method == "hysteria2") Hysteria2Engine.disconnectAsync(context)
        WidgetConnect.disconnect(context)
    }

    fun connect(app: HomeApp) {
        val now = runCatching { WidgetLive.now(context) }.getOrDefault(WidgetLive.Conn())
        if (now.method == app.id && now.busy) {
            disconnect()
            return
        }
        if (ScanGuard.isScanBusy()) { toast(context.getString(R.string.orbit_scan_busy)); return }
        if (!TunnelController.hasNetwork(context)) { toast(context.getString(R.string.orbit_no_net)); return }
        scope.launch {
            val ready = if (app.id == "hysteria2" || WidgetMethods.isMethod(app.id)) WidgetConnect.readiness(context, app.id)
            else WidgetConnect.Ready.Setup("")
            when (ready) {
                is WidgetConnect.Ready.Setup -> {
                    if (ready.reason.isNotBlank()) toast(ready.reason)
                    onOpen(app)
                }
                is WidgetConnect.Ready.No -> toast(ready.reason)
                else -> gate {
                    if (app.id == "hysteria2") {
                        scope.launch {
                            if (now.busy) WidgetConnect.disconnect(context)
                            withContext(Dispatchers.IO) {
                                var waited = 0
                                while (!WidgetConnect.allDown(context) && waited < 6_000) { delay(250); waited += 250 }
                                TunnelExclusion.releaseForXray(context)
                            }
                            Hysteria2Engine.autoConnectAsync(context)
                        }
                    } else {
                        WidgetConnectService.start(context, app.id, null)
                    }
                }
            }
        }
    }

    fun tapPower() {
        val now = runCatching { WidgetLive.now(context) }.getOrDefault(WidgetLive.Conn())
        if (now.busy || isRunning) { disconnect(); return }
        val best = ranked.firstOrNull { it.tier <= 1 }
        when {
            best != null -> connect(best.app)
            byId("smart") != null -> connect(byId("smart")!!)
            else -> {
                toast(context.getString(R.string.orbit_best_none))
                byId("scout")?.let(onOpen)
            }
        }
    }

    val activeId = conn.method?.takeIf { conn.busy }
    val activeApp = activeId?.let { id -> all.firstOrNull { it.id == id } }

    CompositionLocalProvider(LocalContentColor provides Gold.Text, LocalGoldTime provides time) {
        Box(Modifier.fillMaxSize().background(Gold.Ink)) {
            GoldBackdrop(time)

            AnimatedContent(
                targetState = tab,
                transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
                label = "goldTab",
                modifier = Modifier.fillMaxSize(),
            ) { t ->
                when (t) {
                    GoldTab.HOME -> HomePage(
                        conn = conn,
                        activeApp = activeApp,
                        showTraffic = showTraffic,
                        ranked = ranked,
                        live = live,
                        workingConfigs = workingConfigs,
                        methodCount = methods.size,
                        scoutRunning = scout.running,
                        scoutDone = scout.tasksDone,
                        scoutTotal = max(scout.tasksTotal, scout.tasksDone),
                        measuredAt = scout.run?.finishedAt,
                        time = time,
                        onPower = { tapPower() },
                        onPowerHold = { byId("scout")?.let(onOpen) },
                        onOpen = onOpen,
                        onConnect = { connect(it) },
                        onMore = { tab = GoldTab.VPNS },
                        onUsage = { byId("usage")?.let(onOpen) },
                        onUpdate = { byId("update")?.let(onOpen) ?: onOpenUpdate() },
                        onScout = { byId("scout")?.let(onOpen) },
                        onSmartTap = {
                            if (conn.busy || isRunning) disconnect() else byId("smart")?.let { connect(it) }
                        },
                        onSmartOpen = { byId("smart")?.let(onOpen) },
                    )
                    GoldTab.VPNS -> VpnsPage(all, ranked, activeId, live, onOpen = onOpen, onConnect = { connect(it) })
                    GoldTab.TOOLS -> ToolsPage(
                        all, methods,
                        onOpen = onOpen,
                        onSmartOpen = { byId("smart")?.let(onOpen) },
                    )
                }
            }

            GoldNav(
                tab = tab,
                up = conn.up,
                busy = conn.busy,
                time = time,
                modifier = Modifier.align(Alignment.BottomCenter),
                onVpns = { tab = GoldTab.VPNS },
                onTools = { tab = GoldTab.TOOLS },
                onCenter = { if (tab == GoldTab.HOME) tapPower() else tab = GoldTab.HOME },
                onConfigs = { byId("configs")?.let(onOpen) },
                onSettings = { byId("settings")?.let(onOpen) },
            )
        }
    }
}

enum class GoldTab { HOME, VPNS, TOOLS }

/**
 * The home's frame clock for anything deep in the pages (cards, tiles, figures) -- read it only
 * inside draw lambdas. Round 38: before, only the backdrop (hidden under the cards) and the bottom
 * bar read the clock, so the home page itself looked frozen while its bar moved.
 */
internal val LocalGoldTime = androidx.compose.runtime.staticCompositionLocalOf<() -> Float> { { 0f } }

/**
 * A light that sweeps diagonally across a card every [period] seconds (staggered by [phase]),
 * with a brighter glint along its top rim. Put it after the card's clip so it stays inside.
 */
internal fun Modifier.goldSheen(period: Float = 7f, phase: Float = 0f, tint: Color = Gold.Light, strength: Float = 1f): Modifier =
    composed {
        val time = LocalGoldTime.current
        this.drawWithContent {
            drawContent()
            val t = time()
            val p = ((((t + phase) % period) + period) % period) / 1.7f
            if (p < 1f) {
                val w = size.width
                val h = size.height
                val e = p * p * (3f - 2f * p)
                val x = -w * 0.35f + w * 1.7f * e
                val a = kotlin.math.sin(p * 3.1416f) * strength
                drawRect(
                    Brush.linearGradient(
                        listOf(Color.Transparent, tint.copy(alpha = 0.10f * a), Color.White.copy(alpha = 0.13f * a), tint.copy(alpha = 0.10f * a), Color.Transparent),
                        start = Offset(x - w * 0.22f, 0f), end = Offset(x + w * 0.22f, h),
                    ),
                )
                drawLine(
                    Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.55f * a), Color.Transparent), startX = x - w * 0.16f, endX = x + w * 0.16f),
                    Offset(x - w * 0.16f, 0.8.dp.toPx()), Offset(x + w * 0.16f, 0.8.dp.toPx()), strokeWidth = 1.2.dp.toPx(),
                )
            }
        }
    }

/** The palette of the Gold Night pages. */
internal object Gold {
    val Ink = Color(0xFF060608)
    val Gold = Color(0xFFE8B04B)
    val Light = Color(0xFFF6D58E)
    val Deep = Color(0xFFC68A33)
    val OnGold = Color(0xFF1C1305)
    val Text = Color(0xFFF5F3EE)
    val Dim = Color(0xFFB8B2A7)
    val Faint = Color(0xFF8E887C)
    val Green = Color(0xFF34D399)
    val Blue = Color(0xFF60A5FA)
    val Amber = Color(0xFFF59E0B)
    val Purple = Color(0xFFA78BFA)
    val Red = Color(0xFFF87171)
    val CardTop = Color(0xFF1A1813)
    val CardLow = Color(0xFF0E0D0B)
}

// ───────────────────────────────────────── building blocks ─────────────────────────────────────────

/** A gold glass card: dark warm fill, a light top, a thin gold rim. */
@Composable
internal fun Modifier.goldGlass(
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(22.dp),
    rim: Color = Gold.Gold,
    rimAlpha: Float = 0.22f,
): Modifier = this
    .clip(shape)
    .background(Brush.verticalGradient(listOf(Gold.CardTop.copy(alpha = 0.94f), Gold.CardLow.copy(alpha = 0.94f))), shape)
    .border(1.dp, Brush.verticalGradient(listOf(rim.copy(alpha = rimAlpha * 1.5f), rim.copy(alpha = rimAlpha * 0.5f))), shape)

/**
 * Stars, two gold swooshes and two warm glows, behind every page. Round 36: the glows breathe,
 * the swooshes sway and a light runs along each of them, and now and then a star shoots.
 */
@Composable
private fun GoldBackdrop(time: () -> Float) {
    val stars = remember {
        val r = Random(2026)
        // Round 38b: twice as many, larger and brighter; a third are gold and glow; all drift slowly up.
        List(170) { floatArrayOf(r.nextFloat(), r.nextFloat(), 0.8f + r.nextFloat() * 1.8f, 0.40f + r.nextFloat() * 0.55f, 0.6f + r.nextFloat() * 2.2f, r.nextFloat() * 6.28f, r.nextFloat(), 0.004f + r.nextFloat() * 0.012f) }
    }
    Canvas(Modifier.fillMaxSize()) {
        val t = time()
        val w = size.width
        val h = size.height
        val breathe = (sin(t * 0.55f) + 1f) / 2f
        drawRect(Brush.radialGradient(listOf(Gold.Gold.copy(alpha = 0.13f + 0.09f * breathe), Color.Transparent), center = Offset(w * (0.5f + 0.04f * sin(t * 0.21f)), -h * 0.05f), radius = max(w, h) * (0.58f + 0.04f * breathe)))
        drawRect(Brush.radialGradient(listOf(Gold.Gold.copy(alpha = 0.07f + 0.04f * (1f - breathe)), Color.Transparent), center = Offset(w, h * (0.85f + 0.03f * sin(t * 0.17f))), radius = max(w, h) * 0.5f))
        for (s in stars) {
            val tw = 0.15f + 0.85f * ((sin(t * s[4] + s[5]) + 1f) / 2f)
            val y = ((s[1] - t * s[7]) % 1f + 1f) % 1f
            val o = Offset((s[0] + 0.01f * sin(t * 0.3f + s[5])) * w, y * h)
            val gold = s[6] < 0.34f
            val col = if (gold) Gold.Light else Color.White
            val rad = s[2] * density * (0.8f + 0.4f * tw)
            if (gold || s[2] > 2.1f) {
                drawCircle(Brush.radialGradient(listOf(col.copy(alpha = 0.45f * tw), Color.Transparent), center = o, radius = rad * 4.5f), radius = rad * 4.5f, center = o)
            }
            drawCircle(col.copy(alpha = (s[3] * tw).coerceIn(0f, 1f)), radius = rad, center = o)
        }
        // A shooting star every four seconds, crossing in the first 1.1 s of its slot.
        val slot = (t / 4f).toInt()
        val f = (t % 4f) / 1.1f
        if (f < 1f) {
            val rr = Random(slot * 31 + 7)
            val sx = w * (0.15f + rr.nextFloat() * 0.6f)
            val sy = h * (0.05f + rr.nextFloat() * 0.3f)
            val len = w * 0.28f
            val head = Offset(sx + len * f, sy + len * 0.42f * f)
            val tail = Offset(head.x - len * 0.35f, head.y - len * 0.35f * 0.42f)
            val a = sin(f * 3.1416f)
            drawLine(Brush.linearGradient(listOf(Color.Transparent, Gold.Light.copy(alpha = a)), start = tail, end = head), tail, head, strokeWidth = 2.4.dp.toPx(), cap = StrokeCap.Round)
            drawCircle(Brush.radialGradient(listOf(Gold.Light.copy(alpha = 0.7f * a), Color.Transparent), center = head, radius = 8.dp.toPx()), radius = 8.dp.toPx(), center = head)
            drawCircle(Color.White.copy(alpha = a), radius = 2.2.dp.toPx(), center = head)
        }
        fun swoosh(y0: Float, y1: Float, y2: Float, y3: Float, a: Float, phase: Float) {
            val sway = 0.012f * sin(t * 0.35f + phase)
            val p = Path().apply {
                moveTo(-w * 0.1f, h * (y0 + sway))
                cubicTo(w * 0.3f, h * (y1 - sway), w * 0.7f, h * (y2 + sway), w * 1.1f, h * (y3 - sway))
            }
            val brush = Brush.horizontalGradient(listOf(Color.Transparent, Gold.Gold.copy(alpha = a), Gold.Light.copy(alpha = a), Color.Transparent))
            drawPath(p, brush, style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round), alpha = 0.15f)
            drawPath(p, brush, style = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Round))
            // The light that runs along it.
            val run = ((t * 0.11f + phase) % 1f) * 1.6f - 0.3f
            val glint = Brush.horizontalGradient(
                listOf(Color.Transparent, Color.White.copy(alpha = 0.55f * a), Color.Transparent),
                startX = w * (run - 0.12f), endX = w * (run + 0.12f),
            )
            drawPath(p, glint, style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round))
        }
        swoosh(0.20f, 0.12f, 0.05f, -0.02f, 0.55f, 0f)
        swoosh(0.78f, 0.66f, 0.62f, 0.50f, 0.35f, 0.5f)
    }
}

@Composable
private fun RoundGlass(onClick: () -> Unit, size: Dp = 42.dp, dot: Boolean = false, content: @Composable () -> Unit) {
    Box(Modifier.size(size)) {
        Box(
            Modifier.matchParentSize().goldGlass(CircleShape, rimAlpha = 0.18f).bounceClick(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { content() }
        if (dot) Box(Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 7.dp).size(8.dp).clip(CircleShape).background(Color(0xFFEF4444)))
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text.uppercase(), color = Gold.Gold, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp,
        modifier = Modifier.padding(start = 4.dp, top = 16.dp, bottom = 8.dp),
    )
}

/** The glyph of a destination: its Material glyph in its own colour. */
@Composable
private fun AppGlyph(app: HomeApp, tint: Color, size: Dp) {
    Icon(app.icon, contentDescription = null, tint = tint, modifier = Modifier.size(size))
}

/**
 * One method/tool tile: a tinted glass square with the glyph in the app's colour and the name
 * under it. [selected] draws it in gold with a star; [live] adds a green dot.
 */
@Composable
private fun GoldTile(
    app: HomeApp,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    live: Boolean = false,
    box: Dp = 54.dp,
    onTap: () -> Unit,
    onHold: (() -> Unit)? = null,
) {
    val tap by rememberUpdatedState(onTap)
    val hold by rememberUpdatedState(onHold)
    val tint = if (selected) Gold.Light else app.tint
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier.pointerInput(Unit) {
            detectTapGestures(onTap = { tap() }, onLongPress = { hold?.invoke() ?: tap() })
        },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val glowTime = LocalGoldTime.current
        Box(
            Modifier.size(box).drawBehind {
                // The current method glows and breathes; a live one glows green, softly.
                if (selected || live) {
                    val tt = glowTime()
                    val b = (sin(tt * 2f) + 1f) / 2f
                    val col = if (selected) Gold.Gold else Gold.Green
                    drawRoundRect(
                        col.copy(alpha = (if (selected) 0.35f else 0.18f) * (0.5f + 0.5f * b)),
                        topLeft = Offset(-3.dp.toPx(), -3.dp.toPx()),
                        size = Size(size.width + 6.dp.toPx(), size.height + 6.dp.toPx()),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(19.dp.toPx()),
                        style = Stroke(2.dp.toPx()),
                    )
                }
            },
        ) {
            Box(
                Modifier.matchParentSize().clip(shape)
                    .background(Brush.verticalGradient(listOf(tint.copy(alpha = 0.20f), tint.copy(alpha = 0.06f))))
                    .background(Color(0xFF0C0B09).copy(alpha = 0.55f))
                    .border(
                        if (selected) 1.5.dp else 1.dp,
                        if (selected) Gold.Light else tint.copy(alpha = 0.30f),
                        shape,
                    ),
                contentAlignment = Alignment.Center,
            ) { AppGlyph(app, tint, box * 0.46f) }
            if (selected) {
                Box(
                    Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-6).dp).size(18.dp).clip(CircleShape)
                        .background(Brush.verticalGradient(listOf(Color(0xFFF8D58A), Gold.Deep))),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Default.Star, contentDescription = null, tint = Gold.OnGold, modifier = Modifier.size(11.dp)) }
            } else if (live) {
                Box(Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-3).dp).size(10.dp).clip(CircleShape).background(Gold.Green).border(1.5.dp, Gold.Ink, CircleShape))
            }
        }
        Spacer(Modifier.height(5.dp))
        Text(
            stringResource(app.labelRes), color = if (selected) Gold.Light else Gold.Text,
            fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, modifier = Modifier.requiredWidth(box + 18.dp),
        )
    }
}

/** A tile grid with [cols] columns. */
@Composable
private fun TileGrid(
    apps: List<HomeApp>,
    cols: Int,
    activeId: String?,
    live: Set<String>,
    box: Dp = 54.dp,
    onOpen: (HomeApp) -> Unit,
    onConnect: ((HomeApp) -> Unit)?,
    trailing: (@Composable () -> Unit)? = null,
) {
    val cells: List<Any> = apps + (if (trailing != null) listOf(Unit) else emptyList())
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        cells.chunked(cols).forEachIndexed { ri, row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEachIndexed { ci, cell ->
                    Box(Modifier.weight(1f).riseIn(ri + ci), contentAlignment = Alignment.TopCenter) {
                        if (cell is HomeApp) {
                            GoldTile(
                                cell, selected = cell.id == activeId, live = cell.id in live, box = box,
                                onTap = { onOpen(cell) }, onHold = onConnect?.let { c -> { c(cell) } },
                            )
                        } else trailing?.invoke()
                    }
                }
                repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

// ───────────────────────────────────────────── home ─────────────────────────────────────────────

@Composable
private fun HomePage(
    conn: WidgetLive.Conn,
    activeApp: HomeApp?,
    showTraffic: Boolean,
    ranked: List<Orbit.Ranked>,
    live: Set<String>,
    workingConfigs: Int,
    methodCount: Int,
    scoutRunning: Boolean,
    scoutDone: Int,
    scoutTotal: Int,
    measuredAt: Long?,
    time: () -> Float,
    onPower: () -> Unit,
    onPowerHold: () -> Unit,
    onOpen: (HomeApp) -> Unit,
    onConnect: (HomeApp) -> Unit,
    onMore: () -> Unit,
    onUsage: () -> Unit,
    onUpdate: () -> Unit,
    onScout: () -> Unit,
    onSmartTap: () -> Unit,
    onSmartOpen: () -> Unit,
) {
    val engine = activeApp?.let { stringResource(it.labelRes) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding()
            .padding(horizontal = 16.dp).padding(top = 6.dp, bottom = 120.dp),
    ) {
        // ── header: the mark, the name, the channel, usage and «آپدیت» ──
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(
                painterResource(R.drawable.ic_mma_logo), contentDescription = "MMA",
                modifier = Modifier.size(46.dp).drawBehind {
                    // The shield breathes a soft gold halo.
                    val b = (sin(time() * 1.1f) + 1f) / 2f
                    drawCircle(Brush.radialGradient(listOf(Gold.Gold.copy(alpha = 0.16f + 0.18f * b), Color.Transparent)), radius = size.minDimension * (0.62f + 0.12f * b))
                },
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("MMA", color = Gold.Text, fontSize = 24.sp, fontWeight = FontWeight.Black, letterSpacing = 0.5.sp)
                Text(stringResource(R.string.gold_tagline), color = Gold.Dim, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            TelegramButton()
            Spacer(Modifier.width(8.dp))
            RoundGlass(onClick = onUsage) { Icon(Icons.Default.BarChart, stringResource(R.string.gold_usage), tint = Gold.Text, modifier = Modifier.size(20.dp)) }
            Spacer(Modifier.width(8.dp))
            RoundGlass(onClick = onUpdate) { Icon(Icons.Default.Notifications, stringResource(R.string.gold_update), tint = Gold.Text, modifier = Modifier.size(20.dp)) }
        }
        Spacer(Modifier.height(12.dp))

        Box(Modifier.riseIn(0)) { GoldStatusPill(up = conn.up, busy = conn.busy, engine = engine, showTraffic = showTraffic) }

        // ── the power ring over the world ──
        BoxWithConstraints(Modifier.fillMaxWidth().height(250.dp), contentAlignment = Alignment.Center) {
            Image(
                painterResource(R.drawable.gold_worldmap), contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.requiredWidth(maxWidth + 32.dp).height(250.dp).alpha(0.85f),
            )
            WorldPulse(up = conn.up, busy = conn.busy, time = time, modifier = Modifier.requiredWidth(maxWidth + 32.dp).height(250.dp))
            PowerOrb(
                up = conn.up, busy = conn.busy, engine = engine, clock = time,
                size = 196.dp, onTap = onPower, onHold = onPowerHold,
            )
        }

        // ── four figures ──
        var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(conn.up) { while (conn.up) { nowMs = System.currentTimeMillis(); delay(1_000) } }
        val activeMs = activeApp?.let { a -> ranked.firstOrNull { it.app.id == a.id }?.ms }
        val bestMs = activeMs ?: ranked.firstOrNull { it.ms != null }?.ms
        val session = if (conn.up && conn.since > 0) DateUtils.formatElapsedTime(((nowMs - conn.since) / 1000).coerceAtLeast(0)) else "—"
        Row(Modifier.riseIn(1).fillMaxWidth().goldGlass().goldSheen(8f, 0.5f).padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Figure(bestMs?.let { "$it" } ?: "—", if (bestMs != null) "ms" else null, stringResource(R.string.gold_stat_ping), Gold.Green, Modifier.weight(1f))
            FigureDivider()
            Figure(session, null, stringResource(R.string.gold_stat_session), Gold.Blue, Modifier.weight(1f))
            FigureDivider()
            Figure("$workingConfigs", null, stringResource(R.string.gold_stat_configs), Gold.Amber, Modifier.weight(1f))
            FigureDivider()
            Figure("$methodCount", null, stringResource(R.string.gold_stat_methods), Gold.Purple, Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))

        // ── the best methods here, a grid of nine and «بیشتر» ──
        val top = remember(ranked) { ranked.take(9).map { it.app } }
        Box(Modifier.riseIn(2).fillMaxWidth().goldGlass().goldSheen(8f, 2.5f).padding(horizontal = 6.dp, vertical = 14.dp)) {
            TileGrid(
                top, cols = 5, activeId = activeApp?.id, live = live, box = 52.dp,
                onOpen = onOpen, onConnect = onConnect,
                trailing = { MoreTile(onMore) },
            )
        }
        Spacer(Modifier.height(12.dp))

        Box(Modifier.riseIn(3)) { GoldSmartBar(up = conn.up, busy = conn.busy, onTap = onSmartTap, onOpen = onSmartOpen) }
        Spacer(Modifier.height(12.dp))

        // ── what Scout measured here ──
        Column(Modifier.riseIn(4).fillMaxWidth().goldGlass().goldSheen(8f, 6.5f).padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.gold_best_here), color = Gold.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text(
                        when {
                            scoutRunning -> stringResource(R.string.orbit_measuring, scoutDone, scoutTotal)
                            measuredAt != null -> stringResource(
                                R.string.orbit_measured,
                                DateUtils.getRelativeTimeSpanString(measuredAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(),
                            )
                            else -> stringResource(R.string.orbit_not_measured)
                        },
                        color = Gold.Dim, fontSize = 11.5.sp, lineHeight = 16.sp,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Row(
                    Modifier.clip(RoundedCornerShape(999.dp)).border(1.dp, Gold.Gold.copy(alpha = 0.5f), RoundedCornerShape(999.dp))
                        .background(Gold.Gold.copy(alpha = 0.08f)).bounceClick(onClick = onScout).padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.Radar, contentDescription = null, tint = Gold.Light, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(stringResource(R.string.gold_measure_again), color = Gold.Light, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            val measured = ranked.filter { it.tier <= 1 }.take(3)
            if (measured.isNotEmpty()) Spacer(Modifier.height(6.dp))
            measured.forEach { r ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).bounceClick { onOpen(r.app) }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(r.app.tint.copy(alpha = 0.16f))
                            .border(1.dp, r.app.tint.copy(alpha = 0.3f), RoundedCornerShape(11.dp)),
                        contentAlignment = Alignment.Center,
                    ) { AppGlyph(r.app, r.app.tint, 18.dp) }
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(r.app.labelRes), color = Gold.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1)
                    Text(
                        r.ms?.let { "$it ms" } ?: "✓",
                        color = if (r.tier == 0) Gold.Green else Gold.Amber, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace,
                    )
                }
            }
        }
    }
}

@Composable
private fun Figure(value: String, unit: String?, label: String, color: Color, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.Bottom) {
            // A new value rolls in from below and the old one rolls away.
            AnimatedContent(
                targetState = value,
                transitionSpec = {
                    (androidx.compose.animation.slideInVertically(tween(320)) { it / 2 } + fadeIn(tween(320))) togetherWith
                        (androidx.compose.animation.slideOutVertically(tween(220)) { -it / 2 } + fadeOut(tween(200)))
                },
                label = "figure",
            ) { v -> Text(v, color = color, fontSize = 21.sp, fontWeight = FontWeight.Black, maxLines = 1) }
            if (unit != null) Text(unit, color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 2.dp, bottom = 3.dp))
        }
        Text(label, color = color.copy(alpha = 0.9f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun FigureDivider() {
    Box(Modifier.width(1.dp).height(30.dp).background(Color.White.copy(alpha = 0.10f)))
}

@Composable
private fun MoreTile(onClick: () -> Unit) {
    Column(Modifier.bounceClick(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.06f))
                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Default.MoreHoriz, contentDescription = null, tint = Gold.Text, modifier = Modifier.size(24.dp)) }
        Spacer(Modifier.height(5.dp))
        Text(stringResource(R.string.gold_more), color = Gold.Text, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** The status pill: what carries the connection, the IP, the live speed and the totals. */
@Composable
private fun GoldStatusPill(up: Boolean, busy: Boolean, engine: String?, showTraffic: Boolean) {
    val traffic = rememberLiveTraffic(up)
    val (ip, isExit) = rememberShownIp(up, engine)
    val dot = when {
        up -> Gold.Green
        busy -> Gold.Amber
        else -> Color.White.copy(alpha = 0.4f)
    }
    val shape = RoundedCornerShape(22.dp)
    Row(
        Modifier.fillMaxWidth().goldGlass(shape, rimAlpha = if (up) 0.34f else 0.22f).goldSheen(8f, 4.5f).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(dot.copy(alpha = 0.12f)).border(1.dp, dot.copy(alpha = 0.35f), CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Default.ShowChart, contentDescription = null, tint = dot, modifier = Modifier.size(20.dp)) }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val pillTime = LocalGoldTime.current
                Box(
                    Modifier.size(7.dp).drawBehind {
                        // A ring that keeps leaving the dot: slow when connected, quick while connecting.
                        val f = (pillTime() * (if (busy && !up) 1.3f else 0.6f)) % 1f
                        drawCircle(dot.copy(alpha = (1f - f) * 0.6f), radius = size.minDimension * (0.5f + 1.1f * f), style = Stroke(1.dp.toPx()))
                    }.clip(CircleShape).background(dot),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    when {
                        up -> stringResource(R.string.orbit_bar_via, engine ?: "MMA")
                        busy -> engine?.let { "${stringResource(R.string.orbit_bar_connecting)} $it" } ?: stringResource(R.string.orbit_bar_connecting)
                        else -> stringResource(R.string.orbit_bar_off)
                    },
                    color = Gold.Text, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                when {
                    ip != null && isExit -> stringResource(R.string.orbit_bar_exit_ip, ip)
                    ip != null -> stringResource(R.string.orbit_bar_your_ip, ip)
                    up || busy -> stringResource(R.string.orbit_bar_finding_ip)
                    else -> "—"
                },
                color = Gold.Dim, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (up && showTraffic) {
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Row {
                    Text("↑ ${LiveStatus.rate(traffic.up)}", color = Gold.Green, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(8.dp))
                    Text("↓ ${LiveStatus.rate(traffic.down)}", color = Gold.Blue, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                }
                Text(
                    stringResource(R.string.orbit_bar_total, LiveStatus.size(traffic.rx), LiveStatus.size(traffic.tx)),
                    color = Gold.Dim, fontSize = 10.5.sp, maxLines = 1,
                )
            }
        }
    }
}

/**
 * Lights over the world map (Round 38): cities that pulse, a slow scan of light across the map,
 * and -- once connected -- a green route arching over the ring with light travelling along it
 * (gold and dashed while connecting).
 */
@Composable
private fun WorldPulse(up: Boolean, busy: Boolean, time: () -> Float, modifier: Modifier) {
    val cities = remember {
        listOf(0.10f to 0.42f, 0.18f to 0.30f, 0.24f to 0.58f, 0.30f to 0.36f, 0.71f to 0.34f, 0.78f to 0.52f, 0.85f to 0.30f, 0.91f to 0.46f)
    }
    Canvas(modifier) {
        val t = time()
        val w = size.width
        val h = size.height
        // The scan: a soft vertical band of gold drifting across every 9 s.
        val sx = ((t / 9f) % 1f) * w * 1.4f - w * 0.2f
        drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Gold.Gold.copy(alpha = 0.14f), Color.Transparent), startX = sx - w * 0.12f, endX = sx + w * 0.12f))
        cities.forEachIndexed { i, (cx, cy) ->
            val p = Offset(cx * w, cy * h)
            val f = ((t / 3.2f) + i * 0.37f) % 1f
            val lit = (1f - (kotlin.math.abs(p.x - sx) / (w * 0.15f))).coerceIn(0f, 1f)
            drawCircle(Gold.Light.copy(alpha = (1f - f) * 0.75f), radius = (3f + 14f * f).dp.toPx(), center = p, style = Stroke(1.5.dp.toPx()))
            drawCircle(Brush.radialGradient(listOf(Gold.Light.copy(alpha = 0.35f + 0.4f * lit), Color.Transparent), center = p, radius = 9.dp.toPx()), radius = 9.dp.toPx(), center = p)
            drawCircle(Gold.Light.copy(alpha = 0.75f + 0.25f * lit), radius = (2.4f + 1.2f * lit).dp.toPx(), center = p)
        }
        if (up || busy) {
            val a = Offset(cities[3].first * w, cities[3].second * h)
            val b = Offset(cities[4].first * w, cities[4].second * h)
            val ctrl = Offset(w / 2f, -h * 0.28f)
            val route = Path().apply { moveTo(a.x, a.y); quadraticBezierTo(ctrl.x, ctrl.y, b.x, b.y) }
            val col = if (up) Gold.Green else Gold.Light
            drawPath(
                route, col.copy(alpha = if (up) 0.45f else 0.30f + 0.2f * sin(t * 5f)),
                style = Stroke(
                    1.4.dp.toPx(), cap = StrokeCap.Round,
                    pathEffect = if (up) null else androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 6.dp.toPx()), -(t * 30.dp.toPx()) % (12.dp.toPx())),
                ),
            )
            if (up) for (k in 0 until 3) {
                val u = ((t / 2.4f) + k / 3f) % 1f
                val q = Offset(
                    (1 - u) * (1 - u) * a.x + 2 * (1 - u) * u * ctrl.x + u * u * b.x,
                    (1 - u) * (1 - u) * a.y + 2 * (1 - u) * u * ctrl.y + u * u * b.y,
                )
                drawCircle(Brush.radialGradient(listOf(Gold.Green.copy(alpha = 0.6f), Color.Transparent), center = q, radius = 6.dp.toPx()), radius = 6.dp.toPx(), center = q)
                drawCircle(Color.White.copy(alpha = 0.9f), radius = 1.4.dp.toPx(), center = q)
            }
        }
    }
}

/** The gold power ring: tap to connect the best method here or to disconnect; hold for Scout. */
@Composable
private fun PowerOrb(up: Boolean, busy: Boolean, engine: String?, clock: () -> Float, size: Dp, onTap: () -> Unit, onHold: () -> Unit) {
    val tap by rememberUpdatedState(onTap)
    val hold by rememberUpdatedState(onHold)
    val ring = if (up) Gold.Gold else if (busy) Gold.Light else Gold.Gold
    // Round 35: the ring springs under the finger, sends out rings of light while connecting and
    // blooms once when the connection comes up.
    var pressed by remember { mutableStateOf(false) }
    val press by androidx.compose.animation.core.animateFloatAsState(
        if (pressed) 0.92f else 1f, androidx.compose.animation.core.spring(dampingRatio = 0.42f, stiffness = 480f), label = "orbPress",
    )
    val bloom = remember { androidx.compose.animation.core.Animatable(1f) }
    var wasUp by remember { mutableStateOf(up) }
    LaunchedEffect(up) {
        if (up && !wasUp) {
            bloom.snapTo(0f)
            bloom.animateTo(1f, androidx.compose.animation.core.tween(1_200, easing = androidx.compose.animation.core.FastOutSlowInEasing))
        }
        wasUp = up
    }
    Box(
        Modifier.size(size)
            .graphicsLayer { scaleX = press; scaleY = press }
            .clip(CircleShape)
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = { pressed = true; tryAwaitRelease(); pressed = false },
                    onTap = { tap() }, onLongPress = { hold() },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val time = clock()
            val c = Offset(this.size.width / 2f, this.size.height / 2f)
            val r = this.size.minDimension / 2f
            val pulse = if (up) 1f + 0.04f * sin(time * 2.0f) else if (busy) 1f + 0.03f * sin(time * 4.4f) else 1f + 0.02f * sin(time * 1.3f)
            drawCircle(Brush.radialGradient(listOf(Gold.Gold.copy(alpha = 0.42f), Color.Transparent), center = c, radius = r * pulse), radius = r * pulse, center = c)
            // Round 38: the ring is never still. A comet of light circles the outer rim -- gold and
            // slow when idle, green once connected -- and sparks orbit the inner ring the other way.
            if (!(busy && !up)) {
                val comet = if (up) Gold.Green else Gold.Light
                val spin = (time * (if (up) 64f else 38f)) % 360f
                val rr = r * 0.94f
                // Round 38b: brighter and bolder -- a long glowing tail, a thinner hot core and a
                // second, fainter comet on the opposite side.
                for (twin in 0 until 2) {
                    val a0 = if (twin == 0) 1f else 0.55f
                    val sp0 = spin + twin * 180f
                    rotate(sp0, c) {
                        val tail = Brush.sweepGradient(
                            0f to Color.Transparent, 0.38f to comet.copy(alpha = a0), 0.382f to Color.Transparent, 1f to Color.Transparent,
                            center = c,
                        )
                        drawCircle(tail, radius = rr, center = c, style = Stroke(10.dp.toPx(), cap = StrokeCap.Round), alpha = 0.30f)
                        drawCircle(tail, radius = rr, center = c, style = Stroke(4.5.dp.toPx(), cap = StrokeCap.Round))
                        drawCircle(
                            Brush.sweepGradient(
                                0f to Color.Transparent, 0.30f to Color.Transparent, 0.38f to Color.White.copy(alpha = a0), 0.382f to Color.Transparent, 1f to Color.Transparent,
                                center = c,
                            ),
                            radius = rr, center = c, style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round),
                        )
                    }
                    val head = Math.toRadians((sp0 + 0.38f * 360f).toDouble())
                    val hp = Offset(c.x + rr * kotlin.math.cos(head).toFloat(), c.y + rr * kotlin.math.sin(head).toFloat())
                    drawCircle(Brush.radialGradient(listOf(comet.copy(alpha = 0.9f * a0), Color.Transparent), center = hp, radius = 18.dp.toPx()), radius = 18.dp.toPx(), center = hp)
                    drawCircle(Color.White.copy(alpha = a0), radius = 3.dp.toPx(), center = hp)
                }
            }
            for (k in 0 until 8) {
                val ang = Math.toRadians((-(time * 30f) + k * 45f).toDouble())
                val sp = Offset(c.x + r * 0.84f * kotlin.math.cos(ang).toFloat(), c.y + r * 0.84f * kotlin.math.sin(ang).toFloat())
                val tw = 0.25f + 0.75f * ((sin(time * 2.6f + k * 1.7f) + 1f) / 2f)
                drawCircle(Brush.radialGradient(listOf(Gold.Light.copy(alpha = 0.6f * tw), Color.Transparent), center = sp, radius = 7.dp.toPx()), radius = 7.dp.toPx(), center = sp)
                drawCircle(Color.White.copy(alpha = 0.95f * tw), radius = 2.2.dp.toPx(), center = sp)
            }
            if (up) {
                // Calm green ripples while connected.
                for (k in 0 until 2) {
                    val f = ((time / 2.6f) + k * 0.5f) % 1f
                    drawCircle(Gold.Green.copy(alpha = (1f - f) * 0.32f), radius = r * (0.76f + 0.22f * f), center = c, style = Stroke((1.8f - 1.2f * f).dp.toPx()))
                }
            }
            if (busy && !up) {
                for (k in 0 until 3) {
                    val f = ((time * 0.5f) + k / 3f) % 1f
                    drawCircle(Gold.Light.copy(alpha = (1f - f) * 0.40f), radius = r * (0.74f + 0.24f * f), center = c, style = Stroke((2.2f - 1.4f * f).dp.toPx()))
                }
            }
            val b = bloom.value
            if (b < 1f) {
                drawCircle(Gold.Green.copy(alpha = (1f - b) * 0.8f), radius = r * (0.74f + 0.26f * b), center = c, style = Stroke((4f * (1f - b) + 0.8f).dp.toPx()))
            }
            // A breathing rim light under the comets.
            val rim = (sin(time * 1.6f) + 1f) / 2f
            drawCircle(Gold.Light.copy(alpha = 0.14f + 0.16f * rim), radius = r * 0.94f, center = c, style = Stroke(7.dp.toPx()))
            drawCircle(Gold.Light.copy(alpha = 0.55f + 0.3f * rim), radius = r * 0.94f, center = c, style = Stroke(1.8.dp.toPx()))
            drawCircle(Gold.Light.copy(alpha = 0.22f), radius = r * 0.86f, center = c, style = Stroke(1.dp.toPx()))
            val core = r * 0.74f
            drawCircle(Brush.radialGradient(listOf(Color(0xFF26221B), Color(0xFF0B0A09)), center = c - Offset(0f, core * 0.45f), radius = core * 1.5f), radius = core, center = c)
            drawCircle(Brush.radialGradient(listOf(Color.Transparent, Gold.Gold.copy(alpha = 0.22f)), center = c, radius = core), radius = core, center = c)
            drawCircle(ring, radius = core, center = c, style = Stroke(2.2.dp.toPx()))
            if (busy && !up) {
                val sweep = (time * 220f) % 360f
                drawArc(
                    color = Color(0xFFFFF1CC), startAngle = sweep, sweepAngle = 70f, useCenter = false,
                    topLeft = c - Offset(r * 0.86f, r * 0.86f), size = Size(r * 1.72f, r * 1.72f),
                    style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = size * 0.2f)) {
            Icon(Icons.Default.PowerSettingsNew, contentDescription = null, tint = Color.White, modifier = Modifier.size(size * 0.24f))
            Spacer(Modifier.height(2.dp))
            Text(
                when {
                    up -> stringResource(R.string.gold_connected)
                    busy -> stringResource(R.string.gold_connecting)
                    else -> stringResource(R.string.gold_tap_connect)
                },
                color = Color.White, fontSize = if (up || busy) 19.sp else 15.sp, fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center, maxLines = 2, lineHeight = 19.sp,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (up) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(Gold.Green))
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    engine ?: stringResource(R.string.gold_smart_pick),
                    color = Gold.Light, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** «اتصال هوشمند» on the home: what worked on this network, one tap away; hold opens its page. */
@Composable
private fun GoldSmartBar(up: Boolean, busy: Boolean, onTap: () -> Unit, onOpen: () -> Unit) {
    val context = LocalContext.current
    var memory by remember { mutableStateOf<Pair<String, String?>?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            memory = withContext(Dispatchers.IO) { runCatching { com.mlmvpn.scanner.data.NetMemory.describeCurrent(context) }.getOrNull() }
            delay(5_000)
        }
    }
    val tap by rememberUpdatedState(onTap)
    val hold by rememberUpdatedState(onOpen)
    val shape = RoundedCornerShape(22.dp)
    val accent = if (up) Gold.Green else Gold.Gold
    Row(
        Modifier.fillMaxWidth().height(64.dp).clip(shape)
            .background(
                if (up) Brush.horizontalGradient(listOf(Color(0xFF0E3B2C), Color(0xFF0B2A24), Color(0xFF0D2230)))
                else Brush.horizontalGradient(listOf(Color(0xFF3A2A0E), Color(0xFF241A0A), Color(0xFF15110A))),
            )
            .border(1.dp, accent.copy(alpha = 0.45f), shape)
            .pointerInput(Unit) { detectTapGestures(onTap = { tap() }, onLongPress = { hold() }) }
            .padding(start = 12.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(accent.copy(alpha = 0.16f)).border(1.dp, accent.copy(alpha = 0.4f), CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = if (up) Gold.Green else Gold.Light, modifier = Modifier.size(20.dp)) }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                when {
                    up -> stringResource(R.string.gold_smart_up)
                    busy -> stringResource(R.string.gold_smart_busy)
                    else -> stringResource(R.string.gold_smart_idle)
                },
                color = Gold.Text, fontWeight = FontWeight.Bold, fontSize = 14.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            val what = memory?.second
            Text(
                when {
                    memory == null -> stringResource(R.string.gold_smart_nonet)
                    what != null -> stringResource(R.string.gold_smart_worked, what)
                    else -> stringResource(R.string.gold_smart_last)
                },
                color = Gold.Dim, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Box(Modifier.size(40.dp).clip(CircleShape).clickable { hold() }, contentAlignment = Alignment.Center) {
            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = Gold.Text, modifier = Modifier.size(22.dp))
        }
    }
}

// ───────────────────────────────────────────── VPNs ─────────────────────────────────────────────

private val GROUP_CONFIGS = listOf("configs", "quick", "argo", "direct", "hysteria2", "outline", "npv", "nodes", "github", "vpngate", "mae")
private val GROUP_CLOUDFLARE = listOf("warp", "warp_on_warp", "masque", "wireguard", "flux")
private val GROUP_NETWORKS = listOf("psiphon", "tor", "geph", "lantern", "urnetwork", "proton", "windscribe", "fenix", "amnezia", "openvpn")
private val GROUP_EMERGENCY = listOf("emergency_2", "emergency_3", "antisanction", "iran", "fronting")

@Composable
private fun PageHead(title: String, sub: String) {
    Column(Modifier.padding(start = 4.dp, top = 8.dp, bottom = 4.dp)) {
        Text(title, color = Gold.Text, fontSize = 30.sp, fontWeight = FontWeight.Black)
        Text(sub, color = Gold.Dim, fontSize = 13.sp)
    }
}

@Composable
private fun VpnsPage(
    all: List<HomeApp>,
    ranked: List<Orbit.Ranked>,
    activeId: String?,
    live: Set<String>,
    onOpen: (HomeApp) -> Unit,
    onConnect: (HomeApp) -> Unit,
) {
    fun pick(ids: List<String>) = ids.mapNotNull { id -> all.firstOrNull { it.id == id } }
    val recommended = remember(ranked, all) {
        val measured = ranked.filter { it.tier <= 1 }.map { it.app }.take(8)
        measured.ifEmpty { pick(listOf("smart", "quick", "argo", "direct")) }
    }
    val listed = remember(all) { (GROUP_CONFIGS + GROUP_CLOUDFLARE + GROUP_NETWORKS + GROUP_EMERGENCY).toSet() }
    val rest = remember(all) { all.filter { Orbit.isPlanet(it.id) && it.id !in listed } }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding()
            .padding(horizontal = 16.dp).padding(top = 6.dp, bottom = 120.dp),
    ) {
        PageHead(stringResource(R.string.gold_vpns_title), stringResource(R.string.gold_vpns_sub))
        listOf(
            R.string.gold_sec_recommended to recommended,
            R.string.gold_sec_configs to pick(GROUP_CONFIGS),
            R.string.gold_sec_cloudflare to pick(GROUP_CLOUDFLARE),
            R.string.gold_sec_networks to pick(GROUP_NETWORKS),
            R.string.gold_sec_emergency to pick(GROUP_EMERGENCY),
            R.string.gold_sec_more to rest,
        ).forEach { (title, apps) ->
            if (apps.isNotEmpty()) {
                SectionLabel(stringResource(title))
                Box(Modifier.fillMaxWidth().goldGlass().goldSheen(9f, (apps.size % 7).toFloat()).padding(horizontal = 6.dp, vertical = 14.dp)) {
                    TileGrid(apps, cols = 4, activeId = activeId, live = live, box = 56.dp, onOpen = onOpen, onConnect = onConnect)
                }
            }
        }
    }
}

// ───────────────────────────────────────────── tools ─────────────────────────────────────────────

private val TOOLS_CONNECT = listOf("game", "fixed_ip", "lan", "scout", "tgproxy")
private val TOOLS_CONFIGS = listOf("configstudio", "hunter", "freeconfig", "sublink", "configs")
private val TOOLS_UTILITIES = listOf("cloud", "scanner", "widgetstudio", "lab", "usage", "update", "tutorial", "settings")

@Composable
private fun ToolsPage(
    all: List<HomeApp>,
    methods: List<HomeApp>,
    onOpen: (HomeApp) -> Unit,
    onSmartOpen: () -> Unit,
) {
    fun pick(ids: List<String>) = ids.mapNotNull { id -> all.firstOrNull { it.id == id } }
    val listed = remember { (TOOLS_CONNECT + TOOLS_CONFIGS + TOOLS_UTILITIES + "smart").toSet() }
    val leftovers = remember(all, methods) { all.filter { it.id !in listed && it !in methods } }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding()
            .padding(horizontal = 16.dp).padding(top = 6.dp, bottom = 120.dp),
    ) {
        PageHead(stringResource(R.string.gold_tools_title), stringResource(R.string.gold_tools_sub))
        Spacer(Modifier.height(10.dp))
        // The Smart connect card, in gold.
        Row(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(Brush.horizontalGradient(listOf(Color(0xFF4A3613), Color(0xFF2A1F0C), Color(0xFF17120A))))
                .border(1.dp, Gold.Gold.copy(alpha = 0.55f), RoundedCornerShape(22.dp))
                .bounceClick(onClick = onSmartOpen)
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(Gold.Gold.copy(alpha = 0.18f))
                    .border(1.dp, Gold.Gold.copy(alpha = 0.45f), RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = Gold.Light, modifier = Modifier.size(22.dp)) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.gold_smart_idle), color = Gold.Text, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(stringResource(R.string.gold_smart_card_sub), color = Gold.Dim, fontSize = 12.sp, lineHeight = 16.sp)
            }
            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = Gold.Text)
        }
        listOf(
            R.string.gold_sec_connect to pick(TOOLS_CONNECT),
            R.string.gold_sec_config_tools to pick(TOOLS_CONFIGS),
            R.string.gold_sec_utilities to (pick(TOOLS_UTILITIES) + leftovers),
        ).forEach { (title, apps) ->
            if (apps.isNotEmpty()) {
                SectionLabel(stringResource(title))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    apps.chunked(3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { app -> ToolCard(app, Modifier.weight(1f)) { onOpen(app) } }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolCard(app: HomeApp, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier.height(96.dp).goldGlass(shape, rim = app.tint, rimAlpha = 0.20f).bounceClick(onClick = onClick).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(app.tint.copy(alpha = 0.16f))
                .border(1.dp, app.tint.copy(alpha = 0.32f), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) { AppGlyph(app, app.tint, 21.dp) }
        Spacer(Modifier.height(7.dp))
        Text(
            stringResource(app.labelRes), color = Gold.Text, fontSize = 11.5.sp, fontWeight = FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
    }
}

// ───────────────────────────────────────────── the bar ─────────────────────────────────────────────

@Composable
private fun GoldNav(
    tab: GoldTab,
    up: Boolean,
    busy: Boolean,
    time: () -> Float,
    modifier: Modifier,
    onVpns: () -> Unit,
    onTools: () -> Unit,
    onCenter: () -> Unit,
    onConfigs: () -> Unit,
    onSettings: () -> Unit,
) {
    // Round 36: the bar is alive. A pool of light glides (on a spring) under whichever of the five
    // slots is current, a soft sheen sweeps across the glass, gold dust drifts inside it, and the
    // centre ring turns, breathes and sends out rings -- green once connected, faster while connecting.
    val slot = when (tab) { GoldTab.VPNS -> 0f; GoldTab.TOOLS -> 1f; GoldTab.HOME -> 2f }
    val glowX by androidx.compose.animation.core.animateFloatAsState(
        slot, androidx.compose.animation.core.spring(dampingRatio = 0.72f, stiffness = 220f), label = "navGlow",
    )
    val accent by androidx.compose.animation.animateColorAsState(
        when { up -> Gold.Green; busy -> Gold.Light; else -> Gold.Gold }, tween(900), label = "navAccent",
    )
    val busyMix by androidx.compose.animation.core.animateFloatAsState(if (busy && !up) 1f else 0f, tween(600), label = "navBusy")
    val upMix by androidx.compose.animation.core.animateFloatAsState(if (up) 1f else 0f, tween(800), label = "navUp")
    val dust = remember {
        val r = Random(77)
        List(16) { floatArrayOf(r.nextFloat(), r.nextFloat(), 0.012f + r.nextFloat() * 0.03f, 0.7f + r.nextFloat() * 1.0f, r.nextFloat() * 6.28f, 0.8f + r.nextFloat() * 1.6f) }
    }
    Box(
        modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Gold.Ink.copy(alpha = 0.92f), Gold.Ink)))
            .navigationBarsPadding()
            .padding(start = 12.dp, end = 12.dp, top = 18.dp, bottom = 10.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Row(
            Modifier.fillMaxWidth().height(66.dp)
                .goldGlass(RoundedCornerShape(26.dp), rimAlpha = 0.24f)
                .drawBehind {
                    val t = time()
                    val w = size.width
                    val h = size.height
                    val sw = w / 5f
                    val cx = (glowX + 0.5f) * sw
                    // The pool of light under the current slot, and a bright edge above it.
                    drawRect(Brush.radialGradient(listOf(accent.copy(alpha = 0.26f + 0.06f * sin(t * 1.6f)), Color.Transparent), center = Offset(cx, h * 1.05f), radius = sw * 1.25f))
                    drawLine(
                        Brush.horizontalGradient(listOf(Color.Transparent, accent.copy(alpha = 0.95f), Color.Transparent), startX = cx - sw * 0.5f, endX = cx + sw * 0.5f),
                        Offset(cx - sw * 0.5f, 1.dp.toPx()), Offset(cx + sw * 0.5f, 1.dp.toPx()), strokeWidth = 1.6.dp.toPx(),
                    )
                    // A slow sheen across the glass, and a quick one while connecting.
                    fun sheen(period: Float, alpha: Float) {
                        if (alpha <= 0.01f) return
                        val x = ((t / period) % 1f) * w * 1.8f - w * 0.4f
                        drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Gold.Light.copy(alpha = alpha), Color.Transparent), startX = x - w * 0.18f, endX = x + w * 0.18f))
                        drawLine(
                            Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = alpha * 6f), Color.Transparent), startX = x - w * 0.12f, endX = x + w * 0.12f),
                            Offset(x - w * 0.12f, 0.6.dp.toPx()), Offset(x + w * 0.12f, 0.6.dp.toPx()), strokeWidth = 1.dp.toPx(),
                        )
                    }
                    sheen(7.5f, 0.055f)
                    sheen(1.9f, 0.08f * busyMix)
                    // Gold dust.
                    for (d in dust) {
                        val x = ((d[0] + t * d[2]) % 1f) * w
                        val y = h * (0.18f + 0.64f * d[1]) + sin(t * d[3] + d[4]) * 3.dp.toPx()
                        val a = 0.12f + 0.38f * ((sin(t * d[5] + d[4]) + 1f) / 2f)
                        drawCircle(Gold.Light.copy(alpha = a), radius = (0.6f + d[3] * 0.5f).dp.toPx(), center = Offset(x, y))
                    }
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NavItem(Icons.Default.Shield, stringResource(R.string.gold_nav_vpns), tab == GoldTab.VPNS, Modifier.weight(1f), onVpns)
            NavItem(Icons.Default.Work, stringResource(R.string.gold_nav_tools), tab == GoldTab.TOOLS, Modifier.weight(1f), onTools)
            Spacer(Modifier.weight(1f))
            NavItem(Icons.Default.Description, stringResource(R.string.gold_nav_configs), false, Modifier.weight(1f), onConfigs)
            NavItem(Icons.Default.Settings, stringResource(R.string.gold_nav_settings), false, Modifier.weight(1f), onSettings)
        }
        // The centre: a gold ring that rises above the bar -- connect on Home, back to Home elsewhere.
        val pop = remember { androidx.compose.animation.core.Animatable(1f) }
        LaunchedEffect(tab == GoldTab.HOME) {
            pop.snapTo(0.82f)
            pop.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.38f, stiffness = 420f))
        }
        val homeIdle = tab == GoldTab.HOME && !up && !busy
        Box(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 22.dp).size(66.dp),
            contentAlignment = Alignment.Center,
        ) {
            // Drawn past its own bounds on purpose: the halo and the rings spill over the bar.
            Canvas(Modifier.fillMaxSize()) {
                val t = time()
                val c = Offset(size.width / 2f, size.height / 2f)
                val r = size.minDimension / 2f
                val breathe = (sin(t * (1.4f + 2.2f * busyMix)) + 1f) / 2f
                drawCircle(
                    Brush.radialGradient(listOf(accent.copy(alpha = 0.20f + 0.20f * breathe), Color.Transparent), center = c, radius = r * (1.65f + 0.15f * breathe)),
                    radius = r * (1.65f + 0.15f * breathe), center = c,
                )
                // Rings: green and slow once connected, gold and quick while connecting.
                if (upMix > 0.01f) for (k in 0 until 2) {
                    val f = ((t * 0.42f) + k * 0.5f) % 1f
                    drawCircle(Gold.Green.copy(alpha = (1f - f) * 0.45f * upMix), radius = r * (1.0f + 0.75f * f), center = c, style = Stroke(((2.2f * (1f - f)) + 0.5f).dp.toPx()))
                }
                if (busyMix > 0.01f) for (k in 0 until 3) {
                    val f = ((t * 0.9f) + k / 3f) % 1f
                    drawCircle(Gold.Light.copy(alpha = (1f - f) * 0.5f * busyMix), radius = r * (1.0f + 0.55f * f), center = c, style = Stroke(((1.8f * (1f - f)) + 0.4f).dp.toPx()))
                }
                // The turning rim: a slow ring, crossfaded into a fast one while connecting.
                val rim = r + 3.5.dp.toPx()
                fun spin(deg: Float, alpha: Float) {
                    if (alpha <= 0.01f) return
                    rotate(deg % 360f, c) {
                        drawCircle(
                            Brush.sweepGradient(listOf(Color.Transparent, accent.copy(alpha = 0.15f * alpha), Gold.Light.copy(alpha = alpha), Color.White.copy(alpha = alpha), Color.Transparent), center = c),
                            radius = rim, center = c, style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round),
                        )
                    }
                }
                spin(t * 48f, 1f - busyMix)
                spin(t * 230f, busyMix)
                // A spark orbiting the rim.
                val ang = t * (1.1f + 2.6f * busyMix)
                val sp = Offset(c.x + rim * kotlin.math.cos(ang), c.y + rim * sin(ang))
                drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.75f), Color.Transparent), center = sp, radius = 7.dp.toPx()), radius = 7.dp.toPx(), center = sp)
                drawCircle(Color.White, radius = 1.6.dp.toPx(), center = sp)
            }
            Box(
                Modifier.fillMaxSize()
                    .graphicsLayer { scaleX = pop.value; scaleY = pop.value }
                    .clip(CircleShape)
                    .background(Brush.radialGradient(listOf(Color(0xFF2A2318), Color(0xFF0E0C09))))
                    .border(2.dp, Brush.verticalGradient(listOf(Gold.Light, Gold.Deep)), CircleShape)
                    .bounceClick(pressedScale = 0.88f, onClick = onCenter),
                contentAlignment = Alignment.Center,
            ) {
                val icon: ImageVector = when {
                    tab != GoldTab.HOME -> Icons.Default.Home
                    up || busy -> Icons.Default.PowerSettingsNew
                    else -> Icons.Default.RocketLaunch
                }
                AnimatedContent(
                    targetState = icon,
                    transitionSpec = {
                        (androidx.compose.animation.scaleIn(androidx.compose.animation.core.spring(dampingRatio = 0.5f, stiffness = 380f), initialScale = 0.4f) + fadeIn(tween(200))) togetherWith
                            (androidx.compose.animation.scaleOut(tween(160), targetScale = 0.4f) + fadeOut(tween(140)))
                    },
                    label = "navIcon",
                ) { ic ->
                    val tint by androidx.compose.animation.animateColorAsState(
                        if (tab == GoldTab.HOME && up) Gold.Green else Gold.Light, tween(500), label = "navTint",
                    )
                    Icon(
                        ic, contentDescription = stringResource(R.string.gold_nav_home), tint = tint,
                        // The rocket floats while it waits for a tap.
                        modifier = Modifier.size(28.dp).graphicsLayer {
                            if (homeIdle && ic == Icons.Default.RocketLaunch) {
                                val t = time()
                                translationY = sin(t * 2.2f) * 2.2.dp.toPx()
                                rotationZ = sin(t * 1.1f) * 4f
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun NavItem(icon: ImageVector, label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c by androidx.compose.animation.animateColorAsState(if (selected) Gold.Gold else Color(0xFFA8A29A), tween(260), label = "navItemColor")
    val lift by androidx.compose.animation.core.animateFloatAsState(
        if (selected) 1f else 0f, androidx.compose.animation.core.spring(dampingRatio = 0.5f, stiffness = 420f), label = "navItemLift",
    )
    val bar by androidx.compose.animation.core.animateDpAsState(
        if (selected) 18.dp else 0.dp, androidx.compose.animation.core.spring(dampingRatio = 0.65f, stiffness = 380f), label = "navItemBar",
    )
    Column(
        modifier.fillMaxSize().bounceClick(onClick = onClick).padding(top = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            icon, contentDescription = label, tint = c,
            modifier = Modifier.size(22.dp).graphicsLayer {
                val s = 1f + 0.14f * lift
                scaleX = s; scaleY = s
                translationY = -2.dp.toPx() * lift
            },
        )
        Spacer(Modifier.height(3.dp))
        Text(label, color = c, fontSize = 10.5.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        // Always laid out (zero wide when not current), so the label does not jump when it grows.
        Spacer(Modifier.height(3.dp))
        Box(Modifier.width(bar).height(2.5.dp).clip(RoundedCornerShape(99.dp)).background(c))
    }
}
