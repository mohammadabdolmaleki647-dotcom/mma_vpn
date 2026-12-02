package com.mlmvpn.scanner.ui.mma

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import com.mlmvpn.scanner.ui.theme.novaSurface
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mlmvpn.scanner.data.LiveStatus
import com.mlmvpn.scanner.engines.gst.GstLog
import com.mlmvpn.scanner.ui.home.rememberLiveTraffic
import com.mlmvpn.scanner.ui.home.rememberShownIp
import com.mlmvpn.scanner.utils.tr
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin

/**
 * The cockpit the one-tap engine pages are built from (Round 30): a live orb that says what the
 * engine is doing, tiles of numbers, a step timeline, the running session's speed/IP/totals and
 * the engine's own log -- so a page that used to be a status line and a button shows what is
 * actually happening, and a failure can be reported with its real cause.
 */
enum class HeroPhase { IDLE, BUSY, UP, FAIL }

private val Busy = Color(0xFFF5A524)
private val Sky = MmaSky

@Composable
fun EngineHero(
    phase: HeroPhase,
    title: String,
    detail: String?,
    accent: Color,
    primaryLabel: String,
    onPrimary: () -> Unit,
    badge: String? = null,
    /** The method's own artwork (its home tile), drawn inside the ring instead of the power glyph. */
    art: Int? = null,
) {
    val color by animateColorAsState(
        when (phase) {
            HeroPhase.IDLE -> com.mlmvpn.scanner.ui.theme.Nova.Gold
            HeroPhase.BUSY -> Busy
            HeroPhase.UP -> MmaGreen
            HeroPhase.FAIL -> MmaRed
        }, animationSpec = tween(650), label = "heroColor",
    )
    // Round 35: one frame clock drives every loop of the ring (read only while drawing), and two
    // one-shot animations answer the moments that matter -- a bloom of light when the connection
    // comes up, a short shake when it fails.
    val clock = rememberMotionClock(true)
    val bloom = remember { Animatable(1f) }
    val shake = remember { Animatable(0f) }
    var lastPhase by remember { mutableStateOf(phase) }
    LaunchedEffect(phase) {
        val was = lastPhase
        lastPhase = phase
        if (phase == HeroPhase.UP && was != HeroPhase.UP) {
            bloom.snapTo(0f)
            bloom.animateTo(1f, tween(1_200, easing = FastOutSlowInEasing))
        }
        if (phase == HeroPhase.FAIL && was != HeroPhase.FAIL) {
            for (x in listOf(14f, -12f, 9f, -6f, 3f, 0f)) shake.animateTo(x, tween(55))
        }
    }
    val press = remember { MutableInteractionSource() }
    val density = androidx.compose.ui.platform.LocalDensity.current

    MmaCard(accent = color) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            // Gold Night: the power ring -- a dark disc with a lit rim in the phase's colour, halos
            // and a soft glow. Tap it or the button under it.
            Box(
                Modifier
                    .size(176.dp)
                    .graphicsLayer { translationX = with(density) { shake.value.dp.toPx() } }
                    .pressBounce(press, 0.92f)
                    .clip(CircleShape)
                    .clickable(interactionSource = press, indication = null, onClick = onPrimary),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size(176.dp)) {
                    val t = clock.value
                    val c = Offset(size.width / 2f, size.height / 2f)
                    val r = size.minDimension * 0.30f
                    val live = phase == HeroPhase.UP
                    val busy = phase == HeroPhase.BUSY
                    // Breathing: slow and small while idle (an invitation), fuller when connected.
                    val p = when (phase) {
                        HeroPhase.UP -> 1f + 0.07f * sin(t * 2.2f)
                        HeroPhase.BUSY -> 1f + 0.05f * sin(t * 4.5f)
                        HeroPhase.IDLE -> 1f + 0.035f * sin(t * 1.4f)
                        HeroPhase.FAIL -> 1f
                    }
                    drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.34f), Color.Transparent), center = c, radius = r * 1.8f * p), radius = r * 1.8f * p, center = c)
                    // Busy: rings of light leaving the disc, one after another.
                    if (busy) {
                        for (k in 0 until 3) {
                            val f = ((t * 0.55f) + k / 3f) % 1f
                            drawCircle(
                                color.copy(alpha = (1f - f) * 0.45f), radius = r * (1.05f + 0.85f * f), center = c,
                                style = Stroke((2.4f - 1.6f * f).dp.toPx()),
                            )
                        }
                    }
                    drawCircle(color.copy(alpha = 0.45f), radius = r * 1.42f, center = c, style = Stroke(1.2.dp.toPx()))
                    drawCircle(color.copy(alpha = 0.18f), radius = r * 1.22f, center = c, style = Stroke(1.dp.toPx()))
                    if (live || busy) {
                        val orbit = t * (if (busy) 2.6f else 1.1f)
                        val m = c + Offset(r * 1.42f * cos(orbit), r * 1.42f * sin(orbit))
                        drawCircle(Brush.radialGradient(listOf(Color.White, color.copy(alpha = 0f)), center = m, radius = 7.dp.toPx()), radius = 7.dp.toPx(), center = m)
                        if (live) {
                            val o2 = -t * 0.7f + 2f
                            val m2 = c + Offset(r * 1.22f * cos(o2), r * 1.22f * sin(o2))
                            drawCircle(color.copy(alpha = 0.8f), radius = 2.5.dp.toPx(), center = m2)
                        }
                    }
                    drawCircle(
                        Brush.radialGradient(listOf(Color(0xFF26221B), Color(0xFF0B0A09)), center = c - Offset(0f, r * 0.45f), radius = r * 1.5f),
                        radius = r, center = c,
                    )
                    drawCircle(Brush.radialGradient(listOf(Color.Transparent, color.copy(alpha = 0.22f)), center = c, radius = r), radius = r, center = c)
                    drawCircle(color, radius = r, center = c, style = Stroke(2.dp.toPx()))
                    if (busy) {
                        // A comet running round the rim: a bright head and a fading tail.
                        val spin = (t * 240f) % 360f
                        for (k in 0 until 4) {
                            drawArc(
                                color = Color(0xFFFFF1CC).copy(alpha = 1f - k * 0.24f),
                                startAngle = spin - k * 22f, sweepAngle = 24f, useCenter = false,
                                topLeft = c - Offset(r * 1.22f, r * 1.22f), size = Size(r * 2.44f, r * 2.44f),
                                style = Stroke(width = (3.2f - k * 0.6f).dp.toPx(), cap = StrokeCap.Round),
                            )
                        }
                    } else if (phase == HeroPhase.IDLE) {
                        // A slow glint sliding round the rim.
                        val glint = (t * 50f) % 360f
                        drawArc(
                            color = Color.White.copy(alpha = 0.35f), startAngle = glint, sweepAngle = 34f, useCenter = false,
                            topLeft = c - Offset(r, r), size = Size(r * 2f, r * 2f),
                            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
                        )
                    }
                    // Connected: a bloom of light and sparks leaving the ring.
                    val b = bloom.value
                    if (b < 1f) {
                        drawCircle(color.copy(alpha = (1f - b) * 0.85f), radius = r * (1f + 1.25f * b), center = c, style = Stroke((4f * (1f - b) + 0.8f).dp.toPx()))
                        drawCircle(Color.White.copy(alpha = (1f - b) * 0.35f), radius = r * (1f + 0.7f * b), center = c, style = Stroke(2.dp.toPx()))
                        for (k in 0 until 12) {
                            val a = k * 0.5236f + 0.26f
                            val from = r * (1.1f + 0.9f * b)
                            val len = 10.dp.toPx() * (1f - b)
                            drawLine(
                                color.copy(alpha = 1f - b),
                                c + Offset(from * cos(a), from * sin(a)),
                                c + Offset((from + len) * cos(a), (from + len) * sin(a)),
                                strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round,
                            )
                        }
                    }
                }
                val iconScale = 1f + 0.18f * (1f - bloom.value) * bloom.value * 4f
                AnimatedContent(
                    targetState = Triple(art, badge, phase == HeroPhase.UP),
                    transitionSpec = { (fadeIn(tween(320)) + scaleIn(initialScale = 0.7f)) togetherWith (fadeOut(tween(200)) + scaleOut(targetScale = 1.2f)) },
                    label = "heroIcon",
                    modifier = Modifier.graphicsLayer { scaleX = iconScale; scaleY = iconScale },
                ) { (a, bd, up) ->
                    when {
                        a != null -> androidx.compose.foundation.Image(
                            painter = androidx.compose.ui.res.painterResource(a), contentDescription = null,
                            modifier = Modifier.size(58.dp).clip(RoundedCornerShape(16.dp)),
                        )
                        bd != null -> Text(bd, color = color, fontWeight = FontWeight.Black, fontSize = 22.sp, maxLines = 1)
                        else -> Icon(
                            androidx.compose.material.icons.Icons.Default.PowerSettingsNew, contentDescription = null,
                            tint = if (up) MmaGreen else Color.White, modifier = Modifier.size(44.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            AnimatedContent(
                targetState = title,
                transitionSpec = { (fadeIn(tween(300)) + slideInVertically { it / 2 }) togetherWith (fadeOut(tween(200)) + slideOutVertically { -it / 2 }) },
                label = "heroTitle",
            ) { t ->
                Text(t, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = color, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
            if (!detail.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(detail, fontSize = 13.sp, lineHeight = 19.sp, color = MmaTextDim, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(14.dp))
            MmaPrimary(primaryLabel, connected = phase == HeroPhase.UP || phase == HeroPhase.BUSY, onClick = onPrimary)
        }
    }
}

/** A row of number tiles: (value, label). */
@Composable
fun StatTiles(items: List<Pair<String, String>>) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { (value, label) ->
            Column(
                Modifier.weight(1f).novaSurface(RoundedCornerShape(16.dp))
                    .padding(vertical = 10.dp, horizontal = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(value, fontWeight = FontWeight.Black, fontSize = 18.sp, maxLines = 1, fontFamily = FontFamily.Monospace, color = MmaText)
                Text(label, fontSize = 11.sp, color = MmaTextDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

enum class StepState { PENDING, ACTIVE, DONE, FAILED }

/** A vertical timeline of what the engine does, step by step. */
@Composable
fun StepList(title: String, steps: List<Triple<String, String?, StepState>>) {
    MmaCard {
        Text(title, fontWeight = FontWeight.SemiBold, color = MmaText)
        Spacer(Modifier.height(8.dp))
        steps.forEachIndexed { i, (label, note, st) ->
            Row(verticalAlignment = Alignment.Top) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val col = when (st) {
                        StepState.PENDING -> Color.White.copy(alpha = 0.25f)
                        StepState.ACTIVE -> Busy
                        StepState.DONE -> MmaGreen
                        StepState.FAILED -> MmaRed
                    }
                    Box(Modifier.size(18.dp).clip(CircleShape).background(col.copy(alpha = 0.22f)).border(2.dp, col, CircleShape), contentAlignment = Alignment.Center) {
                        Text(
                            when (st) { StepState.DONE -> "✓"; StepState.FAILED -> "✕"; StepState.ACTIVE -> "•"; else -> "${i + 1}" },
                            fontSize = 10.sp, color = col, fontWeight = FontWeight.Bold,
                        )
                    }
                    if (i != steps.lastIndex) Box(Modifier.width(2.dp).height(20.dp).background(Color.White.copy(alpha = 0.10f)))
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(label, fontSize = 14.sp, fontWeight = if (st == StepState.ACTIVE) FontWeight.Bold else FontWeight.Medium,
                        color = if (st == StepState.PENDING) MmaTextDim else MmaText)
                    if (!note.isNullOrBlank()) Text(note, fontSize = 12.sp, color = MmaTextDim, lineHeight = 16.sp)
                }
            }
        }
    }
}

/**
 * The running session in numbers: exit IP, live ↓/↑, totals and how long it has been up. Shown on
 * every page even before connecting (Round 35: the order never changes), dimmed and at zero then.
 */
@Composable
fun LiveSessionCard(active: Boolean, since: Long? = null) {
    val traffic = rememberLiveTraffic(active)
    val (ip, _) = rememberShownIp(active, since)
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(active) { while (active) { delay(1_000); now = System.currentTimeMillis() } }
    val dim by animateFloatAsState(if (active) 1f else 0.45f, tween(500), label = "liveDim")
    MmaCard(accent = if (active) MmaGreen else null) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val dot = rememberMotionClock(active)
            Canvas(Modifier.size(10.dp)) {
                val a = if (active) 0.55f + 0.45f * sin(dot.value * 3.2f) else 1f
                drawCircle((if (active) MmaGreen else MmaTextDim).copy(alpha = a))
            }
            Spacer(Modifier.width(8.dp))
            Text(tr("وضعیت اتصال", "Connection"), fontWeight = FontWeight.SemiBold, color = MmaText, modifier = Modifier.weight(1f))
            Text(
                if (active) tr("وصل", "Connected") else tr("وصل نیست", "Not connected"),
                fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (active) MmaGreen else MmaTextDim,
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().graphicsLayer { alpha = dim }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LiveFigure("↓ " + tr("دانلود", "Down"), LiveStatus.rate(traffic.down), MmaGreen, Modifier.weight(1f))
            LiveFigure("↑ " + tr("آپلود", "Up"), LiveStatus.rate(traffic.up), Sky, Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth().graphicsLayer { alpha = dim }, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(tr("جمع دانلود ", "Total down ") + LiveStatus.size(traffic.rx), fontSize = 12.sp, color = MmaTextDim)
            Text(tr("جمع آپلود ", "Total up ") + LiveStatus.size(traffic.tx), fontSize = 12.sp, color = MmaTextDim)
        }
        if (active) {
            Spacer(Modifier.height(6.dp))
            Text(
                tr("آی‌پی خروجی: ", "Exit IP: ") + (ip ?: tr("در حال پرسیدن…", "asking…")) +
                    (since?.let { s -> "   ·   " + elapsed((now - s).coerceAtLeast(0)) } ?: ""),
                fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = MmaTextDim,
            )
        }
    }
}

@Composable
private fun LiveFigure(label: String, value: String, color: Color, modifier: Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).background(color.copy(alpha = 0.10f)).padding(vertical = 8.dp, horizontal = 10.dp),
    ) {
        Text(label, fontSize = 11.sp, color = MmaTextDim)
        AnimatedContent(
            targetState = value,
            transitionSpec = { (fadeIn(tween(220)) + slideInVertically { it / 3 }) togetherWith fadeOut(tween(160)) },
            label = "liveFigure",
        ) { v ->
            Text(v, color = color, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, fontSize = 16.sp, maxLines = 1)
        }
    }
}

private fun elapsed(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) String.format(java.util.Locale.US, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
    else String.format(java.util.Locale.US, "%02d:%02d", s / 60, s % 60)
}

/**
 * The engine's own lines from the in-app log ([GstLog]): its tags plus the VPN service and the
 * Xray core, newest last. Copy sends the lot, so a failure can be reported with its real cause.
 */
@Composable
fun EngineLogCard(tags: Set<String>, title: String = tr("گزارش این روش", "This method's log")) {
    val context = LocalContext.current
    val all by GstLog.lines.collectAsState()
    var open by remember { mutableStateOf(false) }
    val mine = remember(all, tags) { all.filter { e -> e.tag in tags &&
        (e.level == GstLog.Level.W || e.level == GstLog.Level.E ||
            Regex("(?i)connect|bootstrap|starting|started|ready|failed|error|timeout|stop").containsMatchIn(e.message))
    }.takeLast(60) }
    MmaCard {
        Row(Modifier.fillMaxWidth().clickable { open = !open }, verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontWeight = FontWeight.SemiBold, color = MmaText, modifier = Modifier.weight(1f))
            Text(if (open) tr("بستن", "Hide") else tr("نمایش (${mine.size})", "Show (${mine.size})"), fontSize = 12.sp, color = Sky)
        }
        if (open) {
            Spacer(Modifier.height(8.dp))
            if (mine.isEmpty()) {
                MmaNote(tr("هنوز چیزی ثبت نشده؛ یک بار وصل شوید.", "Nothing logged yet; connect once."))
            } else {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF0A0907)).padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    mine.takeLast(25).forEach { e ->
                        Text(
                            e.format(), fontSize = 10.5.sp, lineHeight = 14.sp, fontFamily = FontFamily.Monospace,
                            color = when (e.level) {
                                GstLog.Level.E -> MmaRed
                                GstLog.Level.W -> Busy
                                else -> Color.White.copy(alpha = 0.8f)
                            },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                MmaSecondary(tr("کپی گزارش", "Copy the log"), modifier = Modifier.fillMaxWidth()) {
                    copyText(context, mine.joinToString("\n") { it.format() })
                }
            }
        }
    }
}
