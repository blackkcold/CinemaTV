package dev.cinematv.ui.mobile

import dev.cinematv.data.SearchFilters
import dev.cinematv.data.SearchRatingMode
import dev.cinematv.data.ratingMode
import dev.cinematv.data.withRatingMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MobileRatingFilterTest {
    @Test fun switchingRatingModeClearsHiddenDoubanTagAndResetsSelection() {
        val tagged = SearchFilters(doubanTag = "科幻").withRatingMode(SearchRatingMode.DoubanTag, "科幻")
        assertEquals(SearchRatingMode.DoubanTag, tagged.ratingMode)

        val tmdb = tagged.withRatingMode(toggleMobileRatingMode(tagged.ratingMode, SearchRatingMode.TmdbAtLeast8))
        assertEquals(SearchRatingMode.TmdbAtLeast8, tmdb.ratingMode)
        assertNull(tmdb.doubanTag)
        assertEquals(8.0, tmdb.minRating ?: 0.0, 0.0)
    }

    @Test fun tappingSelectedRatingChipReturnsToAny() {
        val current = SearchFilters().withRatingMode(SearchRatingMode.DoubanTop250)
        val next = current.withRatingMode(toggleMobileRatingMode(current.ratingMode, SearchRatingMode.DoubanTop250))
        assertEquals(SearchRatingMode.Any, next.ratingMode)
        assertNull(next.ratingSource)
        assertEquals(false, next.doubanTopOnly)
    }
}
