package dev.cinematv.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerBackStepTest {
    @Test
    fun panelClosesFirst() {
        assertEquals(PlayerBackStep.CLOSE_PANEL, playerBackStep(true, true, false, false))
    }

    @Test
    fun hiddenControlsAreShownAndArmed() {
        assertEquals(PlayerBackStep.SHOW_CONTROLS, playerBackStep(false, false, false, false))
    }

    @Test
    fun visibleUnarmedControlsAreHidden() {
        assertEquals(PlayerBackStep.HIDE_CONTROLS, playerBackStep(false, true, false, false))
    }

    @Test
    fun visibleArmedControlsLeaveThePlayer() {
        assertEquals(PlayerBackStep.EXIT, playerBackStep(false, true, false, true))
    }

    @Test
    fun playbackErrorLeavesImmediately() {
        assertEquals(PlayerBackStep.EXIT, playerBackStep(false, true, true, false))
    }

    @Test
    fun playbackErrorWinsOverAnOpenPanel() {
        assertEquals(PlayerBackStep.EXIT, playerBackStep(true, true, true, false))
    }
}
