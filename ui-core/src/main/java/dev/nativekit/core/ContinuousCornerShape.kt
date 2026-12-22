package dev.nativekit.core

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** Extent along each edge. A cubic joins each straight edge with zero curvature. */
object ContinuousCornerGeometry {
    fun radius(width: Float, height: Float, requested: Float): Float {
        if (!width.isFinite() || !height.isFinite() || !requested.isFinite()) return 0f
        return requested.coerceIn(0f, minOf(width, height).coerceAtLeast(0f) / 2f)
    }

    /** Top right corner in local coordinates, from (0,r) to (r,0). */
    fun point(radius: Float, t: Float): Pair<Float, Float> {
        val u = t.coerceIn(0f, 1f)
        return radius * u * u * u to radius * (1f-u) * (1f-u) * (1f-u)
    }
}

/**
 * Four independent cubic corners. Control points coincide with the rectangle vertex.
 * Straight edges meet the cubic with tangent continuity and zero normal acceleration.
 * Radius is clamped to half the shorter dimension. Use RoundedCornerShape for capsules.
 */
data class ContinuousCornerShape(val corner: Dp = 8.dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val w = size.width
        val h = size.height
        val r = ContinuousCornerGeometry.radius(w, h, with(density) { corner.toPx() })
        val path = Path().apply {
            moveTo(r, 0f)
            lineTo(w-r, 0f)
            cubicTo(w, 0f, w, 0f, w, r)
            lineTo(w, h-r)
            cubicTo(w, h, w, h, w-r, h)
            lineTo(r, h)
            cubicTo(0f, h, 0f, h, 0f, h-r)
            lineTo(0f, r)
            cubicTo(0f, 0f, 0f, 0f, r, 0f)
            close()
        }
        return Outline.Generic(path)
    }
}
