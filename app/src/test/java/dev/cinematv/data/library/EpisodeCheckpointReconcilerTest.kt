package dev.cinematv.data.library

import dev.cinematv.data.MediaDomainMapper
import dev.cinematv.data.MediaItem
import dev.cinematv.data.TvSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeCheckpointReconcilerTest {
    private val source = TvSource("s", "Source", "https://source.test")
    private val movie = MediaItem("m1", "Movie", source = source,
        episodes = listOf("https://cdn.test/play?token=old"))

    @Test fun singleEpisodeMoviePairsAcrossSignedQueryAndPathRotation() {
        val rotated = movie.copy(episodes = listOf("https://cdn.test/play?token=new"))
        assertEquals(mapOf(0 to 0), EpisodeCheckpointReconciler.pair(movie, rotated))
        val path = movie.copy(episodes = listOf("https://cdn.test/v2/play?token=new"))
        assertEquals(mapOf(0 to 0), EpisodeCheckpointReconciler.pair(movie, path))
    }

    @Test fun queryRotationKeepsPathLocatorMappingButIgnoresDuplicates() {
        val previous = movie.copy(episodes = listOf("https://cdn.test/a?token=old", "https://cdn.test/b?token=old"))
        val current = previous.copy(episodes = listOf("https://cdn.test/b?token=new", "https://cdn.test/a?token=new"))
        assertEquals(mapOf(0 to 1, 1 to 0), EpisodeCheckpointReconciler.pair(previous, current))
        val duplicated = previous.copy(episodes = listOf("https://cdn.test/a?token=x", "https://cdn.test/a?token=y"))
        assertTrue(EpisodeCheckpointReconciler.pair(previous, duplicated).isEmpty())
    }

    @Test fun multiEpisodeUrlOnlyTotalPathRotationIsNotGuessed() {
        val previous = movie.copy(episodes = listOf("https://cdn.test/a?token=old", "https://cdn.test/b?token=old"))
        val current = previous.copy(episodes = listOf("https://cdn.test/x?token=new", "https://cdn.test/y?token=new"))
        assertTrue(EpisodeCheckpointReconciler.pair(previous, current).isEmpty())
    }

    @Test fun sameProviderNamesPairAfterReorderButDifferentSourceOrSeasonDoesNot() {
        val named = movie.copy(isTv = true, episodes = listOf("a", "b"),
            episodeNames = listOf("Pilot", "Return"))
        val reordered = named.copy(episodes = listOf("b", "a"), episodeNames = listOf("Return", "Pilot"))
        assertEquals(mapOf(0 to 1, 1 to 0), EpisodeCheckpointReconciler.pair(named, reordered))
        assertTrue(EpisodeCheckpointReconciler.pair(named, reordered.copy(source = source.copy(url = "https://other.test"))).isEmpty())
        assertTrue(EpisodeCheckpointReconciler.pair(named, reordered.copy(seasonNumber = 1)).isEmpty())
        assertTrue(EpisodeCheckpointReconciler.pair(named, reordered.copy(mediaTypeKnown = false)).isEmpty())
    }

    @Test fun providerIdEqualityStillWins() {
        val previous = movie.copy(episodeIds = listOf("p1"), episodes = listOf("https://cdn.test/old"))
        val current = movie.copy(episodeIds = listOf("p1"), episodes = listOf("https://other.test/new"))
        assertEquals(MediaDomainMapper.episodeId(previous, 0), MediaDomainMapper.episodeId(current, 0))
        assertEquals(mapOf(0 to 0), EpisodeCheckpointReconciler.pair(previous, current))
        assertFalse(EpisodeCheckpointReconciler.pair(previous, current.copy(episodeIds = listOf("p2"))).containsKey(0))
    }
}
