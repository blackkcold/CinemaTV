package dev.cinematv.data

import dev.cinematv.data.ratings.Rating
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RatingFilterTest {
    @Test
    fun structuredTmdbRatingSatisfiesItsSourceThreshold() {
        val item = MediaItem(
            id = "item", title = "Title",
            ratings = listOf(Rating("tmdb", "community", 8.5, 10)),
        )
        assertTrue(SearchFilters(ratingSource = "TMDB", minRating = 8.0).matches(item))
        assertFalse(SearchFilters(ratingSource = "TMDB", minRating = 9.0).matches(item))
    }

    @Test
    fun legacyTmdbRatingRemainsAFallback() {
        val item = MediaItem(id = "item", title = "Title", rating = "7.4", ratingSource = "TMDB")
        assertTrue(SearchFilters(ratingSource = "TMDB", minRating = 7.0).matches(item))
        assertFalse(SearchFilters(ratingSource = "TMDB", minRating = 8.0).matches(item))
    }

    @Test
    fun aSourceFilterRejectsAnItemWithoutThatSource() {
        val item = MediaItem(
            id = "item", title = "Title",
            ratings = listOf(Rating("douban", "community", 8.7, 10, licenseExpiresAt = Long.MAX_VALUE)),
        )
        assertFalse(SearchFilters(ratingSource = "TMDB", minRating = 8.0).matches(item))
    }
}
