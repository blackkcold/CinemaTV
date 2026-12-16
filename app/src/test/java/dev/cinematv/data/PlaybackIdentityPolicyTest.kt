package dev.cinematv.data

import org.junit.Assert.*
import org.junit.Test

class PlaybackIdentityPolicyTest {
    private fun episodeItem(
        source: String,
        title: String = "深海来信",
        year: String = "2024",
        actors: List<String> = listOf("甲乙"),
        ids: Map<String, String> = mapOf("tmdb" to "42"),
        names: List<String> = listOf("潮声之后"),
        episodeIds: List<String> = listOf("provider-$source"),
        season: Int? = 1,
        isTv: Boolean = true,
        known: Boolean = true,
        urls: List<String> = listOf("https://media.example/$source/1.m3u8")
) = MediaItem(
        id = "listing-$source", title = title, year = year, actors = actors,
        metadataIds = ids, source = TvSource(source, source, "https://source.example/$source"),
        episodes = urls, episodeNames = names, episodeIds = episodeIds,
        seasonNumber = season, isTv = isTv, mediaTypeKnown = known
    )

    @Test fun trustedWorkAndUniqueSameSeasonEpisodeLabelMaySwitchBeforeFirstFrameOnly() {
        val current = episodeItem("a")
        val alternate = episodeItem("b")
        val match = PlaybackIdentityPolicy.evaluate(current, 0, alternate, 0)

        assertEquals(WorkIdentityEvidence.TRUSTED_METADATA, match.work)
        assertEquals(EpisodeIdentityEvidence.TRUSTED_LABEL, match.episode)
        assertTrue(match.mayAutoSwitchBeforeFirstFrame)
        assertFalse("Names do not prove a common in-progress time axis", match.mayAutoSwitchDuringPlayback)
        assertNotEquals("Episode IDs are source-local", match.sourceEpisodeKey, match.candidateEpisodeKey)
    }

    @Test fun exactCatalogTitleYearTypeAndPeopleAreOnlyAReviewCandidate() {
        val current = episodeItem("a", ids = emptyMap())
        val alternate = episodeItem("b", ids = emptyMap())
        val match = PlaybackIdentityPolicy.evaluate(current, 0, alternate, 0)

        assertEquals(WorkIdentityEvidence.STRICT_CATALOG_CANDIDATE, match.work)
        assertEquals(EpisodeIdentityEvidence.CANDIDATE_ONLY, match.episode)
        assertFalse(match.mayAutoSwitchBeforeFirstFrame)
    }

    @Test fun allCommonTrustedNamespacesAreCheckedBeforeAcceptingIdentity() {
        val current = episodeItem("a", ids = mapOf("tmdb" to "42", "imdb" to "tt111"))
        val alternate = episodeItem("b", ids = mapOf("tmdb" to "42", "imdb" to "tt999"))
        val match = PlaybackIdentityPolicy.evaluate(current, 0, alternate, 0)

        assertEquals(WorkIdentityEvidence.CONFLICT, match.work)
        assertEquals(EpisodeIdentityEvidence.CONFLICT, match.episode)
        assertFalse(match.mayAutoSwitchBeforeFirstFrame)
    }

    @Test fun differentTrustedNamespacesWithoutOverlapAreNotDeclaredAConflict() {
        val current = episodeItem("a", ids = mapOf("tmdb" to "42"))
        val alternate = episodeItem("b", ids = mapOf("imdb" to "tt111"))
        val match = PlaybackIdentityPolicy.evaluate(current, 0, alternate, 0)
        assertEquals(WorkIdentityEvidence.STRICT_CATALOG_CANDIDATE, match.work)
        assertFalse(match.mayAutoSwitchBeforeFirstFrame)
    }

    @Test fun yearTypeAndSeasonConflictsNeverBecomeAutoMatches() {
        val current = episodeItem("a")
        for (alternate in listOf(
            episodeItem("b", year = "2023"),
            episodeItem("b", isTv = false, season = null, urls = listOf("https://media.example/b.mp4")),
            episodeItem("b", season = 2)
        )) {
            val match = PlaybackIdentityPolicy.evaluate(current, 0, alternate, 0)
            assertEquals(WorkIdentityEvidence.CONFLICT, match.work)
            assertFalse(match.mayAutoSwitchBeforeFirstFrame)
        }
    }

    @Test fun duplicateNormalizedAndGenericEpisodeLabelsCannotAuthorizeAutomaticSwitch() {
        val current = episodeItem("a", names = listOf("EP.01", " EP 01 "), episodeIds = listOf("a1", "a2"))
        val duplicate = episodeItem("b", names = listOf("EP.01"), episodeIds = listOf("b1"))
        val generic = episodeItem("c", names = listOf("第 1 集"), episodeIds = listOf("c1"))
        assertFalse(PlaybackIdentityPolicy.evaluate(current, 0, duplicate, 0).mayAutoSwitchBeforeFirstFrame)
        assertFalse(PlaybackIdentityPolicy.evaluate(episodeItem("a", names = listOf("预告")), 0,
            episodeItem("c", names = listOf("预告片")), 0).mayAutoSwitchBeforeFirstFrame)
        assertFalse(PlaybackIdentityPolicy.evaluate(episodeItem("a", names = listOf("上集")), 0,
            episodeItem("c", names = listOf("上集")), 0).mayAutoSwitchBeforeFirstFrame)
        assertFalse(PlaybackIdentityPolicy.evaluate(episodeItem("a", names = listOf("下集")), 0,
            episodeItem("c", names = listOf("下集")), 0).mayAutoSwitchBeforeFirstFrame)
        assertFalse(PlaybackIdentityPolicy.evaluate(episodeItem("a", names = listOf("预告")), 0,
            episodeItem("c", names = listOf("预告")), 0).mayAutoSwitchBeforeFirstFrame)
        assertFalse(PlaybackIdentityPolicy.evaluate(episodeItem("a", names = listOf("EP.01")), 0,
            episodeItem("c", names = listOf("EP 01")), 0).mayAutoSwitchBeforeFirstFrame)
    }

    @Test fun userConfirmedSourcePairAllowsPreFrameSwitchAndTimelineFlagControlsMidstream() {
        val current = episodeItem("a", names = listOf("潮声之后"))
        val alternate = episodeItem("b", names = listOf("另一种片源标签"))
        val keyA = requireNotNull(PlaybackIdentityPolicy.persistentEpisodeKey(current, 0))
        val keyB = requireNotNull(PlaybackIdentityPolicy.persistentEpisodeKey(alternate, 0))
        val preFrameOnly = ConfirmedEpisodeMapping(keyA, keyB, sameTimelineConfirmed = false, confirmedAtEpochMs = 1)
        val match = PlaybackIdentityPolicy.evaluate(current, 0, alternate, 0, preFrameOnly)
        assertTrue(match.mayAutoSwitchBeforeFirstFrame)
        assertFalse(match.mayAutoSwitchDuringPlayback)

        val aligned = preFrameOnly.copy(sameTimelineConfirmed = true)
        assertTrue(PlaybackIdentityPolicy.evaluate(current, 0, alternate, 0, aligned).mayAutoSwitchDuringPlayback)
        assertFalse(PlaybackIdentityPolicy.evaluate(current, 0, alternate, 0, aligned.copy(firstEpisodeKey = "stale"))
            .mayAutoSwitchBeforeFirstFrame)
    }

    @Test fun confirmedMappingExpiresWhenEitherOrderedEpisodeListingChanges() {
        val original = episodeItem("a", ids = emptyMap(), names = listOf("潮声之后", "远岸灯火"),
            episodeIds = listOf("source-a-ep1", "source-a-ep2"),
            urls = listOf("https://media.example/a/1.m3u8", "https://media.example/a/2.m3u8"))
        val alternate = episodeItem("b", ids = emptyMap(), names = listOf("潮声之后", "远岸灯火"),
            episodeIds = listOf("source-b-ep1", "source-b-ep2"),
            urls = listOf("https://media.example/b/1.m3u8", "https://media.example/b/2.m3u8"))
        val mapping = ConfirmedEpisodeMapping(
            requireNotNull(PlaybackIdentityPolicy.persistentEpisodeKey(original, 0)),
            requireNotNull(PlaybackIdentityPolicy.persistentEpisodeKey(alternate, 0)),
            sameTimelineConfirmed = true,
            confirmedAtEpochMs = 1,
        )
        val reordered = alternate.copy(
            episodeNames = listOf("远岸灯火", "潮声之后"),
            episodeIds = listOf("source-b-ep2", "source-b-ep1"),
            episodes = listOf("https://media.example/b/2.m3u8", "https://media.example/b/1.m3u8"),
        )
        val appended = alternate.copy(
            episodeNames = alternate.episodeNames + "新集",
            episodeIds = alternate.episodeIds + "source-b-ep3",
            episodes = alternate.episodes + "https://media.example/b/3.m3u8",
        )
        val changedWork = alternate.copy(title = "另一部作品", year = "2025")
        for (changed in listOf(reordered, appended, changedWork)) {
            val match = PlaybackIdentityPolicy.evaluate(original, 0, changed, 0, mapping)
            assertNotEquals("An old pair must not remain a confirmed episode match",
                EpisodeIdentityEvidence.USER_CONFIRMED, match.episode)
            assertFalse("A changed listing or work must require a fresh decision", match.mayAutoSwitchBeforeFirstFrame)
            assertFalse("An old pair must not authorize timeline continuation", match.mayAutoSwitchDuringPlayback)
            assertNotEquals(mapping.secondEpisodeKey,
                PlaybackIdentityPolicy.persistentEpisodeKey(changed, 0))
        }

        val trustedOriginal = original.copy(metadataIds = mapOf("tmdb" to "42"))
        val trusted = alternate.copy(metadataIds = mapOf("tmdb" to "42"))
        val trustedMapping = ConfirmedEpisodeMapping(
            requireNotNull(PlaybackIdentityPolicy.persistentEpisodeKey(trustedOriginal, 0)),
            requireNotNull(PlaybackIdentityPolicy.persistentEpisodeKey(trusted, 0)),
            sameTimelineConfirmed = true,
            confirmedAtEpochMs = 1,
        )
        val trustedAfterAppend = trusted.copy(
            episodeNames = trusted.episodeNames + "新集",
            episodeIds = trusted.episodeIds + "source-b-ep3",
            episodes = trusted.episodes + "https://media.example/b/3.m3u8",
        )
        val trustedMatch = PlaybackIdentityPolicy.evaluate(trustedOriginal, 0, trustedAfterAppend, 0, trustedMapping)
        assertEquals("The old explicit mapping must be invalidated even when work metadata remains trusted",
            EpisodeIdentityEvidence.TRUSTED_LABEL, trustedMatch.episode)
        assertTrue(trustedMatch.mayAutoSwitchBeforeFirstFrame)
        assertFalse(trustedMatch.mayAutoSwitchDuringPlayback)
    }

    @Test fun unknownTypeAndEpisodePositionNeverCreateAnEpisodeKey() {
        val unknownMovie = episodeItem("a", isTv = false, known = false, season = null,
            names = listOf("正片"), urls = listOf("https://media.example/a.mp4"))
        assertNull(PlaybackIdentityPolicy.persistentEpisodeKey(unknownMovie, 0))
        assertNull(PlaybackIdentityPolicy.persistentEpisodeKey(episodeItem("a"), 4))
        assertNull(PlaybackIdentityPolicy.persistentEpisodeKey(episodeItem("a", season = null), 0))
    }
}
