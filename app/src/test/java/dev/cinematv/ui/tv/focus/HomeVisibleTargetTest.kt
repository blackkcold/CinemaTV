package dev.cinematv.ui.tv.focus

import org.junit.Assert.*
import org.junit.Test

class HomeVisibleTargetTest {
    @Test fun requiresFullVisibilityAndCurrentOrdinaryRails() {
        fun allowed(nav: Boolean = false, source: String = HomeRegions.FEATURED,
            target: String = HomeRegions.SERIES, row: Boolean = true, item: Boolean = true,
            current: Boolean = true) = HomeFocusTraversal.canRequestVisibleTarget(nav, source, target, row, item, current)
        assertTrue(allowed())
        assertFalse(allowed(nav = true))
        assertFalse(allowed(source = HomeRegions.HERO))
        assertFalse(allowed(target = HomeRegions.HERO))
        assertFalse(allowed(row = false))
        assertFalse(allowed(item = false))
        assertFalse(allowed(current = false))
    }

    @Test fun viewportEdgesMustContainTheEntireItem() {
        assertTrue(HomeFocusTraversal.fullyVisible(10, 20, 10, 30))
        assertFalse(HomeFocusTraversal.fullyVisible(9, 20, 10, 30))
        assertFalse(HomeFocusTraversal.fullyVisible(11, 20, 10, 30))
        assertFalse(HomeFocusTraversal.fullyVisible(10, 0, 10, 30))
    }
}
