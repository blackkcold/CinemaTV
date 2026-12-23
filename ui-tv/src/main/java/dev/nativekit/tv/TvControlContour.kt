package dev.nativekit.tv

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.nativekit.core.KitShapes

/** Shared face and edge geometry for optical actions and lightweight choices. */
internal fun Modifier.tvControlContour(
    radius: Dp, focused: () -> Boolean, rim: Color, core: Color,
    focusFace: Color? = null, idleFace: Color? = null, idleRim: Boolean = false,
    protectLabel: Boolean = false, shape: Shape? = null,
): Modifier = drawWithCache {
    val r = minOf(radius.toPx(), size.width / 2, size.height / 2).coerceAtLeast(0f)
    val edgeInset = 1.dp.toPx().coerceAtMost(minOf(size.width, size.height) / 2)
    val faceInset = 3.dp.toPx().coerceAtMost(minOf(size.width, size.height) / 2)
    fun area(inset: Float) = Size((size.width - 2 * inset).coerceAtLeast(0f),
        (size.height - 2 * inset).coerceAtLeast(0f))
    fun customPath(inset: Float) = shape?.createOutline(area(inset), layoutDirection, this)?.toPath()
    val customOuter = customPath(0f)
    val customEdge = customPath(edgeInset)
    val customFace = if (focusFace != null) customPath(faceInset) else null
    val clip = if (protectLabel) customOuter ?: KitShapes.rounded(r.toDp())
        .createOutline(size, layoutDirection, this).toPath() else null
    val shade = if (protectLabel) {
        val ink = rim.copy(alpha = .38f)
        Brush.radialGradient(0f to ink, .55f to ink, 1f to rim.copy(alpha = 0f),
            center = Offset.Zero, radius = 1f)
    } else null
    fun DrawScope.contour(inset: Float, color: Color, path: androidx.compose.ui.graphics.Path?,
        stroke: Stroke? = null) {
        if (path != null) translate(inset, inset) { drawPath(path, color, style = stroke ?: Fill) }
        else drawRoundRect(color, topLeft = Offset(inset, inset), size = area(inset),
            cornerRadius = CornerRadius((r - inset).coerceAtLeast(0f)), style = stroke ?: Fill)
    }
    onDrawBehind {
        idleFace?.let { contour(0f, it, customOuter) }
        if (shade != null && clip != null && !focused()) clipPath(clip) {
            withTransform({
                translate(size.width / 2, size.height / 2)
                scale(size.width * .49f, size.height * .49f, pivot = Offset.Zero)
            }) { drawCircle(shade, radius = 1f, center = Offset.Zero) }
        }
        if (focused()) {
            if (focusFace != null) contour(faceInset, focusFace, customFace)
            contour(edgeInset, rim, customEdge, Stroke(4.dp.toPx()))
            contour(edgeInset, core, customEdge, Stroke(2.dp.toPx()))
        } else if (idleRim) {
            contour(edgeInset, core.copy(alpha = .28f), customEdge, Stroke(1.dp.toPx()))
        }
    }
}
