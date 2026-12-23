package dev.nativekit.core

import org.junit.Assert.assertEquals
import org.junit.Test
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

class DesignTest {
    @Test fun secondaryControlsShareTheRoundedGeometry() {
        assertEquals(16.dp, KitSize.SecondaryRadius)
        assertEquals(RoundedCornerShape(16.dp), KitShapes.Secondary)
        assertEquals(KitShapes.Secondary, KitShapes.rounded(KitSize.SecondaryRadius))
        assertEquals(KitSize.Action / 2, KitSize.CapsuleRadius)
        assertEquals(24.dp, KitSize.PanelRadius)
        assertEquals(26.dp, KitSize.DialogRadius)
    }

    @Test fun cornerRadiusIsBounded() {
        assertEquals(10f, ContinuousCornerGeometry.radius(80f, 20f, 50f), 0f)
        assertEquals(0f, ContinuousCornerGeometry.radius(80f, 20f, -1f), 0f)
        assertEquals(0f, ContinuousCornerGeometry.radius(Float.NaN, 20f, 1f), 0f)
    }

    @Test fun cubicMeetsEdges() {
        assertEquals(0f to 0f, ContinuousCornerGeometry.point(12f, 0f))
        assertEquals(12f to 12f, ContinuousCornerGeometry.point(12f, 1f))
        val mid = ContinuousCornerGeometry.point(1f, .5f)
        assertEquals(.83f, mid.first, .00001f)
        assertEquals(.17f, mid.second, .00001f)
        for (i in 0..100) {
            val a = ContinuousCornerGeometry.point(1f, i / 100f)
            val b = ContinuousCornerGeometry.point(1f, 1f - i / 100f)
            assertEquals(a.first, 1f - b.second, .00001f)
            assertEquals(a.second, 1f - b.first, .00001f)
        }
    }

    @Test fun cornerJoinHasMatchingTangentAndCurvature() {
        val a = ContinuousCornerGeometry.first
        val b = ContinuousCornerGeometry.second
        val ax = a.x - a.x2
        val ay = a.y - a.y2
        val bx = b.x1 - a.x
        val by = b.y1 - a.y
        assertEquals(ax, bx, .00001f)
        assertEquals(ay, by, .00001f)
        val a2x = a.x - 2 * a.x2 + a.x1
        val a2y = a.y - 2 * a.y2 + a.y1
        val b2x = b.x2 - 2 * b.x1 + a.x
        val b2y = b.y2 - 2 * b.y1 + a.y
        assertEquals(ax * a2y - ay * a2x, bx * b2y - by * b2x, .00001f)
        assertEquals(0f, a.y1, 0f)
        assertEquals(0f, a.y2, 0f)
        assertEquals(1f, b.x1, 0f)
        assertEquals(1f, b.x2, 0f)
    }

    @Test fun motionRespectsBrandAndReducedMotion() {
        val motion = KitMotion(focusScale = 1.1f, pressScale = .02f)
        assertEquals(1.08f, motion.scale(1f, 1f, false), .0001f)
        assertEquals(1f, motion.scale(1f, 1f, true), 0f)
    }
}
