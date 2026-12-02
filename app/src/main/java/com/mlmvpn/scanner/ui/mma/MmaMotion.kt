package com.mlmvpn.scanner.ui.mma

import android.provider.Settings
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/**
 * Motion kit (Round 35): one frame clock per animated thing, read only in the draw phase, so the
 * gold page, the power ring and the chart move every frame without recomposing anything; springs
 * for every touch; and a soft rise when a method's page opens.
 *
 * Everything here stops when its page is parked off screen ([com.mlmvpn.scanner.ui.LocalTabVisible])
 * and when the phone's own "remove animations" setting is on.
 */

/** False when the user turned animations off in the phone's developer/accessibility settings. */
@Composable
fun motionEnabled(): Boolean {
    val context = LocalContext.current
    return remember {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
        }.getOrDefault(true)
    }
}

/**
 * Seconds since this clock started, advanced on every frame while [running]. Read `.value` inside
 * a draw lambda (Canvas, drawBehind, graphicsLayer) and only that drawing is redone each frame.
 */
@Composable
fun rememberMotionClock(running: Boolean = true): State<Float> {
    val visible = com.mlmvpn.scanner.ui.LocalTabVisible.current
    val on = running && visible && motionEnabled()
    val t = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(on) {
        if (!on) return@LaunchedEffect
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (last != 0L) t.floatValue += ((now - last).coerceAtMost(100_000_000L)) / 1_000_000_000f
                last = now
            }
        }
    }
    return t
}

/** Shrinks a little under the finger and springs back when released. */
fun Modifier.pressBounce(source: MutableInteractionSource, pressedScale: Float = 0.95f): Modifier = composed {
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(
        if (pressed) pressedScale else 1f,
        spring(dampingRatio = 0.45f, stiffness = 520f),
        label = "press",
    )
    graphicsLayer { scaleX = s; scaleY = s }
}

/** A click with the spring above and the theme's ripple. */
fun Modifier.bounceClick(enabled: Boolean = true, pressedScale: Float = 0.95f, onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    this
        .pressBounce(source, pressedScale)
        .clickable(interactionSource = source, indication = LocalIndication.current, enabled = enabled, onClick = onClick)
}

/**
 * A feature page's slot in the app host: parked off screen when hidden (so its work keeps running),
 * and rising into place -- fade, a small lift and a scale from 94% -- the moment it is opened.
 */
@Composable
fun Modifier.tabSlot(visible: Boolean): Modifier {
    val motion = motionEnabled()
    val p by animateFloatAsState(
        if (visible) 1f else 0f,
        if (visible && motion) tween(420, easing = FastOutSlowInEasing) else snap(),
        label = "tabSlot",
    )
    return this
        .offset(x = if (visible) 0.dp else 10000.dp)
        .graphicsLayer {
            if (p < 1f) {
                alpha = p
                val s = 0.94f + 0.06f * p
                scaleX = s
                scaleY = s
                translationY = (1f - p) * 36.dp.toPx()
            }
        }
}

/**
 * A card that rises in the first time it is shown: [order] staggers a column of them by 55 ms each
 * so a page assembles top to bottom instead of popping in all at once.
 */
fun Modifier.riseIn(order: Int = 0): Modifier = composed {
    val motion = motionEnabled()
    val target = remember { androidx.compose.animation.core.Animatable(if (motion) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (target.value < 1f) {
            kotlinx.coroutines.delay(55L * order.coerceIn(0, 8))
            target.animateTo(1f, tween(460, easing = FastOutSlowInEasing))
        }
    }
    graphicsLayer {
        val p = target.value
        if (p < 1f) {
            alpha = p
            translationY = (1f - p) * 28.dp.toPx()
        }
    }
}

/** [riseIn] as a plain modifier value, for call sites that chain with `then`. */
fun riseInModifier(): Modifier = Modifier.riseIn(0)
