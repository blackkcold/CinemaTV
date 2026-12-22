package dev.nativekit.core

import org.junit.Assert.assertEquals
import org.junit.Test

class DesignTest {
    @Test fun cornerRadiusIsBounded() {
        assertEquals(10f, ContinuousCornerGeometry.radius(80f, 20f, 50f), 0f)
        assertEquals(0f, ContinuousCornerGeometry.radius(80f, 20f, -1f), 0f)
        assertEquals(0f, ContinuousCornerGeometry.radius(Float.NaN, 20f, 1f), 0f)
    }

    @Test fun cubicMeetsEdges() {
        assertEquals(0f to 12f, ContinuousCornerGeometry.point(12f, 0f))
        assertEquals(12f to 0f, ContinuousCornerGeometry.point(12f, 1f))
    }

    @Test fun motionRespectsBrandAndReducedMotion() {
        val motion = KitMotion(focusScale = 1.1f, pressScale = .02f)
        assertEquals(1.08f, motion.scale(1f, 1f, false), .0001f)
        assertEquals(1f, motion.scale(1f, 1f, true), 0f)
    }
}
