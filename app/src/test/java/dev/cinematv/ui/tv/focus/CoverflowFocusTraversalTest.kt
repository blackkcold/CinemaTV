package dev.cinematv.ui.tv.focus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CoverflowFocusTraversalTest {
    private val keys = listOf("work-a", "work-b", "work-c", "work-d")

    @Test
    fun oppositeKeyCancelsAnUncomposedDestination() {
        assertEquals("work-b", nextCoverflowFocusTarget(keys, "work-a", "work-c", -1))
    }

    @Test
    fun repeatedKeysAdvanceFromThePendingDestination() {
        assertEquals("work-d", nextCoverflowFocusTarget(keys, "work-a", "work-c", 1))
    }

    @Test
    fun stalePendingKeyFallsBackToTheActuallyFocusedCard() {
        assertEquals("work-c", nextCoverflowFocusTarget(keys, "work-b", "removed", 1))
    }

    @Test
    fun movementAtEitherEndDoesNotInventAnotherTarget() {
        assertNull(nextCoverflowFocusTarget(keys, "work-a", null, -1))
        assertNull(nextCoverflowFocusTarget(keys, "work-d", null, 1))
    }
}
