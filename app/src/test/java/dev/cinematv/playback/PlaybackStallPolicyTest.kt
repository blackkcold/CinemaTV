package dev.cinematv.playback

import org.junit.Assert.*
import org.junit.Test

class PlaybackStallPolicyTest {
    @Test fun firstFrameAndRebufferUseDifferentDeadlines() {
        assertEquals(18_000L, PlaybackStallPolicy.timeoutMs(hasRenderedFirstFrame = false))
        assertEquals(12_000L, PlaybackStallPolicy.timeoutMs(hasRenderedFirstFrame = true))
    }

    @Test fun anExistingRecoveryDeadlineCapsTheWatchdogWithoutArmingANewOne() {
        assertEquals(18_000L, PlaybackStallPolicy.timeoutMs(false, recoveryBudgetRemainingMs = null))
        assertEquals(12_000L, PlaybackStallPolicy.timeoutMs(true, recoveryBudgetRemainingMs = null))
        assertEquals(900L, PlaybackStallPolicy.timeoutMs(false, recoveryBudgetRemainingMs = 900L))
        assertEquals(900L, PlaybackStallPolicy.timeoutMs(true, recoveryBudgetRemainingMs = 900L))
        assertEquals(0L, PlaybackStallPolicy.timeoutMs(false, recoveryBudgetRemainingMs = 0L))
    }

    @Test fun pausedEndedAndNonPlaybackStatesDoNotStartRecoveryTimer() {
        assertFalse(PlaybackStallPolicy.shouldWatch(2, 2, 3, 4, false, false))
        assertFalse(PlaybackStallPolicy.shouldWatch(2, 2, 3, 4, true, false, outputSuppressed = true))
        assertFalse(PlaybackStallPolicy.shouldWatch(4, 2, 3, 4, true, true))
        assertFalse(PlaybackStallPolicy.shouldWatch(1, 2, 3, 4, true, false))
    }

    @Test fun preparingAndRebufferingAreObservedWithoutTreatingLoadingAsBuffering() {
        assertTrue(PlaybackStallPolicy.shouldWatch(2, 2, 3, 4, true, false))
        assertTrue("A first frame may remain absent after READY", PlaybackStallPolicy.shouldWatch(3, 2, 3, 4, true, false))
        assertTrue(PlaybackStallPolicy.shouldWatch(2, 2, 3, 4, true, true))
        assertFalse(PlaybackStallPolicy.shouldWatch(3, 2, 3, 4, true, true))
    }
}
