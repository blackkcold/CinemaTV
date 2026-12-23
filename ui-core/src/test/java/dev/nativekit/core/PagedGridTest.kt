package dev.nativekit.core

import org.junit.Assert.*
import org.junit.Test

class PagedGridTest {
    @Test fun emptyAndShortLists() {
        assertEquals(0, PagedGrid(0, 4, 3).pageCount)
        val short = PagedGrid(1, 4, 3)
        assertEquals(1, short.rows(0))
        assertEquals(0, short.rowOf(0))
    }
    @Test fun partialPagesAndBounds() {
        val grid = PagedGrid(53, 8, 3)
        assertEquals(3, grid.pageCount)
        assertEquals(48, grid.start(2))
        assertEquals(53, grid.endExclusive(2))
        assertEquals(1, grid.rows(2))
        assertEquals(2, grid.rowOf(47))
        assertEquals(2, grid.pageOf(900))
        assertEquals(0, grid.pageOf(-1))
        assertEquals(48, grid.start(900))
    }
    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidGeometry() { PagedGrid(1, 0, 3) }
}
