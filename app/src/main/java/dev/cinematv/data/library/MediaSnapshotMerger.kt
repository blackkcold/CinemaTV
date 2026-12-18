package dev.cinematv.data.library

import dev.cinematv.data.MediaItem
import dev.cinematv.data.ratings.Rating
import dev.cinematv.data.ratings.RatingSources

/** Pure snapshot merge policy; provenance and licensed content travel as one bundle. */
internal object MediaSnapshotMerger {
    fun merge(old: MediaItem, fresh: MediaItem, nowMs: Long = System.currentTimeMillis()): MediaItem {
        // A new catalog record replaces its metadata bundle atomically. Otherwise old licensed
        // artwork/actors could survive while being relabelled with a new unlicensed provider.
        val hasCatalogUpdate = fresh.catalogProvider.isNotBlank() || fresh.catalogAttribution.isNotBlank() ||
            fresh.catalogLicenseExpiresAt > 0
        val hasRatingUpdate = hasCatalogUpdate || fresh.rating.isNotBlank() || fresh.ratingSource.isNotBlank() ||
            fresh.doubanTopRank != null || fresh.ratingLicenseExpiresAt > 0
        fun text(current: String, previous: String) = if (hasCatalogUpdate) current else current.ifBlank { previous }
        fun values(current: List<String>, previous: List<String>) =
            if (hasCatalogUpdate) current else current.ifEmpty { previous }
        fun mergeRatings(previous: List<Rating>, current: List<Rating>): List<Rating> {
            // Fresh scores take priority and fresh-only sources get a slot before old sources
            // fill remaining positions. Expired entries are dropped instead of consuming slots.
            val merged = LinkedHashMap<String, Rating>()
            current.forEach { merged[key(it)] = it }
            previous.forEach { merged.putIfAbsent(key(it), it) }
            return merged.values.filter { it.isValid(nowMs) }.take(8)
        }
        val hasPlaylist = fresh.playlistKnown || fresh.episodes.isNotEmpty()
        return fresh.copy(
            title = text(fresh.title, old.title).ifBlank { fresh.id },
            poster = text(fresh.poster, old.poster), backdrop = text(fresh.backdrop, old.backdrop),
            year = text(fresh.year, old.year), category = text(fresh.category, old.category),
            description = text(fresh.description, old.description),
            rating = if (hasRatingUpdate) fresh.rating else old.rating,
            ratingSource = if (hasRatingUpdate) fresh.ratingSource else old.ratingSource,
            ratingLicenseExpiresAt = if (hasRatingUpdate) fresh.ratingLicenseExpiresAt else old.ratingLicenseExpiresAt,
            ratingPublic = if (hasRatingUpdate) fresh.ratingPublic else old.ratingPublic,
            doubanTopRank = if (hasRatingUpdate) fresh.doubanTopRank else old.doubanTopRank,
            catalogProvider = if (hasCatalogUpdate) fresh.catalogProvider else old.catalogProvider,
            catalogAttribution = if (hasCatalogUpdate) fresh.catalogAttribution else old.catalogAttribution,
            catalogLicenseExpiresAt = if (hasCatalogUpdate) fresh.catalogLicenseExpiresAt else old.catalogLicenseExpiresAt,
            // Playlist and aligned identity arrays must travel atomically. Old names at new
            // positions would silently assign a checkpoint to the wrong episode.
            episodes = if (hasPlaylist) fresh.episodes else old.episodes,
            playlistKnown = hasPlaylist || old.playlistKnown,
            episodeNames = if (hasPlaylist) fresh.episodeNames else old.episodeNames,
            episodeIds = if (hasPlaylist) fresh.episodeIds else old.episodeIds,
            aliases = values(fresh.aliases, old.aliases), actors = values(fresh.actors, old.actors),
            metadataIds = if (hasCatalogUpdate) fresh.metadataIds else old.metadataIds + fresh.metadataIds,
            seasonNumber = if (hasPlaylist) fresh.seasonNumber else fresh.seasonNumber ?: old.seasonNumber,
            mediaTypeKnown = fresh.mediaTypeKnown || old.mediaTypeKnown,
            isTv = if (fresh.mediaTypeKnown) fresh.isTv else old.isTv,
            sourceCount = maxOf(old.sourceCount, fresh.sourceCount),
            ratings = mergeRatings(old.ratings, fresh.ratings)
        )
    }

    private fun key(rating: Rating): String =
        RatingSources.normalize(rating.source) + "/" + rating.kind.trim().lowercase()
}
