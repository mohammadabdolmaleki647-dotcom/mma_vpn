package com.mlmvpn.scanner.ui.home

import android.text.format.DateUtils
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mlmvpn.scanner.R
import com.mlmvpn.scanner.data.ScanGuard
import com.mlmvpn.scanner.engines.hysteria2.Hysteria2Engine
import com.mlmvpn.scanner.engines.scout.ScoutEngine
import com.mlmvpn.scanner.engines.scout.ScoutRegistry
import com.mlmvpn.scanner.engines.scout.ScoutRun
import com.mlmvpn.scanner.engines.scout.ScoutStatus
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
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * «مدار» -- the home screen since 1.4.5.
 *
 * The connection is the core in the middle; every way of connecting is a named planet orbiting it.
 * The order from the core outward is how well that way did on THIS internet in the latest MMA Scout
 * measurement: quick ones nearest, then slow or partial, then not measured, and the ones that did not
 * work here furthest out (their colour ring says which, see [Orbit.ringColor]).
 *
 * 1.4.5b (the user's feedback): planets are big and always carry their name, and a tap OPENS the
 * method's own page -- holding one connects it straight away. They sit on circles a full planet
 * apart, so no two can ever touch whatever the orbits do; the outermost circle may run past the
 * edge of the screen, and turning the sky with a finger brings those planets in.
 *
 * Everything that is not a way of connecting (tools, settings, config sources) is a constellation
 * that opens around the core from the «ابزارها» button: still circular, never an icon grid or a dock.
 */
@Composable
fun OrbitHome(
    isRunning: Boolean,
    showTraffic: Boolean,
    // The totals now come with the live speed in the status strip (Round 30); kept for the caller.
    @Suppress("UNUSED_PARAMETER") trafficDown: Float,
    @Suppress("UNUSED_PARAMETER") trafficUp: Float,
    onOpen: (HomeApp) -> Unit,
    onOpenUpdate: () -> Unit = {},
    @Suppress("UNUSED_PARAMETER") onOpenSetting: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val gate = rememberVpnGate()

    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { runCatching { ScoutEngine.init(context) } } }
    val scout by ScoutEngine.ui.collectAsState()
    val live = ActiveEngines.ids()

    // What is up or on its way up, read the way the widgets read it.
    var conn by remember { mutableStateOf(WidgetLive.Conn()) }
    LaunchedEffect(Unit) {
        while (true) {
            conn = withContext(Dispatchers.Default) { runCatching { WidgetLive.now(context) }.getOrDefault(WidgetLive.Conn()) }
            delay(1_000)
        }
    }

    val all = remember { (HomeDestinations.GRID_DEFAULT + HomeDestinations.DOCK).distinctBy { it.id } }
    val planetsApps = remember(all) { all.filter { Orbit.isPlanet(it.id) } }
    // Settings and «آپدیت» are the two satellites up top, Scout is the «سنجش» button and the core.
    val tools = remember(all) { all.filter { !Orbit.isPlanet(it.id) && it.id !in setOf("settings", "update", "scout") } }
    val readings = remember(scout.run) { Orbit.readings(scout.run) }
    val ranked = remember(planetsApps, readings) { Orbit.rank(planetsApps, readings) }

    var time by remember { mutableFloatStateOf(0f) }
    var spin by remember { mutableFloatStateOf(0f) }
    // Pinch-zoom on the sky (Round 30): out to see every ring at once, in to read the planets.
    var zoom by remember { mutableFloatStateOf(1f) }
    // When the sky last moved under a finger (uptime ms): a press on a planet that turned or zoomed
    // the sky is not a tap and not a hold -- the planet rides along under the finger, so without
    // this a slow turn started on a planet would connect it.
    val lastSkyGesture = remember { longArrayOf(0L) }
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            androidx.compose.runtime.withFrameMillis { now ->
                if (last != 0L) time += (now - last).coerceAtMost(100) / 1000f
                last = now
            }
        }
    }
    var toolsOpen by remember { mutableStateOf(false) }

    // The planets fly out of the core once, when the screen first appears.
    val birth = remember { Animatable(0f) }
    LaunchedEffect(Unit) { birth.animateTo(1f, tween(1100, easing = FastOutSlowInEasing)) }

    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    fun connect(app: HomeApp) {
        val now = runCatching { WidgetLive.now(context) }.getOrDefault(WidgetLive.Conn())
        if (now.method == app.id && now.busy) {
            if (app.id == "hysteria2") Hysteria2Engine.disconnectAsync(context)
            WidgetConnect.disconnect(context)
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

    fun tapCore() {
        val now = runCatching { WidgetLive.now(context) }.getOrDefault(WidgetLive.Conn())
        if (now.busy || isRunning) {
            if (now.method == "hysteria2") Hysteria2Engine.disconnectAsync(context)
            WidgetConnect.disconnect(context)
            return
        }
        val best = ranked.firstOrNull { it.tier <= 1 }
        when {
            best != null -> connect(best.app)
            all.any { it.id == "smart" } -> connect(all.first { it.id == "smart" })
            else -> {
                toast(context.getString(R.string.orbit_best_none))
                all.firstOrNull { it.id == "scout" }?.let(onOpen)
            }
        }
    }

    val activeId = conn.method?.takeIf { conn.busy }
    val activeApp = activeId?.let { id -> all.firstOrNull { it.id == id } }
    val stars = remember { Orbit.stars(110) }

    Box(Modifier.fillMaxSize().background(Nova.Ink)) {
        // The starfield runs behind everything, bars included.
        Canvas(Modifier.fillMaxSize()) {
            for (s in stars) {
                val tw = 0.45f + 0.55f * ((sin(time * s.speed + s.phase) + 1f) / 2f)
                drawCircle(Color.White.copy(alpha = s.alpha * tw), radius = s.r * density, center = Offset(s.x * size.width, s.y * size.height))
            }
        }

        Column(Modifier.fillMaxSize()) {
            // Top: the name, the store and settings -- two satellites, not a toolbar.
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 18.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("MMA", color = Color.White, fontWeight = FontWeight.Black, fontSize = 22.sp)
                    Text(stringResource(R.string.orbit_title), color = Nova.TextTertiary, fontSize = 11.sp)
                }
                // «کانفیگز» (Round 31): the config library, one tap from the sky.
                Satellite(Icons.Default.Layers, stringResource(R.string.mma_configs_title)) {
                    all.firstOrNull { it.id == "configs" }?.let(onOpen)
                }
                Spacer(Modifier.width(10.dp))
                Satellite(Icons.Default.SystemUpdate, stringResource(R.string.orbit_update)) {
                    all.firstOrNull { it.id == "update" }?.let(onOpen) ?: onOpenUpdate()
                }
                Spacer(Modifier.width(10.dp))
                Satellite(Icons.Default.Settings, stringResource(R.string.home_settings)) {
                    all.firstOrNull { it.id == "settings" }?.let(onOpen)
                }
            }
            // Round 30: the status strip -- engine, IP, live speed and the session's totals.
            OrbitStatusBar(
                up = conn.up,
                busy = conn.busy,
                engine = activeApp?.let { stringResource(it.labelRes) },
                showTraffic = showTraffic,
                modifier = Modifier.padding(horizontal = 14.dp).padding(bottom = 4.dp),
            )

            // The sky. Geometry, not reading order: absolute coordinates in both languages, so a
            // finger turning it clockwise turns the planets clockwise in Persian too.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                // The gestures sit on the whole sky, not on the canvas under the planets: a pinch
                // that starts on a planet (they cover much of the sky) still zooms. Touch only --
                // no zoom buttons (Round 31).
                BoxWithConstraints(
                    Modifier.weight(1f).fillMaxWidth().clipToBounds()
                        .pointerInput(Unit) {
                            val c = Offset(size.width / 2f, size.height / 2f)
                            // One finger turns the sky around the core; two fingers also zoom it.
                            detectTransformGestures { centroid, pan, gestureZoom, _ ->
                                lastSkyGesture[0] = android.os.SystemClock.uptimeMillis()
                                if (gestureZoom != 1f) zoom = (zoom * gestureZoom).coerceIn(Orbit.ZOOM_MIN, Orbit.ZOOM_MAX)
                                val prev = centroid - pan
                                val a1 = atan2(prev.y - c.y, prev.x - c.x)
                                val a2 = atan2(centroid.y - c.y, centroid.x - c.x)
                                var d = a2 - a1
                                if (d > PI) d -= (2 * PI).toFloat()
                                if (d < -PI) d += (2 * PI).toFloat()
                                spin += d
                            }
                        }
                        .pointerInput(Unit) { detectTapGestures(onDoubleTap = { zoom = 1f }) },
                ) {
                    val density = LocalDensity.current
                    val wDp = maxWidth.value
                    val hDp = maxHeight.value
                    val k = (min(wDp, hDp * 0.9f) / 393f).coerceIn(0.82f, 1.12f)
                    val planetDp = (48f * k).dp
                    val labelDp = (70f * k).dp
                    val center = with(density) { Offset(maxWidth.toPx() / 2f, maxHeight.toPx() / 2f) }
                    val coreR = with(density) { (min(wDp, hDp) * 0.115f).coerceIn(40f, 56f).dp.toPx() }
                    val slot = with(density) { (74f * k).dp.toPx() }
                    val sky = remember(ranked, coreR, slot) { Orbit.place(ranked, coreR, slot) }

                    Canvas(Modifier.fillMaxSize()) {
                        drawRect(
                            Brush.radialGradient(
                                listOf(Nova.Violet.copy(alpha = 0.16f), Color.Transparent),
                                center = center, radius = max(size.width, size.height) * 0.6f,
                            )
                        )
                        sky.radii.forEachIndexed { i, r ->
                            drawCircle(
                                color = Color.White.copy(alpha = 0.07f),
                                radius = r * zoom * birth.value, center = center,
                                style = Stroke(
                                    width = 1.dp.toPx(),
                                    pathEffect = if (i == sky.radii.lastIndex && sky.radii.size > 1)
                                        PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx())) else null,
                                ),
                            )
                        }
                        // The core.
                        val coreRz = coreR * min(zoom, Orbit.CORE_ZOOM_MAX)
                        val up = conn.up
                        val glow = if (up) Nova.Mint else Nova.Violet
                        val pulse = 1f + 0.06f * sin(time * 2.2f)
                        drawCircle(
                            Brush.radialGradient(listOf(glow.copy(alpha = 0.55f), glow.copy(alpha = 0.0f)), center = center, radius = coreRz * 2.1f * pulse),
                            radius = coreRz * 2.1f * pulse, center = center,
                        )
                        drawCircle(
                            Brush.radialGradient(
                                listOf(Color.White.copy(alpha = 0.95f), glow, glow.copy(alpha = 0.9f).compositeOver(Nova.Ink)),
                                center = center - Offset(coreRz * 0.35f, coreRz * 0.35f), radius = coreRz * 1.5f,
                            ),
                            radius = coreRz, center = center,
                        )
                        if (conn.busy && !up) {
                            val sweep = (time * 240f) % 360f
                            drawArc(
                                color = Nova.Mint, startAngle = sweep, sweepAngle = 80f, useCenter = false,
                                topLeft = center - Offset(coreRz * 1.25f, coreRz * 1.25f),
                                size = androidx.compose.ui.geometry.Size(coreRz * 2.5f, coreRz * 2.5f),
                                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
                            )
                        }
                    }

                    // The core's face: what is going on, and the one-tap action.
                    val coreZ = coreR * min(zoom, Orbit.CORE_ZOOM_MAX)
                    val coreDp = with(density) { (coreZ * 2f).toDp() }
                    Box(
                        Modifier
                            .offset { IntOffset((center.x - coreZ).roundToInt(), (center.y - coreZ).roundToInt()) }
                            .size(coreDp)
                            .clip(CircleShape)
                            .pointerInput(ranked, isRunning) {
                                detectTapGestures(
                                    onTap = { tapCore() },
                                    onLongPress = { all.firstOrNull { it.id == "scout" }?.let(onOpen) },
                                )
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                when {
                                    conn.up -> stringResource(R.string.orbit_core_connected)
                                    conn.busy -> stringResource(R.string.orbit_core_connecting)
                                    else -> stringResource(R.string.orbit_core_connect)
                                },
                                color = Nova.Ink, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1,
                            )
                            if (activeApp != null) {
                                Text(stringResource(activeApp.labelRes), color = Nova.Ink.copy(alpha = 0.75f), fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }

                    // The planets.
                    val planetPx = with(density) { planetDp.toPx() }
                    val labelPx = with(density) { labelDp.toPx() }
                    for (b in sky.bodies) {
                        val active = b.app.id == activeId
                        Planet(
                            app = b.app,
                            size = planetDp,
                            labelWidth = labelDp,
                            tier = b.tier,
                            active = active,
                            up = active && conn.up,
                            live = b.app.id in live,
                            scale = { zoom },
                            position = {
                                val a = b.angle + time * sky.omega[b.ring] + spin
                                val r = sky.radii[b.ring] * zoom * birth.value
                                // The slot is centred on the planet and its name together.
                                val cx = center.x + r * cos(a)
                                val cy = center.y + r * sin(a) - slot * 0.12f * zoom
                                // Scaled from its top centre, so the sphere's centre sits on the orbit.
                                IntOffset((cx - labelPx / 2f).roundToInt(), (cy - planetPx * zoom / 2f).roundToInt())
                            },
                            onTap = { if (android.os.SystemClock.uptimeMillis() - lastSkyGesture[0] > 350) onOpen(b.app) },
                            onHold = { if (android.os.SystemClock.uptimeMillis() - lastSkyGesture[0] > 600) connect(b.app) },
                        )
                    }

                }
            }

            // Bottom: the reading of the sky and the two ways out of it.
            Column(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Round 32: Smart Connect on the home itself -- one tap brings back what worked on
                // this network; a hold (or the arrow) opens its page.
                all.firstOrNull { it.id == "smart" }?.let { smartApp ->
                    SmartBar(
                        up = conn.up,
                        busy = conn.busy,
                        onTap = {
                            if (conn.busy || isRunning) {
                                if (conn.method == "hysteria2") Hysteria2Engine.disconnectAsync(context)
                                WidgetConnect.disconnect(context)
                            } else connect(smartApp)
                        },
                        onOpen = { onOpen(smartApp) },
                    )
                    Spacer(Modifier.height(8.dp))
                }
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Nova.Surface.copy(alpha = 0.88f))
                        .border(1.dp, Color.White.copy(alpha = 0.07f), RoundedCornerShape(20.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    val finishedAt = scout.run?.finishedAt
                    Text(
                        when {
                            scout.running -> stringResource(R.string.orbit_measuring, scout.tasksDone, max(scout.tasksTotal, scout.tasksDone))
                            finishedAt != null -> stringResource(
                                R.string.orbit_measured,
                                DateUtils.getRelativeTimeSpanString(finishedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(),
                            )
                            else -> stringResource(R.string.orbit_not_measured)
                        },
                        color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(stringResource(R.string.orbit_hint), color = Nova.TextSecondary, fontSize = 11.sp, lineHeight = 15.sp)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Pill(Icons.Default.Radar, stringResource(R.string.orbit_measure), Nova.Violet, Modifier.weight(1f)) {
                            all.firstOrNull { it.id == "scout" }?.let(onOpen)
                        }
                        Pill(Icons.Default.Apps, stringResource(R.string.orbit_tools), Nova.Sky, Modifier.weight(1f)) {
                            toolsOpen = true
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Legend()
                }
            }
        }

        AnimatedVisibility(
            visible = toolsOpen,
            enter = fadeIn(tween(180)) + scaleIn(tween(240), initialScale = 0.85f),
            exit = fadeOut(tween(160)) + scaleOut(tween(160), targetScale = 0.9f),
        ) {
            Constellation(
                tools = tools,
                onClose = { toolsOpen = false },
                onOpen = { app ->
                    toolsOpen = false
                    onOpen(app)
                },
            )
        }
    }
}

/** One planet: a lit sphere in the method's colour with its glyph, and its name under it, always. */
@Composable
private fun Planet(
    app: HomeApp,
    size: Dp,
    labelWidth: Dp,
    tier: Int,
    active: Boolean,
    up: Boolean,
    live: Boolean,
    scale: () -> Float = { 1f },
    position: androidx.compose.ui.unit.Density.() -> IntOffset,
    onTap: () -> Unit,
    onHold: () -> Unit,
) {
    val dim by animateFloatAsState(if (tier == 3 && !active) 0.55f else 1f, label = "planetDim")
    val label = stringResource(app.labelRes)
    val ring = Orbit.ringColor(tier)
    Column(
        Modifier
            .offset(position)
            .width(labelWidth)
            .graphicsLayer {
                alpha = dim
                val z = scale()
                scaleX = z
                scaleY = z
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
            }
            .pointerInput(app.id) { detectTapGestures(onTap = { onTap() }, onLongPress = { onHold() }) },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(size)
                .drawBehind {
                    val r = this.size.minDimension / 2f
                    val c = Offset(this.size.width / 2f, this.size.height / 2f)
                    if (active || live) {
                        drawCircle((if (up || live) Nova.Mint else Nova.VioletSoft).copy(alpha = 0.30f), radius = r * 1.32f, center = c)
                    }
                    // The planet: a lit sphere in the method's colour.
                    drawCircle(
                        Brush.radialGradient(
                            listOf(Color.White.copy(alpha = 0.85f).compositeOver(app.tint), app.tint, app.tint.copy(alpha = 1f).darken(0.55f)),
                            center = c - Offset(r * 0.4f, r * 0.45f), radius = r * 1.7f,
                        ),
                        radius = r * 0.9f, center = c,
                    )
                    // The night side.
                    drawCircle(
                        Brush.radialGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.32f)), center = c - Offset(r * 0.5f, r * 0.5f), radius = r * 2.0f),
                        radius = r * 0.9f, center = c,
                    )
                    // How it did here: the ring colour of the legend.
                    drawCircle(
                        if (active || live) (if (up || live) Nova.Mint else Nova.VioletSoft) else ring.copy(alpha = if (tier == 2) 0.45f else 0.9f),
                        radius = r * 0.98f, center = c, style = Stroke(width = 2.dp.toPx()),
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            val glyph = app.glyphRes
            if (glyph != null) {
                Image(painterResource(glyph), contentDescription = null, modifier = Modifier.size(size * 0.46f), colorFilter = ColorFilter.tint(Color.White))
            } else {
                Icon(app.icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(size * 0.46f))
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(
            label,
            color = if (active) Nova.Mint else Color.White.copy(alpha = 0.92f),
            fontSize = 10.5.sp, lineHeight = 12.sp, fontWeight = FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(Nova.Ink.copy(alpha = 0.55f))
                .padding(horizontal = 4.dp, vertical = 1.dp),
        )
    }
}

@Composable
private fun Satellite(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(Nova.Surface).border(1.dp, Color.White.copy(alpha = 0.10f), CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(20.dp))
    }
}

/** «اتصال هوشمند» on the home: what worked on this network, one tap away. */
@Composable
private fun SmartBar(up: Boolean, busy: Boolean, onTap: () -> Unit, onOpen: () -> Unit) {
    val context = LocalContext.current
    var memory by remember { mutableStateOf<Pair<String, String?>?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            memory = withContext(Dispatchers.IO) { runCatching { com.mlmvpn.scanner.data.NetMemory.describeCurrent(context) }.getOrNull() }
            delay(5_000)
        }
    }
    val tap by androidx.compose.runtime.rememberUpdatedState(onTap)
    val hold by androidx.compose.runtime.rememberUpdatedState(onOpen)
    val shape = RoundedCornerShape(22.dp)
    val brush = when {
        up -> Brush.horizontalGradient(listOf(Nova.Mint.copy(alpha = 0.55f), Nova.Sky.copy(alpha = 0.45f)))
        busy -> Brush.horizontalGradient(listOf(Color(0xFFFFB547).copy(alpha = 0.45f), Nova.Violet.copy(alpha = 0.45f)))
        else -> Brush.horizontalGradient(listOf(Nova.Violet, Color(0xFF6A8BFF), Nova.Sky))
    }
    Row(
        Modifier.fillMaxWidth().height(58.dp).clip(shape).background(brush)
            .border(1.dp, Color.White.copy(alpha = 0.22f), shape)
            .pointerInput(Unit) { detectTapGestures(onTap = { tap() }, onLongPress = { hold() }) }
            .padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(34.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.22f)), contentAlignment = Alignment.Center) {
            Icon(androidx.compose.material.icons.Icons.Default.AutoAwesome, contentDescription = null, tint = Color.White, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                when {
                    up -> com.mlmvpn.scanner.utils.tr("وصل · لمس برای قطع", "Connected · tap to disconnect")
                    busy -> com.mlmvpn.scanner.utils.tr("در حال اتصال… · لمس برای لغو", "Connecting… · tap to cancel")
                    else -> com.mlmvpn.scanner.utils.tr("اتصال هوشمند", "Smart connect")
                },
                color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1,
            )
            val what = memory?.second
            Text(
                when {
                    memory == null -> com.mlmvpn.scanner.utils.tr("شبکه‌ای پیدا نشد", "No network")
                    what != null -> com.mlmvpn.scanner.utils.tr("روی این شبکه «$what» کار کرده", "«$what» worked on this network")
                    else -> com.mlmvpn.scanner.utils.tr("آخرین روش موفق را برمی‌گرداند", "Brings back the last working method")
                },
                color = Color.White.copy(alpha = 0.85f), fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onOpen),
            contentAlignment = Alignment.Center,
        ) { Text("›", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun Pill(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: Color, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.height(40.dp).clip(RoundedCornerShape(20.dp)).background(tint.copy(alpha = 0.18f))
            .border(1.dp, tint.copy(alpha = 0.35f), RoundedCornerShape(20.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun Legend() {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf(
            R.string.orbit_ring_fast to Orbit.ringColor(0),
            R.string.orbit_ring_slow to Orbit.ringColor(1),
            R.string.orbit_ring_unknown to Orbit.ringColor(2),
            R.string.orbit_ring_failed to Orbit.ringColor(3),
        ).forEach { (res, c) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(c))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(res), color = Nova.TextTertiary, fontSize = 10.sp, maxLines = 1)
            }
        }
    }
}

/**
 * The tools: a constellation around a close button, never a grid. It does not turn, so its two
 * circles are sized to the screen: the outer one touches the side edges, the inner one is a slot
 * inside it, and the slot shrinks until every tool has a place. Stretching it to the screen's
 * height only moves the tools further apart.
 */
@Composable
private fun Constellation(tools: List<HomeApp>, onClose: () -> Unit, onOpen: (HomeApp) -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Nova.Ink.copy(alpha = 0.95f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose),
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            val density = LocalDensity.current
            val wPx = with(density) { maxWidth.toPx() }
            val hPx = with(density) { maxHeight.toPx() }
            val c = Offset(wPx / 2f, hPx / 2f)
            val unit = density.density
            val tile = 46.dp
            val halfPx = with(density) { tile.toPx() / 2f }
            val layout = remember(tools.size, wPx, hPx) { Orbit.constellation(tools.size, wPx / 2f, hPx / 2f, halfPx, unit) }
            val labelW = with(density) { (layout.slot - 4 * unit).toDp() }
            val labelHalfPx = (layout.slot - 4 * unit) / 2f
            Canvas(Modifier.fillMaxSize()) {
                layout.radii.forEach { r ->
                    drawOval(
                        Nova.Sky.copy(alpha = 0.12f),
                        topLeft = Offset(c.x - r, c.y - r * layout.stretch),
                        size = androidx.compose.ui.geometry.Size(2 * r, 2 * r * layout.stretch),
                        style = Stroke(1.dp.toPx()),
                    )
                }
            }
            var idx = 0
            layout.counts.forEachIndexed { ring, n ->
                val r = layout.radii[ring]
                for (j in 0 until n) {
                    val app = tools.getOrNull(idx++) ?: break
                    val a = (-PI / 2 + ring * 0.35 + 2 * PI * j / n).toFloat()
                    val label = stringResource(app.labelRes)
                    Column(
                        Modifier.offset {
                            IntOffset(
                                (c.x + r * cos(a) - labelHalfPx).roundToInt(),
                                (c.y + r * layout.stretch * sin(a) - halfPx - 8 * unit).roundToInt(),
                            )
                        }
                            .width(labelW)
                            .clickable { onOpen(app) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.size(tile).clip(CircleShape).background(app.tint.copy(alpha = 0.22f))
                                .border(1.dp, app.tint.copy(alpha = 0.6f), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            val glyph = app.glyphRes
                            if (glyph != null) Image(painterResource(glyph), contentDescription = null, modifier = Modifier.size(22.dp), colorFilter = ColorFilter.tint(Color.White))
                            else Icon(app.icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(label, color = Color.White.copy(alpha = 0.9f), fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                    }
                }
            }
            Box(
                Modifier.offset { IntOffset((c.x - halfPx).roundToInt(), (c.y - halfPx).roundToInt()) }.size(tile)
                    .clip(CircleShape).background(Color.White.copy(alpha = 0.12f)).clickable(onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.orbit_close), tint = Color.White)
            }
        }
        }
    }
}

private fun Color.darken(f: Float) = Color(red * f, green * f, blue * f, alpha)

private fun Color.compositeOver(bg: Color): Color {
    val a = alpha
    return Color(red * a + bg.red * (1 - a), green * a + bg.green * (1 - a), blue * a + bg.blue * (1 - a), 1f)
}

/** The model behind the sky: which destinations are planets, in what order, on which circle, how fast. */
internal object Orbit {
    const val ZOOM_MIN = 0.6f
    const val ZOOM_MAX = 2.5f
    /** The core grows with the sky only this far, so a deep zoom still leaves room around it. */
    const val CORE_ZOOM_MAX = 1.6f

    /** Not planets even though they connect: the core does «smart»; config sources and builders are tools. */
    private val NOT_PLANETS = setOf("smart", "sublink", "configstudio", "game")

    fun isPlanet(id: String): Boolean {
        if (id == "nodes") return true
        val cat = HomeDestinations.categoryOf(id)
        return id !in NOT_PLANETS && (cat == HomeDestinations.Category.CONNECT || cat == HomeDestinations.Category.EMERGENCY)
    }

    fun ringColor(i: Int): Color = when (i) {
        0 -> Nova.Mint
        1 -> Color(0xFFFFA53D)
        2 -> Nova.Sky
        else -> Color(0xFFFF5C6C)
    }

    data class Reading(val tier: Int, val ms: Long?)
    data class Ranked(val app: HomeApp, val tier: Int, val ms: Long?)
    data class Body(val app: HomeApp, val tier: Int, val ring: Int, val angle: Float)
    class Sky(val radii: List<Float>, val omega: List<Float>, val bodies: List<Body>)

    /** Home id -> its best reading in [run]: 0 quick, 1 slow/partial, 2 not measured, 3 did not work. */
    fun readings(run: ScoutRun?): Map<String, Reading> {
        run ?: return emptyMap()
        val out = HashMap<String, Reading>()
        for (m in run.methods.values) {
            val home = ScoutRegistry.byId(m.id)?.homeId ?: m.id
            val best = m.best
            val ms = best?.numbers?.latencyMs ?: best?.numbers?.connectMs
            val tier = when (m.status) {
                ScoutStatus.WORKS -> if (ms == null || ms <= 700) 0 else 1
                ScoutStatus.WEAK -> 1
                ScoutStatus.FAILED, ScoutStatus.SERVICE_DOWN, ScoutStatus.NEEDS_SETUP, ScoutStatus.NOT_INSTALLED,
                ScoutStatus.NOT_APPLICABLE -> 3
                else -> 2
            }
            val r = Reading(tier, ms?.takeIf { tier <= 1 })
            val cur = out[home]
            if (cur == null || r.tier < cur.tier || (r.tier == cur.tier && (r.ms ?: Long.MAX_VALUE) < (cur.ms ?: Long.MAX_VALUE))) out[home] = r
        }
        return out
    }

    /** Best first: by tier, then by speed, then in the board's own order. */
    fun rank(apps: List<HomeApp>, readings: Map<String, Reading>): List<Ranked> =
        apps.mapIndexed { i, a -> Triple(i, a, readings[a.id] ?: Reading(2, null)) }
            .sortedWith(compareBy({ it.third.tier }, { it.third.ms ?: Long.MAX_VALUE }, { it.first }))
            .map { (_, a, r) -> Ranked(a, r.tier, r.ms) }

    /**
     * Circles a full [slot] apart around a core of radius [coreR] (px), filled from the inside out,
     * each holding what its circumference allows at one slot per body. Because neighbours on a
     * circle are a slot apart and circles are a slot apart, no two bodies can ever overlap, however
     * the circles turn against each other.
     */
    fun place(ranked: List<Ranked>, coreR: Float, slot: Float): Sky {
        val radii = ArrayList<Float>()
        val bodies = ArrayList<Body>()
        var r = coreR + slot * 0.62f
        var i = 0
        var ring = 0
        while (i < ranked.size) {
            val cap = max(3, floor(2 * PI * r / slot).toInt())
            val n = min(cap, ranked.size - i)
            val phase = ring * 0.7f - (PI / 2).toFloat()
            for (j in 0 until n) {
                val q = ranked[i + j]
                bodies.add(Body(q.app, q.tier, ring, phase + (2 * PI * j / n).toFloat()))
            }
            radii.add(r)
            i += n
            ring++
            r += slot
        }
        // Radians per second, Kepler's third law (period ~ r^1.5); the inner circle once in ~100 s.
        val r0 = radii.firstOrNull() ?: 1f
        val omega = radii.map { ((2 * PI / 100.0) * (r0 / it).toDouble().pow(1.5)).toFloat() }
        return Sky(radii, omega, bodies)
    }

    class Rings(val radii: List<Float>, val counts: List<Int>, val slot: Float, val stretch: Float)

    /**
     * Two fixed circles for [n] tools inside a half-width [halfW] (px): the outer one as wide as the
     * screen allows, the inner one a slot inside it, the slot shrinking from 78 dp to 56 dp until
     * both hold everything (a third circle only as a last resort). [stretch] (>= 1) turns them into
     * upright ellipses to use a tall screen; stretching one axis never brings two points closer.
     */
    fun constellation(n: Int, halfW: Float, halfH: Float, coreR: Float, dp: Float): Rings {
        var slot = 78f * dp
        while (true) {
            val outer = halfW - slot / 2f - 4f * dp
            val radii = ArrayList<Float>()
            var r = outer
            while (r >= coreR + slot * 0.6f) { radii.add(0, r); r -= slot }
            val caps = radii.map { max(1, floor(2 * PI * it / slot).toInt()) }
            if (caps.sum() >= n || slot <= 56f * dp) {
                val counts = ArrayList<Int>()
                var left = n
                for (cap in caps) { val k = min(cap, left); counts.add(k); left -= k }
                if (left > 0 && radii.isNotEmpty()) counts[counts.lastIndex] = counts.last() + left
                val stretch = if (radii.isEmpty()) 1f else ((halfH - slot * 0.55f) / radii.last()).coerceIn(1f, 1.5f)
                return Rings(radii, counts, slot, stretch)
            }
            slot -= 2f * dp
        }
    }

    data class Star(val x: Float, val y: Float, val r: Float, val alpha: Float, val speed: Float, val phase: Float)

    fun stars(n: Int): List<Star> {
        val rnd = Random(1405)
        return List(n) {
            Star(rnd.nextFloat(), rnd.nextFloat(), 0.4f + rnd.nextFloat() * 1.1f, 0.15f + rnd.nextFloat() * 0.5f,
                0.5f + rnd.nextFloat() * 2f, rnd.nextFloat() * 6.28f)
        }
    }

    fun rate(v: Float): String = String.format("%.1f", v)
}
