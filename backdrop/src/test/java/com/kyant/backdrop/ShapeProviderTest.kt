package com.kyant.backdrop

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Test

class ShapeProviderTest {
    @Test
    fun differentFactoriesWithTheSameShapeAreEqual() {
        val first = ShapeProvider { RoundedCornerShape(24.dp) }
        val second = ShapeProvider { RoundedCornerShape(24.dp) }
        assertNotSame(first.shapeBlock, second.shapeBlock)
        assertEquals(first, second)
        assertEquals(first.hashCode(), second.hashCode())
    }

    @Test
    fun differentRadiiAreNotEqual() {
        assertNotEquals(
            ShapeProvider { RoundedCornerShape(24.dp) },
            ShapeProvider { RoundedCornerShape(28.dp) },
        )
    }

    @Test
    fun sameFactoryInstanceShortCircuits() {
        val block: () -> Shape = { CircleShape }
        assertEquals(ShapeProvider(block), ShapeProvider(block))
    }

    @Test
    fun differentShapeKindsAreNotEqual() {
        assertNotEquals(
            ShapeProvider { CircleShape },
            ShapeProvider { RoundedCornerShape(8.dp) },
        )
    }
}
