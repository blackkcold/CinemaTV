package dev.cinematv

import org.junit.Assert.assertEquals
import org.junit.Test

class ProgressEventClockTest {
    @Test fun monotonicEventTimestampNeverMovesBackWhenWallClockDoes() {
        assertEquals(100L, monotonicProgressEventAt(0L, 100L))
        assertEquals(101L, monotonicProgressEventAt(100L, 100L))
        assertEquals(101L, monotonicProgressEventAt(100L, 50L))
        assertEquals(200L, monotonicProgressEventAt(100L, 200L))
    }
}
