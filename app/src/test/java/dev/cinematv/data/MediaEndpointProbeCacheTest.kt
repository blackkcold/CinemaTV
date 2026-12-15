package dev.cinematv.data

import org.junit.Assert.*
import org.junit.Test

class MediaEndpointProbeCacheTest {
    @Test fun cachesOnlyPositiveResultsForShortBoundedWindow() {
        var now = 100L
        val cache = MediaEndpointProbeCache(maxEntries = 2, ttlMs = 50L) { now }
        val url = "https://media.invalid/video?token=private-value"
        val positive = MediaEndpointProbe(MediaEndpointDisposition.MEDIA_BYTES_AVAILABLE, "ok")
        cache.record(url, positive)
        assertEquals(positive, cache.get(url))
        assertEquals(100L, cache.successfulAt(url))

        cache.record("https://media.invalid/unknown", MediaEndpointProbe(MediaEndpointDisposition.UNKNOWN, "unknown"))
        cache.record("https://media.invalid/restricted", MediaEndpointProbe(MediaEndpointDisposition.AUTH_RESTRICTED, "restricted"))
        assertNull(cache.get("https://media.invalid/unknown"))
        assertNull(cache.get("https://media.invalid/restricted"))

        now = 150L
        assertNull(cache.get(url))
        assertNull(cache.successfulAt(url))
    }

    @Test fun evictsLeastRecentlyUsedAndStoresOnlyDigests() {
        val cache = MediaEndpointProbeCache(maxEntries = 2, ttlMs = 1_000L) { 1L }
        val positive = MediaEndpointProbe(MediaEndpointDisposition.HLS_PLAYLIST_AVAILABLE, "ok")
        cache.record("https://media.invalid/one?token=one-secret", positive)
        cache.record("https://media.invalid/two", positive)
        assertEquals(positive, cache.get("https://media.invalid/one?token=one-secret"))
        cache.record("https://media.invalid/three", positive)
        assertNull(cache.get("https://media.invalid/two"))
        assertNotNull(cache.get("https://media.invalid/one?token=one-secret"))
        assertNotNull(cache.get("https://media.invalid/three"))
        cache.invalidate("https://media.invalid/one?token=one-secret")
        assertNull("A failed playback or explicit recheck must evict a prior positive hint",
            cache.get("https://media.invalid/one?token=one-secret"))
        cache.clear()
        assertNull(cache.successfulAt("https://media.invalid/one?token=one-secret"))
    }
}
