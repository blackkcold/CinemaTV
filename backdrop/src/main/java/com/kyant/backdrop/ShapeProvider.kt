package com.kyant.backdrop

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection

@Immutable
internal class ShapeProvider(val shapeBlock: () -> Shape) {

    private var _shape: Shape? = null
    private var _outline: Outline? = null
    private var _size: Size = Size.Unspecified
    private var _layoutDirection: LayoutDirection? = null
    private var _density: Float? = null

    val innerShape
        get() = shapeBlock()

    /**
     * Two providers built for the same material must compare equal even when a recomposition
     * created a new lambda: [DrawBackdropElement] compares providers with `==`, and a
     * reference-only provider invalidates the whole material chain on every parent
     * recomposition. Every production call site passes a pure, cheap shape factory, so
     * evaluating it here is safe.
     */
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ShapeProvider) return false
        if (shapeBlock === other.shapeBlock) return true
        return innerShape == other.innerShape
    }

    override fun hashCode(): Int = innerShape.hashCode()

    val shape = object : Shape {

        override fun createOutline(
            size: Size,
            layoutDirection: LayoutDirection,
            density: Density
        ): Outline {
            val shape = shapeBlock()
            if (_shape != shape) {
                _shape = shape
                _outline = null
            }
            if (_outline == null || _size != size || _layoutDirection != layoutDirection || _density != density.density) {
                _size = size
                _layoutDirection = layoutDirection
                _density = density.density
                _outline = shape.createOutline(size, layoutDirection, density)
            }

            return _outline!!
        }
    }
}
