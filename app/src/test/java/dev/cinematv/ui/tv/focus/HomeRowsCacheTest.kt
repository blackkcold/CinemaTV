package dev.cinematv.ui.tv.focus

import dev.cinematv.data.MediaItem
import dev.cinematv.ui.shared.presentationKey
import org.junit.Assert.*
import org.junit.Test

class HomeRowsCacheTest {
    private fun item(id: String) = MediaItem(id = id, title = id)

    @Test fun repeatedGuardsReuseRowsButEveryListAndEmptyStateInvalidates() {
        val cache = HomeRowsCache()
        val history = listOf(item("h"))
        val featured = listOf(item("f"))
        val series = listOf(item("s"))
        val discovery = listOf(item("d"))
        val first = cache.rows(history, featured, series, discovery, false)
        assertSame(first, cache.rows(history, featured, series, discovery, false))
        assertNotSame(first, cache.rows(history, featured, series, discovery, true))
        val withoutHistory = cache.rows(emptyList(), featured, series, discovery, false)
        assertFalse(withoutHistory.any { it.region == HomeRegions.CONTINUE })
        val replacement = listOf(item("new"))
        val changed = cache.rows(history, replacement, series, discovery, false)
        assertEquals(replacement[0].presentationKey, changed.first { it.region == HomeRegions.FEATURED }.entryKey)
        assertFalse(changed.any { featured[0].presentationKey in it.itemKeys })
        val noSeries = cache.rows(history, replacement, emptyList(), discovery, false)
        assertFalse(noSeries.any { it.region == HomeRegions.SERIES })
        val noDiscovery = cache.rows(history, replacement, emptyList(), emptyList(), true)
        assertFalse(noDiscovery.any { it.region == HomeRegions.DISCOVERY })
        assertTrue(noDiscovery.any { it.region == HomeRegions.EMPTY })
    }

    @Test fun replacedItemAndStaleBookmarkUseCurrentRows() {
        val cache = HomeRowsCache()
        val original = listOf(item("old"))
        val rows = cache.rows(emptyList(), original, emptyList(), emptyList(), false)
        val replacement = listOf(item("new"))
        val current = cache.rows(emptyList(), replacement, emptyList(), emptyList(), false)
        assertNotSame(rows, current)
        val target = HomeFocusTraversal.verticalTarget(current, HomeRegions.HERO, 1,
            mapOf(HomeRegions.FEATURED to original[0].presentationKey))
        assertEquals(replacement[0].presentationKey, target?.itemKey)
        val sameId = listOf(replacement[0].copy(title = "updated"))
        assertNotSame(current, cache.rows(emptyList(), sameId, emptyList(), emptyList(), false))
    }
}
