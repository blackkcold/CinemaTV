package dev.cinematv.data.ratings

import dev.cinematv.data.MediaItem
import dev.cinematv.data.RatingPolicy

/**
 * A source that can turn already-known media metadata into structured ratings.
 *
 * BFF-provided ratings (TMDB now, OMDb/RT/IMDb/Metacritic later) arrive in
 * [MediaItem.ratings] and do not need an app-side provider. This interface is for sources whose
 * data already exists inside the app, such as the anonymous Douban public channel.
 */
interface RatingProvider {
    fun ratings(item: MediaItem, nowMs: Long): List<Rating>
}

/**
 * The only Douban source: the existing public-channel fields, with the existing licence/public
 * gate. It never fetches a Douban detail page and never invents a score.
 */
object DoubanPublicRatingProvider : RatingProvider {
    override fun ratings(item: MediaItem, nowMs: Long): List<Rating> {
        if (RatingPolicy.normalizeProvider(item.ratingSource) != RatingSources.DOUBAN) return emptyList()
        if (!RatingPolicy.hasDoubanMetadata(item, nowMs)) return emptyList()
        val score = RatingPolicy.score(item, nowMs) ?: return emptyList()
        return listOf(
            Rating(
                source = RatingSources.DOUBAN,
                kind = RatingKinds.COMMUNITY,
                score = score,
                scale = 10,
                attribution = if (item.ratingPublic) "豆瓣公开页面 · 个人使用" else "豆瓣",
                licenseExpiresAt = item.ratingLicenseExpiresAt,
            ),
        )
    }
}

/**
 * Merges structured ratings, in-app providers and the legacy single-rating fields into one
 * source-labelled display list. It never averages sources and never relabels a score.
 */
object RatingRepository {
    private val providers: List<RatingProvider> = listOf(DoubanPublicRatingProvider)

    fun display(
        item: MediaItem,
        nowMs: Long = System.currentTimeMillis(),
        includeDouban: Boolean = true,
    ): List<Rating> {
        val merged = LinkedHashMap<String, Rating>()
        // A structured BFF entry is authoritative for its source/kind.
        item.ratings.forEach { merged[key(it)] = it }
        providers.forEach { provider ->
            provider.ratings(item, nowMs).forEach { rating -> merged.putIfAbsent(key(rating), rating) }
        }
        legacy(item, nowMs)?.let { rating -> merged.putIfAbsent(key(rating), rating) }
        return merged.values
            .filter { it.isValid(nowMs) }
            .filter { includeDouban || RatingSources.normalize(it.source) != RatingSources.DOUBAN }
            .sortedWith(compareBy({ sourceOrder(it.source) }, { kindOrder(it.kind) }))
            .take(6)
    }

    fun primary(
        item: MediaItem,
        preferredSource: String = RatingSources.TMDB,
        nowMs: Long = System.currentTimeMillis(),
    ): Rating? {
        val visible = display(item, nowMs)
        return visible.firstOrNull {
            RatingSources.normalize(it.source) == RatingSources.normalize(preferredSource)
        } ?: visible.firstOrNull()
    }

    private fun legacy(item: MediaItem, nowMs: Long): Rating? {
        val source = RatingPolicy.normalizeProvider(item.ratingSource)
        if (source.isBlank() || source == "libretv") return null
        if (source == RatingSources.DOUBAN) return null // handled by the provider above
        val score = RatingPolicy.score(item, nowMs) ?: return null
        return Rating(
            source = source,
            kind = RatingKinds.COMMUNITY,
            score = score,
            scale = 10,
            attribution = item.ratingSource,
            licenseExpiresAt = item.ratingLicenseExpiresAt,
        )
    }

    private fun key(rating: Rating): String =
        RatingSources.normalize(rating.source) + "/" + rating.kind.trim().lowercase()

    private fun sourceOrder(source: String): Int = when (RatingSources.normalize(source)) {
        RatingSources.DOUBAN -> 0
        RatingSources.ROTTEN_TOMATOES -> 1
        RatingSources.IMDB -> 2
        RatingSources.METACRITIC -> 3
        RatingSources.TMDB -> 4
        else -> 5
    }

    private fun kindOrder(kind: String): Int = when (kind.trim().lowercase()) {
        RatingKinds.CRITIC -> 0
        RatingKinds.AUDIENCE -> 1
        else -> 2
    }
}
