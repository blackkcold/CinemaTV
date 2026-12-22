package dev.cinematv.ui.tv.focus

import org.junit.Assert.*
import org.junit.Test

class TvTabFocusSwitchTest {
    @Test fun deferredEntryExpiresOnNewTabInputOnlyWhenEnabled() {
        val switch = TvTabFocusSwitch()
        val lease = TvNavigationEntryLease(3, switch.generation)
        val legacy = TvNavigationEntryLease(3, null)
        assertTrue(lease.isCurrent(3, switch.generation))
        switch.keyDown(1, 1)
        assertFalse(lease.isCurrent(3, switch.generation))
        assertTrue(legacy.isCurrent(3, switch.generation))
        assertFalse(legacy.isCurrent(4, switch.generation))
    }
    @Test fun programmaticFocusNeverArmsSwitch() {
        val switch = TvTabFocusSwitch()
        switch.focus(0)
        switch.focus(1)
        assertFalse(switch.hasPendingInput)
        switch.keyUp(1, 1, 0)
        assertNull(switch.take(switch.generation, 1, 0))
    }

    @Test fun releaseSettlesOnlyTheLatestFocus() {
        val switch = TvTabFocusSwitch()
        switch.focus(0)
        switch.keyDown(0, 1)
        switch.focus(1)
        switch.keyUp(1, 1, 0)
        val first = switch.generation
        switch.keyDown(1, 1)
        switch.focus(2)
        switch.keyUp(2, 1, 0)
        assertNull(switch.take(first, 2, 0))
        assertEquals(2, switch.take(switch.generation, 2, 0))
    }

    @Test fun repeatedKeysCanCrossMultipleTabsBeforeRelease() {
        val switch = TvTabFocusSwitch()
        switch.focus(0)
        switch.keyDown(0, 1)
        switch.focus(1)
        switch.keyDown(1, 1)
        switch.focus(2)
        switch.keyDown(2, 1)
        switch.focus(3)
        switch.keyUp(3, 1, 0)
        assertEquals(3, switch.take(switch.generation, 3, 0))
    }

    @Test fun reverseBackAndBlurInvalidateOldTimers() {
        val switch = TvTabFocusSwitch()
        switch.focus(1)
        switch.keyDown(1, 1)
        switch.focus(2)
        switch.keyUp(2, 1, 1)
        val old = switch.generation
        switch.keyDown(2, -1)
        switch.focus(1)
        switch.keyUp(1, -1, 1)
        assertFalse(switch.hasPendingInput)
        assertNull(switch.take(old, 2, 1))
        switch.keyDown(1, 1)
        switch.focus(2)
        switch.keyUp(2, 1, 1)
        val pending = switch.generation
        switch.blur()
        assertNull(switch.take(pending, 2, 1))
        assertNull(switch.focused)
    }
}
