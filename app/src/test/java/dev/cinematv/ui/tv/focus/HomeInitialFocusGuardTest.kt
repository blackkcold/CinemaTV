package dev.cinematv.ui.tv.focus

import dev.cinematv.FocusCoordinator
import org.junit.Assert.*
import org.junit.Test

class HomeInitialFocusGuardTest {
    private fun hero() = FocusCoordinator.Bookmark(HomeRegions.HERO, "primary")

    @Test fun firstAutomaticNavigationIconAndEmptyHeroReplacementAllowInitialLanding() {
        val owner = TvNavigationFocusOwner()
        val visit = HomeInitialFocusVisit(owner)
        val first = visit.guard("HOME", null)
        owner.update(true) // Platform chooses an initial navigation icon.
        assertTrue(first.canRequest("HOME", null, false))
        assertFalse(first.canRequest("HOME", null, true))

        owner.update(false)
        owner.acquireContentFocus() // The empty hero's action held focus.
        val emptyHero = hero()
        val replacement = visit.guard("HOME", emptyHero)
        assertTrue(replacement.canRequest("HOME", emptyHero, false))
        assertTrue(replacement.canRequest("HOME", emptyHero, true))
    }

    @Test fun lateDataCannotStealFocusAfterContentMovedToNavigation() {
        val owner = TvNavigationFocusOwner()
        val visit = HomeInitialFocusVisit(owner)
        owner.acquireContentFocus()
        owner.update(true)
        val bookmark = hero()
        val late = visit.guard("HOME", bookmark)
        assertFalse(late.canRequest("HOME", bookmark, false))
        assertFalse(late.canRequest("HOME", bookmark, true))
    }

    @Test fun upInEitherWaitAndNavigationRoundTripInvalidateEvenWithSameBookmark() {
        for (roundTrip in listOf(false, true)) for (frame in 0..1) {
            val owner = TvNavigationFocusOwner()
            owner.acquireContentFocus()
            val bookmark = hero()
            val guard = HomeInitialFocusVisit(owner).guard("HOME", bookmark)
            assertTrue(guard.canRequest("HOME", bookmark, false))
            repeat(frame) { assertTrue(guard.canRequest("HOME", bookmark, false)) }
            owner.update(true)
            if (roundTrip) owner.update(false)
            assertFalse(guard.canRequest("HOME", bookmark, false))
            assertFalse(guard.canRequest("HOME", bookmark, true))
        }
    }

    @Test fun otherContentNewBookmarkAndExplicitRouteChangeCancelInitialRequest() {
        val owner = TvNavigationFocusOwner()
        val bookmark = hero()
        val visit = HomeInitialFocusVisit(owner)
        val guard = visit.guard("HOME", bookmark)
        assertFalse(guard.canRequest("MOVIES", bookmark, false))
        assertFalse(guard.canRequest("HOME", hero(), false))
        val rail = FocusCoordinator.Bookmark(HomeRegions.FEATURED, "movie")
        assertFalse(visit.guard("HOME", rail).canRequest("HOME", rail, false))
        owner.acquireContentFocus()
        assertFalse(guard.canRequest("HOME", bookmark, false))
    }

    @Test fun navigationFromAnotherPageDoesNotCountAsLeavingHomeContent() {
        val owner = TvNavigationFocusOwner()
        owner.acquireContentFocus() // Content on another page.
        owner.update(true) // Explicit OK navigates to HOME with Tab switching off.
        val visit = HomeInitialFocusVisit(owner)
        val guard = visit.guard("HOME", null)
        assertTrue(guard.canRequest("HOME", null, false))
        assertFalse(guard.canRequest("HOME", null, true))
        owner.update(false)
        owner.acquireContentFocus() // HOME hero now owns focus.
        owner.update(true)
        assertFalse(visit.guard("HOME", null).canRequest("HOME", null, false))
    }
}
