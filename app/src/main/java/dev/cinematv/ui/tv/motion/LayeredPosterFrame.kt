package dev.cinematv.ui.tv.motion

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import dev.cinematv.ui.tv.design.TvColors

/** The frame clips oversized artwork; labels, border and progress are separate live siblings. */
@Composable
fun LayeredPosterFrame(
    motion: FocusPressMotion,
    focused: Boolean,
    modifier: Modifier = Modifier,
    /** Depth/shadow switches from the active visual theme. Never affects size or position. */
    cardDepth: Boolean = true,
    cardShadow: Boolean = true,
    artwork: @Composable BoxScope.() -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    Box(modifier
        .graphicsLayer {
            // Cinematic pose vs flat pose. Both are layer-only transforms, so switching the
            // theme never changes the card's measured size or the rail's layout.
            rotationX = if (cardDepth) motion.rotationX else 0f
            rotationY = if (cardDepth) motion.rotationY else 0f
            cameraDistance = 900f * density
            // Focus changes this once; never animate shadow radius/elevation.
            shadowElevation = if (cardShadow && focused) 16.dp.toPx() else 0f
            this.shape = shape
            clip = false
        }
        .clip(shape)
        .background(TvColors.Surface)) {
        Box(Modifier.fillMaxSize().posterArtworkMotion(motion), content = artwork)
        // A live, independent face sheen. Reduced Motion retains its static focus
        // material; neither artwork bitmaps nor typography are raster-cached here.
        if (focused && cardDepth) Box(Modifier.matchParentSize().drawWithCache {
            val center = Offset(size.width * .5f, -size.height * .45f)
            val brush = Brush.radialGradient(listOf(Color.White.copy(alpha = .18f), Color.Transparent),
                center = center, radius = size.width)
            onDrawBehind {
                val shift = size.width * motion.rotationY / 20f
                translate(left = shift) {
                    drawCircle(brush, radius = size.width, center = center - Offset(shift, 0f))
                }
            }
        })
        content()
    }
}
