package dev.cinematv.data

/** Keep user-owned library records, while removing licensed metadata after its expiry. */
fun MediaItem.usableMetadata(now: Long = System.currentTimeMillis()): MediaItem? {
    val validRatings = ratings.filter { it.isValid(now) }
    if (catalogLicenseExpiresAt == 0L || catalogLicenseExpiresAt > now) {
        // Earlier clients labeled upstream scores with the transport name. Do not
        // resurrect those unverified values from history, favorites or detail.
        return if (RatingPolicy.provider(this) == "libretv") copy(
            rating = "", ratingSource = "", doubanTopRank = null, ratingLicenseExpiresAt = 0, ratingPublic = false,
            ratings = validRatings
        ) else if (validRatings.size == ratings.size) this else copy(ratings = validRatings)
    }
    if (source == null) return null
    return copy(poster = "", backdrop = "", description = "", rating = "", ratingSource = "",
        aliases = emptyList(), actors = emptyList(), doubanTopRank = null, metadataIds = emptyMap(),
        ratingLicenseExpiresAt = 0, ratingPublic = false, catalogProvider = "", catalogAttribution = "",
        catalogLicenseExpiresAt = 0, ratings = emptyList())
}
