package dev.cinematv.data

import org.junit.Assert.*
import org.junit.Test

class PlaybackEpisodeMappingStoreTest {
    private fun key(source: Char, episode: Char = 'a') =
        "version:${source.toString().repeat(64)}|2|${episode.toString().repeat(16)}"

    @Test fun storesOnlyOpaqueSourceEpisodeKeysAndResolvesBothDirections() {
        val first = key('a')
        val second = key('b')
        val mapping = ConfirmedEpisodeMapping(first, second, sameTimelineConfirmed = true, confirmedAtEpochMs = 5)
        val encoded = requireNotNull(PlaybackEpisodeMappingStore.upsert(null, mapping))
        assertFalse(encoded.contains("https://"))
        assertFalse(encoded.contains("secret"))
        assertEquals(mapping, PlaybackEpisodeMappingStore.find(
            requireNotNull(PlaybackEpisodeMappingStore.decode(encoded)), second, first))
    }

    @Test fun rejectsUrlsCorruptRecordsAndOversizedStorage() {
        val unsafe = ConfirmedEpisodeMapping("https://a.test/movie", key('b'), false, 1)
        assertNull(PlaybackEpisodeMappingStore.upsert(null, unsafe))
        assertNull(PlaybackEpisodeMappingStore.decode("not-json"))
        assertNull(PlaybackEpisodeMappingStore.upsert("not-json", ConfirmedEpisodeMapping(key('a'), key('b'), false, 1)))
        val oversized = org.json.JSONArray().apply {
            repeat(PlaybackEpisodeMappingStore.MAX_ENTRIES + 1) { put(org.json.JSONObject()) }
        }.toString()
        assertNull(PlaybackEpisodeMappingStore.decode(oversized))
    }

    @Test fun upsertReplacesPairAndKeepsBoundedMostRecentEntries() {
        val one = ConfirmedEpisodeMapping(key('a'), key('b'), false, 1)
        val second = PlaybackEpisodeMappingStore.upsert(null, one)!!
        val updated = PlaybackEpisodeMappingStore.upsert(second, one.copy(sameTimelineConfirmed = true, confirmedAtEpochMs = 2))!!
        val records = requireNotNull(PlaybackEpisodeMappingStore.decode(updated))
        assertEquals(1, records.size)
        assertTrue(records.single().sameTimelineConfirmed)
        assertEquals(2, records.single().confirmedAtEpochMs)
    }
}
