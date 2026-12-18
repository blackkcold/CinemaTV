package dev.cinematv.playback

import dev.cinematv.data.ConfirmedEpisodeMapping
import dev.cinematv.data.CrossSourceEpisodeMatch
import dev.cinematv.data.MediaDomainMapper
import dev.cinematv.data.MediaEndpointDisposition
import dev.cinematv.data.MediaEndpointProbe
import dev.cinematv.data.MediaItem
import dev.cinematv.data.PlaybackIdentityPolicy
import dev.cinematv.data.SourceResolutionException
import dev.cinematv.data.SourceResolutionPolicy
import dev.cinematv.data.WorkIdentityEvidence
import dev.cinematv.data.LibreTvRepository
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Internal candidate data. Media URLs never enter the public presentation DTO. */
data class ResolvedPlaybackAlternative(
    val item: MediaItem,
    val episodeIndex: Int,
    val match: CrossSourceEpisodeMatch,
    val probe: MediaEndpointProbe,
    val confirmedMapping: ConfirmedEpisodeMapping?
) {
    val versionId: String get() = MediaDomainMapper.versionId(item)
    val episodeKey: String get() = MediaDomainMapper.episodeId(item, episodeIndex)
    val episodeUrl: String get() = item.episodes[episodeIndex]
    val endpointAvailable: Boolean
        get() = probe.disposition in setOf(MediaEndpointDisposition.MEDIA_BYTES_AVAILABLE,
            MediaEndpointDisposition.HLS_PLAYLIST_AVAILABLE)
    val canAutoSwitchBeforeFirstFrame: Boolean
        get() = match.mayAutoSwitchBeforeFirstFrame && endpointAvailable
    val canAutoSwitchDuringPlayback: Boolean
        get() = match.mayAutoSwitchDuringPlayback && endpointAvailable
}

/** Same-work source whose episode mapping is unresolved; user must open details and choose. */
data class ResolvedPlaybackSourceCandidate(
    val item: MediaItem,
    val workEvidence: WorkIdentityEvidence
) {
    val versionId: String get() = MediaDomainMapper.versionId(item)
    val sourceKey: String get() = MediaDomainMapper.entryId(item)
}

data class PlaybackAlternativeResolution(
    val episodeChoices: List<ResolvedPlaybackAlternative>,
    val sourceCandidates: List<ResolvedPlaybackSourceCandidate>
)

class PlaybackAlternativeTimeoutException : IOException("备选片源查找超时")

/**
 * Performs one bounded, sequential, read-only lookup of up to two alternate VOD origins.
 * The caller still owns route/session checks and decides whether the result is shown or played.
 */
class PlaybackAlternativeResolver(private val repository: LibreTvRepository) {
    suspend fun resolve(
        current: MediaItem,
        episodeIndex: Int,
        excludedSourceUrls: Set<String> = emptySet(),
        onProgress: (attempt: Int, sourceName: String) -> Unit = { _, _ -> }
    ): PlaybackAlternativeResolution {
        require(current.source != null && episodeIndex in current.episodes.indices)
        return withTimeoutOrNull(TOTAL_BUDGET_MS) {
            resolveWithinBudget(current, episodeIndex, excludedSourceUrls, onProgress)
        } ?: throw PlaybackAlternativeTimeoutException()
    }

    private suspend fun resolveWithinBudget(
        current: MediaItem,
        episodeIndex: Int,
        excludedSourceUrls: Set<String>,
        onProgress: (attempt: Int, sourceName: String) -> Unit
    ): PlaybackAlternativeResolution {
        val connection = repository.connectionContext()
        val currentSourceUrl = requireNotNull(current.source).url
        val currentIdentity = withContext(Dispatchers.Default) { PlaybackIdentityPolicy.listingIndex(current) }
        val snapshot = repository.searchSnapshotForPlayback(current.title,
            excludedSourceUrls + currentSourceUrl, connection)
        currentCoroutineContext().ensureActive()
        if (!repository.isCurrentConnection(connection)) throw CancellationException("连接已更换")
        if (!snapshot.complete) throw SourceResolutionException("来源搜索尚未完成")
        if (snapshot.outcomes.any { !it.ok && SourceResolutionPolicy.accessDenied(it.error) }) {
            throw SourceResolutionException("来源访问受限，已停止自动查找")
        }

        val candidates = withContext(Dispatchers.Default) {
            snapshot.items.asSequence()
                .filter { item -> item.source?.let { it.enabled && it.url != currentSourceUrl && it.url !in excludedSourceUrls } == true }
                .filter { item -> PlaybackIdentityPolicy.workEvidence(current, item) in setOf(
                    WorkIdentityEvidence.TRUSTED_METADATA, WorkIdentityEvidence.STRICT_CATALOG_CANDIDATE
                ) }
                .distinctBy { it.source?.url }
                .take(MAX_ALTERNATIVE_SOURCES)
                .toList()
        }

        val resolved = ArrayList<ResolvedPlaybackAlternative>(candidates.size)
        val sourceCandidates = ArrayList<ResolvedPlaybackSourceCandidate>(candidates.size)
        for ((index, candidate) in candidates.withIndex()) {
            currentCoroutineContext().ensureActive()
            if (!repository.isCurrentConnection(connection)) throw CancellationException("连接已更换")
            val source = candidate.source ?: continue
            onProgress(index + 1, source.name)
            val detail = try {
                withTimeoutOrNull(CANDIDATE_DETAIL_TIMEOUT_MS) {
                    try {
                        repository.detailReadOnly(candidate)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: IOException) {
                        if (!SourceResolutionPolicy.mayTryAlternative(error)) throw error
                        null
                    } catch (_: IllegalArgumentException) {
                        null
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } ?: continue
            currentCoroutineContext().ensureActive()
            if (!repository.isCurrentConnection(connection)) throw CancellationException("连接已更换")
            if (detail.source?.url != source.url || MediaDomainMapper.versionId(detail) != MediaDomainMapper.versionId(candidate)) continue
            val (work, candidateIdentity) = withContext(Dispatchers.Default) {
                PlaybackIdentityPolicy.workEvidence(current, detail) to PlaybackIdentityPolicy.listingIndex(detail)
            }
            if (work !in setOf(WorkIdentityEvidence.TRUSTED_METADATA, WorkIdentityEvidence.STRICT_CATALOG_CANDIDATE)) continue
            sourceCandidates += ResolvedPlaybackSourceCandidate(detail, work)

            // A unique meaningful label or an explicit one-track movie candidate is required
            // before offering a row. Position alone never matches an episode.
            val episodeMatches = withContext(Dispatchers.Default) {
                detail.episodes.indices.take(MAX_EPISODES_PER_SOURCE).mapNotNull { targetIndex ->
                    val mapping = repository.confirmedPlaybackEpisodeMapping(
                        currentIdentity.episodeKey(episodeIndex), candidateIdentity.episodeKey(targetIndex))
                    val match = PlaybackIdentityPolicy.evaluateIndexed(
                        current, episodeIndex, detail, targetIndex, currentIdentity, candidateIdentity,
                        mapping, knownWorkEvidence = work)
                    if (match.episode == dev.cinematv.data.EpisodeIdentityEvidence.USER_CONFIRMED ||
                        PlaybackIdentityPolicy.canOfferForUserConfirmationIndexed(current, episodeIndex,
                            detail, targetIndex, currentIdentity, candidateIdentity, work)) {
                        targetIndex to (match to mapping)
                    } else null
                }.sortedWith(
                    compareByDescending<Pair<Int, Pair<dev.cinematv.data.CrossSourceEpisodeMatch, dev.cinematv.data.ConfirmedEpisodeMapping?>>> {
                        it.second.first.mayAutoSwitchBeforeFirstFrame
                    }.thenByDescending { repository.cachedMediaProbeAt(detail.episodes.getOrNull(it.first).orEmpty()) ?: Long.MIN_VALUE }
                )
                    .take(MAX_EPISODE_CHOICES_PER_SOURCE)
            }
            for ((targetIndex, pair) in episodeMatches) {
                val (match, mapping) = pair
                val endpoint = try {
                    withTimeoutOrNull(CANDIDATE_PROBE_TIMEOUT_MS) {
                        repository.probeMediaEndpoint(detail.episodes[targetIndex])
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: IOException) {
                    null
                } ?: continue
                currentCoroutineContext().ensureActive()
                resolved += ResolvedPlaybackAlternative(detail, targetIndex, match, endpoint, mapping)
            }
        }
        return PlaybackAlternativeResolution(
            episodeChoices = resolved.sortedWith(
                compareByDescending<ResolvedPlaybackAlternative> { it.canAutoSwitchBeforeFirstFrame }
                    .thenByDescending { repository.cachedMediaProbeAt(it.episodeUrl) ?: Long.MIN_VALUE }
            ),
            sourceCandidates = sourceCandidates.distinctBy { it.versionId }
        )
    }

    companion object {
        const val TOTAL_BUDGET_MS = 30_000L
        const val MAX_ALTERNATIVE_SOURCES = 2
        const val MAX_EPISODES_PER_SOURCE = 300
        /** Only a few explicitly matched episodes are byte-probed; long series stay bounded. */
        const val MAX_EPISODE_CHOICES_PER_SOURCE = 3
        const val CANDIDATE_DETAIL_TIMEOUT_MS = 6_000L
        const val CANDIDATE_PROBE_TIMEOUT_MS = 5_500L
    }
}
