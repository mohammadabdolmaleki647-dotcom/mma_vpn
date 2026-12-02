package com.mlmvpn.scanner.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.mlmvpn.scanner.ui.home.Appearance

// =================================================================================================
// NOVA -- MMA's design system from 1.4.4 on.
//
// The iOS-glass look it replaces put every screen on a photo and every card on a blurred slice of
// that photo. Nova is built the other way round, as a set of layers you can name:
//
//   canvas   the page: near-black ink with a cool tint, and one soft glow of the accent at the top
//            (the only decoration on a page -- it says "MMA" without a logo)
//   surface  a card or a group: a solid, slightly lifted ink with a light top rim, so it reads
//            as raised by light rather than as a hole into a picture
//   raised   a dialog or a sheet: one step lighter again
//   accent   electric violet (#7C6CFF) for the one thing to press and for "on"; mint (#2EE59D)
//            is reserved for CONNECTED and success, and never used as decoration
//
// Glyphs are soft tiles (the colour at low strength with the glyph drawn in it), not solid
// squares; buttons are solid accent pills; type stays IRANSansX, white on ink.
//
// "Dim" (the old "light" setting) is not a white page -- the whole app draws white type -- but
// the same layers lifted toward slate.
// =================================================================================================

object Nova {
    // ── ink ──
    val Ink = Color(0xFF060608)
    val InkDim = Color(0xFF0F0E0B)
    val Surface = Color(0xFF14120F)
    val SurfaceDim = Color(0xFF1C1914)
    val Raised = Color(0xFF1B1813)
    val RaisedDim = Color(0xFF26221B)
    val Rim = Color(0xFFFFFFFF)

    // ── accents ──
    val Violet = Color(0xFFE8B04B)
    val VioletSoft = Color(0xFFF6D58E)
    val Mint = Color(0xFF2EE59D)
    val Sky = Color(0xFF60A5FA)

    // ── Gold Night (1.5.0): the accent is gold; "Violet" keeps its name for the call sites ──
    val Gold = Color(0xFFE8B04B)
    val GoldLight = Color(0xFFF6D58E)
    val GoldDeep = Color(0xFFC68A33)
    /** Type on a gold slab. */
    val OnGold = Color(0xFF1C1305)

    // ── type ──
    val TextSecondary = Color(0xFFB8B2A7)
    val TextSecondaryDim = Color(0xFFC6C0B4)
    val TextTertiary = Color(0xFF948D80)

    /** The page colour for the current appearance. */
    val canvas: Color
        @Composable get() = if (Appearance.isDark()) Ink else InkDim

    val surface: Color
        @Composable get() = if (Appearance.isDark()) Surface else SurfaceDim

    val raised: Color
        @Composable get() = if (Appearance.isDark()) Raised else RaisedDim
}

/**
 * The page: ink plus the accent's glow from the top edge, and a fainter sky glow low on the
 * trailing side so a long page does not end in flat black. Two radial gradients, drawn once per
 * frame of the host, no bitmaps.
 */
@Composable
fun Modifier.novaCanvas(animated: Boolean = true): Modifier {
    val base = Nova.canvas
    val dark = Appearance.isDark()
    val glow = Nova.Gold.copy(alpha = if (dark) 0.16f else 0.20f)
    val low = Nova.Gold.copy(alpha = if (dark) 0.08f else 0.11f)
    val dust = Nova.GoldLight
    // Round 35: the page breathes -- the two glows drift on slow, unrelated periods and a few
    // motes of gold dust float up through it. One frame clock, read only while drawing.
    val clock = com.mlmvpn.scanner.ui.mma.rememberMotionClock(animated)
    return this.drawBehind {
        val t = clock.value
        drawRect(base)
        val span = maxOf(size.width, size.height)
        val dx = kotlin.math.sin(t * 0.21f) * size.width * 0.14f
        val breathe = 1f + 0.06f * kotlin.math.sin(t * 0.37f)
        drawRect(
            Brush.radialGradient(
                colorStops = arrayOf(0f to glow, 0.6f to glow.copy(alpha = glow.alpha * 0.25f), 1f to Color.Transparent),
                center = Offset(size.width * 0.5f + dx, -span * 0.08f),
                radius = span * 0.62f * breathe,
            )
        )
        drawRect(
            Brush.radialGradient(
                colorStops = arrayOf(0f to low, 1f to Color.Transparent),
                center = Offset(
                    size.width * (0.95f - 0.10f * kotlin.math.sin(t * 0.17f)),
                    size.height * (0.92f - 0.05f * kotlin.math.cos(t * 0.13f)),
                ),
                radius = span * 0.55f,
            )
        )
        // A third, faint glow wandering across the middle of the page.
        drawRect(
            Brush.radialGradient(
                colorStops = arrayOf(0f to low.copy(alpha = low.alpha * 0.8f), 1f to Color.Transparent),
                center = Offset(
                    size.width * (0.5f + 0.42f * kotlin.math.sin(t * 0.09f + 1.3f)),
                    size.height * (0.5f + 0.25f * kotlin.math.cos(t * 0.07f)),
                ),
                radius = span * 0.40f,
            )
        )
        if (t > 0f) {
            val unit = 1.dp.toPx()
            for (i in 0 until 18) {
                val seed = (i * 7919 + 13) % 1000 / 1000f
                val seed2 = (i * 104729 + 71) % 1000 / 1000f
                val speed = 0.012f + 0.018f * seed2
                val y = 1f - ((seed + t * speed) % 1f)
                val x = (seed2 + 0.04f * kotlin.math.sin(t * (0.3f + seed) + i)) % 1f
                val twinkle = 0.5f + 0.5f * kotlin.math.sin(t * (0.8f + seed2) + i * 1.7f)
                val fade = kotlin.math.min(1f, kotlin.math.min(y, 1f - y) * 6f)
                drawCircle(
                    dust.copy(alpha = (0.10f + 0.28f * twinkle) * fade * (if (dark) 1f else 0.7f)),
                    radius = unit * (0.9f + 1.4f * seed),
                    center = Offset(x * size.width, y * size.height),
                )
            }
        }
    }
}

/** A full-size [novaCanvas] box: the page behind a screen or a full-screen modal. */
@Composable
fun NovaCanvas(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit = {}) {
    Box(modifier = modifier.fillMaxSize().novaCanvas(), content = content)
}

/**
 * A Nova surface: the solid lifted fill, a top-lit gradient on it, and a rim that is bright at
 * the top and fades out down the sides. [alpha] below 1 lets a picture show faintly through (the
 * home screen's dock over a wallpaper); everywhere else a surface is solid.
 */
@Composable
fun Modifier.novaSurface(shape: Shape, raised: Boolean = false, alpha: Float = 1f): Modifier {
    val dark = Appearance.isDark()
    val fill = (if (raised) Nova.raised else Nova.surface).copy(alpha = alpha)
    val lift = Color.White.copy(alpha = if (dark) 0.035f else 0.05f)
    val rimTop = Nova.Gold.copy(alpha = if (dark) 0.30f else 0.36f)
    val rimLow = Nova.Gold.copy(alpha = if (dark) 0.10f else 0.13f)
    return this
        .clip(shape)
        .background(fill, shape)
        .background(Brush.verticalGradient(listOf(lift, Color.Transparent)), shape)
        .border(0.8.dp, Brush.verticalGradient(listOf(rimTop, rimLow)), shape)
}
