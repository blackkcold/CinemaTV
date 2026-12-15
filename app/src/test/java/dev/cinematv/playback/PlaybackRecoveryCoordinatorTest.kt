package dev.cinematv.playback

import dev.cinematv.data.ConfirmedEpisodeMapping
import dev.cinematv.data.EpisodeIdentityEvidence
import dev.cinematv.data.MediaEndpointDisposition
import dev.cinematv.data.MediaEndpointProbe
import dev.cinematv.data.MediaItem
import dev.cinematv.data.PlaybackIdentityPolicy
import dev.cinematv.data.TvSource
import dev.cinematv.data.WorkIdentityEvidence
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class PlaybackRecoveryCoordinatorTest {
    @Test fun autoSwitchUsesTrustedEpisodeBeforeFirstFrameAndPreservesPauseIntent() = runBlocking {
        val (current, candidate, match) = pair()
        val guard = PlaybackSessionGuard()
        val session = guard.start(current, current.episodes.single())
        session.recordPlayIntent(playWhenReady = false, outputSuppressed = false)
        val coordinator = coordinator(guard, alternative(candidate, match))
        var checkpointWrites = 0

        val result = coordinator.recover(session, PlaybackFailureKind.TRANSIENT_NETWORK,
            SmartPlaybackPreference.AUTO, 0L, 20_000L,
            isStillOwner = { guard.isCurrent(session) },
            persistCheckpoint = { _, _, _ -> checkpointWrites++ },
            onProgress = { _, _, _ -> })

        assertTrue(result is PlaybackRecoveryResult.Switched)
        val switched = result as PlaybackRecoveryResult.Switched
        assertEquals(candidate.source?.url, switched.replacement.item?.source?.url)
        assertFalse("An explicitly paused player must remain paused", switched.replacement.autoPlay)
        assertFalse(switched.replacement.resumePositionLocked)
        assertEquals("A first-frame-less session must not replace history", 0, checkpointWrites)
    }

    @Test fun askPreferenceOffersVerifiedChoicesWithoutSwitching() = runBlocking {
        val (current, candidate, match) = pair()
        val guard = PlaybackSessionGuard()
        val session = guard.start(current, current.episodes.single())

        val result = coordinator(guard, alternative(candidate, match)).recover(session,
            PlaybackFailureKind.TRANSIENT_NETWORK, SmartPlaybackPreference.ASK, 0L, 20_000L,
            isStillOwner = { guard.isCurrent(session) }, persistCheckpoint = { _, _, _ -> },
            onProgress = { _, _, _ -> })

        assertTrue(result is PlaybackRecoveryResult.Choices)
        assertTrue("ASK must not silently replace the current source", guard.isCurrent(session))
        assertEquals(EpisodeIdentityEvidence.TRUSTED_LABEL,
            (result as PlaybackRecoveryResult.Choices).alternatives.single().match.episode)
    }

    @Test fun explicitlyChosenSourceTurnsAutoRecoveryIntoAskForThatSession() = runBlocking {
        val (current, candidate, match) = pair()
        val guard = PlaybackSessionGuard()
        val initial = guard.start(current, current.episodes.single())
        val chosen = requireNotNull(guard.switchSource(initial, current,
            "https://source-a.invalid/user-selected.mp4", sourceSelectionLocked = true))
        val result = coordinator(guard, alternative(candidate, match)).recover(chosen,
            PlaybackFailureKind.TRANSIENT_NETWORK, SmartPlaybackPreference.AUTO, 0L, 20_000L,
            isStillOwner = { guard.isCurrent(chosen) }, persistCheckpoint = { _, _, _ -> },
            onProgress = { _, _, _ -> })

        assertTrue("A user-selected origin must not be silently replaced later", result is PlaybackRecoveryResult.Choices)
        assertTrue(guard.isCurrent(chosen))
    }

    @Test fun lockedResumeOffsetNeverCrossesSourcesWithoutTimelineConfirmation() = runBlocking {
        val (current, candidate, match) = pair()
        val guard = PlaybackSessionGuard()
        val session = guard.start(current, current.episodes.single(), initialPositionMs = 47_000L)
        var checkpointWrites = 0

        val result = coordinator(guard, alternative(candidate, match)).recover(session,
            PlaybackFailureKind.TRANSIENT_NETWORK, SmartPlaybackPreference.AUTO, 1_000L, 90_000L,
            isStillOwner = { guard.isCurrent(session) },
            persistCheckpoint = { _, _, _ -> checkpointWrites++ }, onProgress = { _, _, _ -> })

        assertTrue(result is PlaybackRecoveryResult.Choices)
        assertTrue(session.resumePositionLocked)
        assertEquals(47_000L, session.initialPositionMs)
        assertEquals(0, checkpointWrites)
        assertTrue(guard.isCurrent(session))
    }

    @Test fun explicitTimelineMappingResumesSavedOffsetAndWritesOnlyAfterAFrame() = runBlocking {
        val (current, candidate, _) = pair()
        val currentKey = requireNotNull(PlaybackIdentityPolicy.persistentEpisodeKey(current, 0))
        val candidateKey = requireNotNull(PlaybackIdentityPolicy.persistentEpisodeKey(candidate, 0))
        val mapping = ConfirmedEpisodeMapping(currentKey, candidateKey, sameTimelineConfirmed = true,
            confirmedAtEpochMs = 1L)
        val match = PlaybackIdentityPolicy.evaluate(current, 0, candidate, 0, mapping)
        assertEquals(EpisodeIdentityEvidence.USER_CONFIRMED, match.episode)
        val guard = PlaybackSessionGuard()
        val session = guard.start(current, current.episodes.single(), initialPositionMs = 47_000L)
        session.markRenderedFirstFrame()
        var writtenPosition = -1L

        val result = coordinator(guard, alternative(candidate, match, mapping)).recover(session,
            PlaybackFailureKind.TRANSIENT_NETWORK, SmartPlaybackPreference.AUTO, 61_000L, 90_000L,
            isStillOwner = { guard.isCurrent(session) },
            persistCheckpoint = { _, position, _ -> writtenPosition = position },
            onProgress = { _, _, _ -> })

        assertTrue(result is PlaybackRecoveryResult.Switched)
        val switched = result as PlaybackRecoveryResult.Switched
        assertEquals(61_000L, switched.positionMs)
        assertEquals(61_000L, switched.replacement.initialPositionMs)
        assertTrue(switched.replacement.resumePositionLocked)
        assertEquals("Only an already rendered session may write its checkpoint", 61_000L, writtenPosition)
    }

    private fun coordinator(
        guard: PlaybackSessionGuard,
        alternative: ResolvedPlaybackAlternative
    ) = PlaybackRecoveryCoordinator(
        sessions = guard,
        refreshCurrent = { throw IOException("synthetic current source unavailable") },
        probe = { MediaEndpointProbe(MediaEndpointDisposition.UNKNOWN, "synthetic") },
        resolveAlternatives = { _, _, _, _ -> PlaybackAlternativeResolution(listOf(alternative), emptyList()) }
    )

    private fun alternative(
        item: MediaItem,
        match: dev.cinematv.data.CrossSourceEpisodeMatch,
        mapping: ConfirmedEpisodeMapping? = null
    ) = ResolvedPlaybackAlternative(item, 0, match,
        MediaEndpointProbe(MediaEndpointDisposition.MEDIA_BYTES_AVAILABLE, "synthetic media bytes"), mapping)

    private fun pair(): Triple<MediaItem, MediaItem, dev.cinematv.data.CrossSourceEpisodeMatch> {
        val identity = mapOf("tmdb" to "synthetic-work-42")
        val current = item("listing-a", "source-a", "media-a", identity)
        val candidate = item("listing-b", "source-b", "media-b", identity)
        val match = PlaybackIdentityPolicy.evaluate(current, 0, candidate, 0)
        assertEquals(WorkIdentityEvidence.TRUSTED_METADATA, match.work)
        assertEquals(EpisodeIdentityEvidence.TRUSTED_LABEL, match.episode)
        return Triple(current, candidate, match)
    }

    private fun item(id: String, sourceKey: String, mediaName: String, metadataIds: Map<String, String>) =
        MediaItem(id = id, title = "Synthetic series", year = "2026", isTv = true,
            source = TvSource(sourceKey, sourceKey, "https://$sourceKey.invalid/provider"),
            episodes = listOf("https://media.invalid/$mediaName.mp4"),
            episodeNames = listOf("Pilot"), episodeIds = listOf("local-episode-$sourceKey"),
            seasonNumber = 1, metadataIds = metadataIds)
}
