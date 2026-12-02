package dev.cinematv.data.ratings

import java.util.Locale

/**
 * One source-labeled score. Scores from different sources are never averaged, re-labelled or
 * merged into one number: a Tomatometer, a Douban community score and a TMDB vote average are
 * different measurements with different scales and different terms of use.
 */
data class Rating(
    val source: String,
    val kind: String,
    val score: Double,
    val scale: Int,
    val votes: Int? = null,
    val attribution: String = "",
    /** The provider's public title page, never a stream URL. */
    val url: String = "",
    /** 0 means no expiry was supplied; a public-page score may still be valid. */
    val licenseExpiresAt: Long = 0L,
    val fetchedAt: Long = 0L,
) {
    val normalized: Double?
        get() = if (scale in 1..100 && score.isFinite() && score in 0.0..scale.toDouble()) {
            (score / scale).coerceIn(0.0, 1.0)
        } else null

    fun isValid(nowMs: Long = System.currentTimeMillis()): Boolean =
        source.isNotBlank() && kind.isNotBlank() && normalized != null &&
            (licenseExpiresAt <= 0L || licenseExpiresAt > nowMs)
}

object RatingSources {
    const val DOUBAN = "douban"
    const val TMDB = "tmdb"
    const val IMDB = "imdb"
    const val ROTTEN_TOMATOES = "rottentomatoes"
    const val METACRITIC = "metacritic"

    fun normalize(value: String): String = when (value.trim().lowercase(Locale.ROOT)) {
        "豆瓣" -> DOUBAN
        "themoviedb", "the movie database" -> TMDB
        "rt", "rotten tomatoes", "rotten_tomatoes" -> ROTTEN_TOMATOES
        "imdb" -> IMDB
        "metacritic" -> METACRITIC
        else -> value.trim().lowercase(Locale.ROOT)
    }

    /** Display labels follow the wording the product already uses in Chinese. */
    fun label(source: String): String = when (normalize(source)) {
        DOUBAN -> "豆瓣"
        TMDB -> "TMDB"
        IMDB -> "IMDb"
        ROTTEN_TOMATOES -> "烂番茄"
        METACRITIC -> "Metacritic"
        else -> source.trim().ifBlank { "来源" }
    }
}

object RatingKinds {
    const val CRITIC = "critic"
    const val AUDIENCE = "audience"
    const val COMMUNITY = "community"

    fun label(kind: String): String = when (kind.trim().lowercase(Locale.ROOT)) {
        CRITIC -> "影评人"
        AUDIENCE -> "观众"
        COMMUNITY -> ""
        else -> ""
    }
}
