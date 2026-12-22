package dev.nativekit.core

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** Normalized cubic segments from the top edge to the right edge. */
data class CornerSegment(val x1: Float, val y1: Float, val x2: Float, val y2: Float,
    val x: Float, val y: Float)

object ContinuousCornerGeometry {
    val first = CornerSegment(.39f, 0f, .66f, 0f, .83f, .17f)
    val second = CornerSegment(1f, .34f, 1f, .61f, 1f, 1f)

    fun radius(width: Float, height: Float, requested: Float): Float {
        if (!width.isFinite() || !height.isFinite() || !requested.isFinite()) return 0f
        return requested.coerceIn(0f, minOf(width, height).coerceAtLeast(0f) / 2f)
    }

    /** Point on the normalized top-right corner, measured from its top-edge start. */
    fun point(radius: Float, t: Float): Pair<Float, Float> {
        val u = t.coerceIn(0f, 1f) * 2
        val segment = if (u <= 1f) first else second
        val x0 = if (u <= 1f) 0f else first.x
        val y0 = if (u <= 1f) 0f else first.y
        val v = if (u <= 1f) u else u - 1f
        val a = 1f - v
        fun cubic(p0: Float, p1: Float, p2: Float, p3: Float) =
            radius * (a*a*a*p0 + 3*a*a*v*p1 + 3*a*v*v*p2 + v*v*v*p3)
        return cubic(x0, segment.x1, segment.x2, segment.x) to
            cubic(y0, segment.y1, segment.y2, segment.y)
    }
}

/** Two mirrored cubic segments per corner, tangent and curvature continuous at the join. */
data class ContinuousCornerShape(val corner: Dp = 16.dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val w = size.width
        val h = size.height
        val r = ContinuousCornerGeometry.radius(w, h, with(density) { corner.toPx() })
        val path = Path().apply {
            fun cornerAt(index: Int) {
                fun x(x: Float, y: Float) = when (index) {
                    0 -> w - r + x * r
                    1 -> w - y * r
                    2 -> r - x * r
                    else -> y * r
                }
                fun y(x: Float, y: Float) = when (index) {
                    0 -> y * r
                    1 -> h - r + x * r
                    2 -> h - y * r
                    else -> r - x * r
                }
                fun segment(s: CornerSegment) = cubicTo(
                    x(s.x1, s.y1), y(s.x1, s.y1), x(s.x2, s.y2), y(s.x2, s.y2),
                    x(s.x, s.y), y(s.x, s.y))
                segment(ContinuousCornerGeometry.first)
                segment(ContinuousCornerGeometry.second)
            }
            moveTo(r, 0f)
            lineTo(w-r, 0f); cornerAt(0)
            lineTo(w, h-r); cornerAt(1)
            lineTo(r, h); cornerAt(2)
            lineTo(0f, r); cornerAt(3)
            close()
        }
        return Outline.Generic(path)
    }
}
