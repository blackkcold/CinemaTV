package dev.cinematv.data

import dev.cinematv.data.ratings.Rating
import dev.cinematv.data.ratings.RatingKinds
import dev.cinematv.data.ratings.RatingSources
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaItemHomeProjectionTest {
    private val douban = Rating(RatingSources.DOUBAN, RatingKinds.COMMUNITY, 8.7, 10, licenseExpiresAt = Long.MAX_VALUE)
    private val tmdb = Rating(RatingSources.TMDB, RatingKinds.COMMUNITY, 8.1, 10)

    @Test
    fun homeRemovesDoubanRatingsButKeepsOtherSources() {
        val item = MediaItem(
            id = "item", title = "Title", rating = "8.7", ratingSource = "豆瓣", ratingPublic = true,
            ratings = listOf(douban, tmdb),
        )
        val projected = item.withoutDoubanHomeBadges()
        assertEquals(listOf(tmdb), projected.ratings)
        assertEquals("", projected.rating)
        assertEquals("", projected.ratingSource)
    }

    @Test
    fun homeLeavesANeutralItemUntouched() {
        val item = MediaItem(id = "item", title = "Title", ratings = listOf(tmdb))
        assertEquals(item, item.withoutDoubanHomeBadges())
    }
}
