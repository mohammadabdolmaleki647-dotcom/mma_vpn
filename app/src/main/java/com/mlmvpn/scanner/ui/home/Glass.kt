package com.mlmvpn.scanner.ui.home

import com.mlmvpn.scanner.ui.theme.novaSurface

import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A card's surface. The name is from the iOS-glass design this app had until 1.4.3, kept because
 * some two hundred call sites use it; what it draws now is a Nova surface (see ui/theme/Nova.kt):
 * a solid, top-lit ink panel with a light rim. No more refracted wallpaper slices -- they cost a
 * full-screen bitmap and made text contrast depend on the photo underneath.
 *
 * On the home screen ([underScrim] false, over the wallpaper) the panel is slightly translucent,
 * so the dock still belongs to the picture it floats on.
 */
@Composable
fun Modifier.frostedGlass(
    shape: Shape,
    /** Kept for the call sites; a Nova surface is the same over a wallpaper and off it. */
    @Suppress("UNUSED_PARAMETER") overWallpaper: Boolean = Appearance.wallpaperEverywhere,
    /** False only on the home screen, where the panel lets a little of the wallpaper through. */
    underScrim: Boolean = true,
): Modifier = this.novaSurface(shape, alpha = if (underScrim) 1f else 0.86f)

/**
 * Fades the top few dp of a scrolling surface to nothing, so content passing under the clock and
 * battery dissolves instead of ending on a hard line.
 *
 * The mask is a `DstIn` gradient, which multiplies what is already drawn by the gradient's alpha.
 * That only works if the content has been rendered to its own buffer first, which is what
 * `CompositingStrategy.Offscreen` is for -- without it the blend runs against whatever is on the
 * screen underneath and the fade turns into a grey smear.
 */
fun Modifier.fadingTopEdge(height: Dp): Modifier = this
    .fadingEdges(top = height, bottom = 0.dp)

/**
 * A small phone (Android 8, or a heap under 200 MB -- the TV boxes and the entry-level phones of the
 * freeze reports) does without the cosmetic fades. Each one is a full-screen offscreen layer the
 * whole page is drawn into on every frame, and on those phones that layer is what kept the main
 * thread drawing for seconds and ran the app out of memory (freeze and OOM reports, 1.2.41).
 */
internal val liteRendering: Boolean by lazy {
    android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.P || Runtime.getRuntime().maxMemory() < 200L * 1024 * 1024
}

/**
 * The same fade at BOTH ends of a scrolling surface.
 *
 * The bottom one exists for the same reason as the top one and had simply been missing: content
 * scrolled under the system navigation bar and stopped at a hard line, so the last row on screen
 * was sliced in half by a transparent bar with nothing softening it. On a page that is edge to
 * edge -- which every page in this app now is -- that reads as a rendering fault.
 *
 * One pass, not two: each fade is a `DstIn` gradient over the same offscreen buffer, and running
 * them as separate modifiers would allocate a second layer for the whole scrolling surface.
 */
fun Modifier.fadingEdges(top: Dp, bottom: Dp): Modifier = if (liteRendering) this else this
    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
    .drawWithContent {
        drawContent()
        val topPx = top.toPx()
        if (topPx > 0f) {
            drawRect(
                brush = Brush.verticalGradient(
                    0f to Color.Transparent,
                    1f to Color.Black,
                    startY = 0f,
                    endY = topPx,
                ),
                size = Size(size.width, topPx),
                blendMode = BlendMode.DstIn,
            )
        }
        val bottomPx = bottom.toPx()
        if (bottomPx > 0f) {
            drawRect(
                brush = Brush.verticalGradient(
                    0f to Color.Black,
                    1f to Color.Transparent,
                    startY = size.height - bottomPx,
                    endY = size.height,
                ),
                topLeft = Offset(0f, size.height - bottomPx),
                size = Size(size.width, bottomPx),
                blendMode = BlendMode.DstIn,
            )
        }
    }

