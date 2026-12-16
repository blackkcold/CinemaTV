package dev.cinematv.ui.tv

import org.junit.Assert.assertEquals
import org.junit.Test

class DetailRouteStateRetentionTest {
    @Test fun keepsOnlyTheTwoMostRecentDetailSessionsAcrossLongBrowsing() {
        val first = retainRecentDetailRoute(emptyList(), "DETAIL:movie-1")
        val second = retainRecentDetailRoute(first.retained, "DETAIL:movie-2")
        val player = retainRecentDetailRoute(second.retained, "PLAYER")
        val third = retainRecentDetailRoute(player.retained, "DETAIL:movie-3")

        assertEquals(listOf("DETAIL:movie-1"), first.retained)
        assertEquals(listOf("DETAIL:movie-1", "DETAIL:movie-2"), second.retained)
        assertEquals(second.retained, player.retained)
        assertEquals(listOf("DETAIL:movie-1"), third.evicted)
        assertEquals(listOf("DETAIL:movie-2", "DETAIL:movie-3"), third.retained)
    }

    @Test fun revisitingADetailPromotesItWithoutEvictingThePlayerReturnState() {
        val update = retainRecentDetailRoute(
            listOf("DETAIL:movie-1", "DETAIL:movie-2"),
            "DETAIL:movie-1",
        )

        assertEquals(emptyList<String>(), update.evicted)
        assertEquals(listOf("DETAIL:movie-2", "DETAIL:movie-1"), update.retained)
    }

    @Test fun nonDetailRoutesDoNotGrowTheDetailWindow() {
        val update = retainRecentDetailRoute(
            listOf("DETAIL:movie-1", "DETAIL:movie-2", "invalid"),
            "SEARCH",
        )

        assertEquals(listOf("DETAIL:movie-1", "DETAIL:movie-2"), update.retained)
        assertEquals(emptyList<String>(), update.evicted)
    }
}
