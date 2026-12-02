package com.mlmvpn.scanner.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mlmvpn.scanner.R
import com.mlmvpn.scanner.utils.S
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** Shared across activity recreations, reset only with the process. */
object IntroState {
    @Volatile var played: Boolean = false
    @Volatile var invited: Boolean = false
}

private data class IntroStar(val x: Float, val y: Float, val radius: Float, val phase: Float)

/** A single, finite timeline drives a new Gold Night constellation and shield reveal. */
@Composable
fun SplashScreen(onFinished: () -> Unit) {
    val timeline = remember { Animatable(0f) }
    val stars = remember {
        val random = Random(1406)
        List(96) { IntroStar(random.nextFloat(), random.nextFloat(), 0.6f + random.nextFloat() * 1.5f, random.nextFloat()) }
    }
    LaunchedEffect(Unit) {
        timeline.animateTo(1f, tween(durationMillis = 2900, easing = LinearEasing))
        onFinished()
    }
    val gold = Color(0xFFE8B04B)
    val bright = Color(0xFFFFE9B1)
    val dark = Color(0xFF060608)
    fun phase(start: Float, end: Float): Float = ((timeline.value - start) / (end - start)).coerceIn(0f, 1f)
    val reveal = phase(0.16f, 0.56f)
    val title = phase(0.48f, 0.73f)
    val fade = 1f - phase(0.89f, 1f)

    Box(Modifier.fillMaxSize().background(dark).alpha(fade), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val unit = min(size.width, size.height)
            val center = Offset(size.width / 2f, size.height * 0.40f)
            val t = timeline.value
            val sky = phase(0f, 0.28f)
            drawRect(Brush.radialGradient(listOf(gold.copy(alpha = 0.18f * sky), Color.Transparent), center, unit * 0.65f))
            stars.forEach { star ->
                val x = star.x * size.width
                val y = ((star.y + 0.04f * t) % 1f) * size.height
                val glow = (0.35f + 0.65f * ((sin((t * 5f + star.phase * 6.28f).toDouble()).toFloat() + 1f) / 2f)) * sky
                drawCircle(bright.copy(alpha = glow * 0.65f), star.radius * density, Offset(x, y))
            }
            // Three independently turning arcs form a small golden solar system.
            val orbit = unit * (0.19f + 0.05f * reveal)
            for (i in 0..2) {
                val radius = orbit + unit * 0.055f * i
                val rotation = (t * (210f - i * 55f) + i * 125f) % 360f
                drawArc(gold.copy(alpha = sky * (0.48f - i * 0.10f)), rotation, 115f + i * 18f, false,
                    topLeft = Offset(center.x - radius, center.y - radius), size = Size(radius * 2f, radius * 2f),
                    style = Stroke(width = (2.2f - 0.4f * i) * density, cap = StrokeCap.Round))
                val angle = (rotation + 115f + i * 18f) * PI.toFloat() / 180f
                val point = Offset(center.x + cos(angle) * radius, center.y + sin(angle) * radius)
                drawCircle(Brush.radialGradient(listOf(bright.copy(alpha = 0.9f * sky), gold.copy(alpha = 0.35f * sky), Color.Transparent), point, 12f * density), 12f * density, point)
                drawCircle(bright.copy(alpha = sky), 2.2f * density, point)
            }
            // Shield grows out of a soft central flare; no fake loading progress.
            val scale = unit * (0.22f + reveal * 0.08f)
            fun p(x: Float, y: Float) = Offset(center.x + x * scale, center.y + y * scale)
            val shield = Path().apply {
                p(0f, -0.54f).let { moveTo(it.x, it.y) }
                p(0.43f, -0.36f).let { lineTo(it.x, it.y) }
                p(0.43f, 0.03f).let { lineTo(it.x, it.y) }
                val a = p(0.43f, 0.31f); val b = p(0.22f, 0.48f); val c = p(0f, 0.56f)
                cubicTo(a.x, a.y, b.x, b.y, c.x, c.y)
                val d = p(-0.22f, 0.48f); val e = p(-0.43f, 0.31f); val f = p(-0.43f, 0.03f)
                cubicTo(d.x, d.y, e.x, e.y, f.x, f.y)
                p(-0.43f, -0.36f).let { lineTo(it.x, it.y) }; close()
            }
            drawPath(shield, Color(0xFF17120C), alpha = reveal)
            drawPath(shield, Brush.verticalGradient(listOf(bright, gold, Color(0xFF95621D))), alpha = reveal,
                style = Stroke(width = 3.4f * density, cap = StrokeCap.Round))
            val letter = Path().apply {
                p(-0.24f, 0.24f).let { moveTo(it.x, it.y) }; p(-0.24f, -0.20f).let { lineTo(it.x, it.y) }
                p(0f, 0.04f).let { lineTo(it.x, it.y) }; p(0.24f, -0.20f).let { lineTo(it.x, it.y) }
                p(0.24f, 0.24f).let { lineTo(it.x, it.y) }
            }
            drawPath(letter, bright, alpha = phase(0.32f, 0.6f), style = Stroke(width = 4f * density, cap = StrokeCap.Round))
        }
        Column(Modifier.fillMaxSize().padding(horizontal = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(0.67f))
            Text("MMA", color = bright, fontSize = 38.sp, letterSpacing = 8.sp, fontWeight = FontWeight.Black,
                modifier = Modifier.graphicsLayer { alpha = title; translationY = (1f - title) * 24f })
            Spacer(Modifier.height(8.dp))
            Text(S(R.string.intro_tagline), color = Color(0xFFF0E1C5).copy(alpha = title), fontSize = 13.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.weight(0.33f))
        }
    }
}
