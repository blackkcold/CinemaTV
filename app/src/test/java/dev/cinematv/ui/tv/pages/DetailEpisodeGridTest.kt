package dev.cinematv.ui.tv.pages

import org.junit.Assert.*
import org.junit.Test

class DetailEpisodeGridTest {
    @Test fun shortAndLongLayouts() {
        assertEquals(4, detailEpisodeGrid(12).columns)
        val grid = detailEpisodeGrid(36)
        assertEquals(8, grid.columns)
        assertEquals(2, grid.pageCount)
        assertEquals("25–36", detailEpisodeLabel(1, grid))
    }
    @Test fun verticalMovementCrossesPagesAndClampsPartialRows() {
        val grid = detailEpisodeGrid(27)
        assertEquals(26, episodeVerticalTarget(grid, 23, 1))
        assertEquals(18, episodeVerticalTarget(grid, 26, -1))
        assertNull(episodeVerticalTarget(grid, 26, 1))
        assertNull(episodeVerticalTarget(grid, 0, -1))
        assertNull(episodeVerticalTarget(grid, 27, 1))
    }
}
