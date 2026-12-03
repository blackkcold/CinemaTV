package dev.cinematv.data.ratings

import dev.cinematv.data.MediaItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RatingRepositoryTest {
    private val now = 1_800_000_000_000L
    private val douban = Rating(
        RatingSources.DOUBAN, RatingKinds.COMMUNITY, 8.7, 10,
        attribution = "豆瓣公开页面 · 个人使用", licenseExpiresAt = Long.MAX_VALUE,
    )
    private val tmdb = Rating(RatingSources.TMDB, RatingKinds.COMMUNITY, 8.1, 10, votes = 1200)

    @Test
    fun displayKeepsSourcesSeparateAndOrdersDoubanFirst() {
        val item = MediaItem(id = "item", title = "Title", ratings = listOf(tmdb, douban))
        val display = RatingRepository.display(item, now)
        assertEquals(listOf(RatingSources.DOUBAN, RatingSources.TMDB), display.map { it.source })
        assertEquals(8.7, display.first().score, 0.0)
        assertEquals(8.1, display.last().score, 0.0)
    }

    @Test
    fun primaryPrefersTheRequestedSource() {
        val item = MediaItem(id = "item", title = "Title", ratings = listOf(douban, tmdb))
        assertEquals(RatingSources.TMDB, RatingRepository.primary(item, RatingSources.TMDB, now)?.source)
        assertEquals(RatingSources.DOUBAN, RatingRepository.primary(item, RatingSources.DOUBAN, now)?.source)
    }

    @Test
    fun expiredScoresAreHidden() {
        val expired = tmdb.copy(licenseExpiresAt = now - 1)
        val item = MediaItem(id = "item", title = "Title", ratings = listOf(expired))
        assertTrue(RatingRepository.display(item, now).isEmpty())
        assertNull(RatingRepository.primary(item, RatingSources.TMDB, now))
    }

    @Test
    fun homeProjectionCanHideDoubanWithoutTouchingTmdb() {
        val item = MediaItem(id = "item", title = "Title", ratings = listOf(douban, tmdb))
        assertEquals(listOf(tmdb), RatingRepository.display(item, now, includeDouban = false))
    }

    @Test
    fun legacyTmdbRatingIsMappedWhenNoStructuredEntryExists() {
        val item = MediaItem(id = "item", title = "Title", rating = "7.4", ratingSource = "TMDB")
        val display = RatingRepository.display(item, now)
        assertEquals(1, display.size)
        assertEquals(RatingSources.TMDB, display.single().source)
        assertEquals(7.4, display.single().score, 0.0)
    }

    @Test
    fun legacyDoubanWithoutThePublicGateIsNotShown() {
        val item = MediaItem(id = "item", title = "Title", rating = "8.7", ratingSource = "豆瓣")
        assertTrue(RatingRepository.display(item, now).isEmpty())
    }
}
