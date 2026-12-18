package dev.cinematv.data.library

import dev.cinematv.data.MediaDomainMapper
import dev.cinematv.data.MediaItem
import java.net.URI

/**
 * Same-listing checkpoint reconciliation for provider playlists whose signed URLs rotate.
 *
 * The pure episode identity contract in [MediaDomainMapper] is deliberately unchanged: a
 * query-specific URL is not treated as stable across sources. This reconciler only runs inside
 * one library source listing (same entry/source/season, known media type) and never guesses an
 * identity for multi-episode URL-only playlists whose paths all changed.
 */
internal object EpisodeCheckpointReconciler {
    data class Pairing(val oldIndex: Int, val newIndex: Int)

    fun pair(previous: MediaItem, current: MediaItem): Map<Int, Int> {
        if (!sameListing(previous, current)) return emptyMap()
        if (previous.episodes.isEmpty() || current.episodes.isEmpty()) return emptyMap()
        val result = LinkedHashMap<Int, Int>()
        val usedNew = mutableSetOf<Int>()

        // L1: authoritative identity equality (provider id, unique meaningful name, unchanged URL).
        for (oldIndex in previous.episodes.indices) {
            val oldIdentity = MediaDomainMapper.episodeIdentity(previous, oldIndex) ?: continue
            val oldId = MediaDomainMapper.episodeId(previous, oldIndex)
            val matches = current.episodes.indices.filter { newIndex ->
                newIndex !in usedNew &&
                    MediaDomainMapper.episodeIdentity(current, newIndex) != null &&
                    MediaDomainMapper.episodeId(current, newIndex) == oldId
            }
            if (matches.size == 1) {
                result[oldIndex] = matches.single()
                usedNew += matches.single()
            }
            // A duplicate old identity cannot prove which episode it is; leave it quarantined.
            // (MediaDomainMapper.episodeIdentity already returns null for duplicates.)
            @Suppress("UNUSED_VARIABLE")
            val ignored = oldIdentity
        }

        // L2: exact-url identities with the same scheme/host/port/path, ignoring rotating query/fragment.
        val oldLocators = LinkedHashMap<String, MutableList<Int>>()
        val newLocators = LinkedHashMap<String, MutableList<Int>>()
        for (oldIndex in previous.episodes.indices) {
            if (oldIndex in result) continue
            val identity = MediaDomainMapper.episodeIdentity(previous, oldIndex) ?: continue
            val locator = locator(previous.episodes[oldIndex]) ?: continue
            if (identity.startsWith("exact-url:")) oldLocators.getOrPut(locator) { mutableListOf() }.add(oldIndex)
        }
        for (newIndex in current.episodes.indices) {
            if (newIndex in usedNew) continue
            val identity = MediaDomainMapper.episodeIdentity(current, newIndex) ?: continue
            val locator = locator(current.episodes[newIndex]) ?: continue
            if (identity.startsWith("exact-url:")) newLocators.getOrPut(locator) { mutableListOf() }.add(newIndex)
        }
        for ((locator, oldIndexes) in oldLocators) {
            if (oldIndexes.size != 1) continue
            val newIndexes = newLocators[locator] ?: continue
            if (newIndexes.size != 1) continue
            val oldIndex = oldIndexes.single()
            val newIndex = newIndexes.single()
            if (newIndex in usedNew) continue
            result[oldIndex] = newIndex
            usedNew += newIndex
        }

        // L3: a single-episode listing (movie/one-off) may rotate the entire path.
        if (result.isEmpty() && previous.episodes.size == 1 && current.episodes.size == 1 &&
            MediaDomainMapper.episodeIdentity(previous, 0)?.startsWith("exact-url:") == true &&
            MediaDomainMapper.episodeIdentity(current, 0)?.startsWith("exact-url:") == true) {
            result[0] = 0
        }
        return result
    }

    private fun sameListing(previous: MediaItem, current: MediaItem): Boolean =
        MediaDomainMapper.entryId(previous) == MediaDomainMapper.entryId(current) &&
            previous.source?.url != null && previous.source.url == current.source?.url &&
            previous.seasonNumber == current.seasonNumber &&
            previous.isTv == current.isTv &&
            previous.mediaTypeKnown && current.mediaTypeKnown

    /**
     * Canonical URL path locator: scheme, host, effective port and normalized path only.
     * Query and fragment are intentionally dropped because they carry rotating signatures.
     */
    private fun locator(raw: String): String? = runCatching {
        val uri = URI(raw.trim()).normalize()
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        val host = uri.host?.lowercase()?.takeIf { it.isNotBlank() } ?: return null
        val port = when {
            uri.port > 0 -> uri.port
            scheme == "https" -> 443
            else -> 80
        }
        val path = (uri.rawPath ?: "").trimEnd('/')
        "$scheme://$host:$port$path"
    }.getOrNull()
}
