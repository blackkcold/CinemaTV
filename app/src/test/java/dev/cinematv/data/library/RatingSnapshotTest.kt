package dev.cinematv.data.library

import dev.cinematv.data.MediaItem
import dev.cinematv.data.ratings.Rating
import dev.cinematv.data.ratings.RatingKinds
import dev.cinematv.data.ratings.RatingSources
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RatingSnapshotTest {
    private val tmdb = Rating(RatingSources.TMDB, RatingKinds.COMMUNITY, 8.1, 10, votes = 1200)
    private val douban = Rating(
        RatingSources.DOUBAN, RatingKinds.COMMUNITY, 8.7, 10,
        attribution = "豆瓣公开页面 · 个人使用", licenseExpiresAt = Long.MAX_VALUE,
    )

    private fun item(vararg ratings: Rating) =
        MediaItem(id = "item", title = "Title", ratings = ratings.toList())

    @Test
    fun codecRoundTripsSourceLabeledRatings() {
        val decoded = MediaItemCodec.decode(MediaItemCodec.encode(item(tmdb, douban)))
        assertEquals(listOf(tmdb, douban), decoded.ratings)
    }

    @Test
    fun legacySnapshotWithoutTheFieldDecodesToNoRatings() {
        val legacy = MediaItemCodec.json(item(tmdb))
        legacy.remove("ratings")
        assertEquals(emptyList<Rating>(), MediaItemCodec.decode(legacy.toString()).ratings)
    }

    @Test
    fun invalidEntriesAreDroppedInsteadOfGuessed() {
        val ratings = JSONArray()
            .put(JSONObject().put("source", "").put("kind", "community").put("score", 5.0).put("scale", 10))
            .put(JSONObject().put("source", "tmdb").put("kind", "community").put("score", 5.0).put("scale", 0))
            .put(JSONObject().put("source", "douban").put("kind", "community").put("score", 9.0).put("scale", 10))
        val json = JSONObject().put("id", "item").put("title", "Title").put("ratings", ratings)
        val decoded = MediaItemCodec.decode(json.toString())
        assertEquals(1, decoded.ratings.size)
        assertEquals(RatingSources.DOUBAN, decoded.ratings.single().source)
    }

    @Test
    fun mergeKeepsDoubanWhenFreshTmdbArrives() {
        val old = item(douban)
        val fresh = item(tmdb).copy(rating = "8.1", ratingSource = "TMDB")
        val merged = MediaSnapshotMerger.merge(old, fresh)
        val keys = merged.ratings.map { "${it.source}/${it.kind}" }.toSet()
        assertTrue(keys.contains("douban/community"))
        assertTrue(keys.contains("tmdb/community"))
    }

    @Test
    fun mergeReplacesTheSameSourceAndKind() {
        val old = item(tmdb)
        val fresh = item(tmdb.copy(score = 7.2, votes = 99))
        val merged = MediaSnapshotMerger.merge(old, fresh)
        assertEquals(1, merged.ratings.size)
        assertEquals(7.2, merged.ratings.single().score, 0.0)
        assertEquals(99, merged.ratings.single().votes)
    }

@Test
    fun mergeKeepsFreshSourceWhenOldListIsFullAndDropsExpiredEntries() {
        val expired = Rating("expired", RatingKinds.CRITIC, 9.0, 10, licenseExpiresAt = 50)
        val olds = (0 until 7).map {
            Rating("old$it", RatingKinds.CRITIC, 8.0, 10, licenseExpiresAt = Long.MAX_VALUE)
        } + expired
        val fresh = Rating("fresh", RatingKinds.CRITIC, 9.5, 10)
        val merged = MediaSnapshotMerger.merge(
            item(*olds.toTypedArray()),
            item(fresh),
            nowMs = 100L,
        )
        assertEquals(8, merged.ratings.size)
        assertTrue(merged.ratings.any { it.source == "fresh" })
        assertFalse("Expired old score must not consume a slot", merged.ratings.any { it.source == "expired" })
    }

    @Test
    fun mergeFreshAdditionsSurviveAFullListOfValidOldRatings() {
        val olds = (0 until 8).map {
            Rating("old$it", RatingKinds.CRITIC, 8.0, 10, licenseExpiresAt = Long.MAX_VALUE)
        }
        val fresh = Rating("fresh", RatingKinds.CRITIC, 9.5, 10)
        val merged = MediaSnapshotMerger.merge(
            item(*olds.toTypedArray()),
            item(fresh),
            nowMs = 100L,
        )
        assertEquals(8, merged.ratings.size)
        assertTrue(merged.ratings.any { it.source == "fresh" })
        assertTrue("Old entries fill only the remaining slots",
            merged.ratings.count { it.source.startsWith("old") } == 7)
    }
}
