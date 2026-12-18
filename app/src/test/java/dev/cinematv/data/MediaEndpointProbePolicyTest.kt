package dev.cinematv.data

import org.junit.Assert.*
import org.junit.Test

class MediaEndpointProbePolicyTest {
    @Test fun recognizesSmallSyntheticMp4RangeButDoesNotClaimItCanDecode() {
        val bytes = ByteArray(24).apply {
            this[4] = 'f'.code.toByte(); this[5] = 't'.code.toByte()
            this[6] = 'y'.code.toByte(); this[7] = 'p'.code.toByte()
        }
        val result = MediaEndpointProbePolicy.classify(206, "video/mp4", "https://fixture.invalid/movie.mp4", bytes)
        assertEquals(MediaEndpointDisposition.MEDIA_BYTES_AVAILABLE, result.disposition)
        assertTrue(result.message.contains("解码仍由播放器确认"))
        assertFalse(result.message.contains("fixture.invalid"))
    }

    @Test fun hlsMustContainPlaylistSyntaxRatherThanOnlyAJsonSuccessOrFilename() {
        val valid = "#EXTM3U\n#EXT-X-VERSION:3\n#EXTINF:4.0,\nsegment.ts\n#EXT-X-ENDLIST\n".toByteArray()
        assertEquals(MediaEndpointDisposition.HLS_PLAYLIST_AVAILABLE,
            MediaEndpointProbePolicy.classify(206, "application/vnd.apple.mpegurl", "https://fixture.invalid/list.m3u8", valid).disposition)
        assertEquals(MediaEndpointDisposition.UNKNOWN,
            MediaEndpointProbePolicy.classify(200, "application/json", "https://fixture.invalid/list.m3u8", "{}".toByteArray()).disposition)
        assertEquals("Playlist syntax is stronger than a mislabeled content type", MediaEndpointDisposition.HLS_PLAYLIST_AVAILABLE,
            MediaEndpointProbePolicy.classify(200, "application/json", "https://fixture.invalid/list.json", valid).disposition)
    }

    @Test fun authProtocolAndTemporaryFailuresStaySeparated() {
        val body = "#EXTM3U\n#EXTINF:3,\nsegment.ts\n".toByteArray()
        assertEquals(MediaEndpointDisposition.AUTH_RESTRICTED,
            MediaEndpointProbePolicy.classify(403, "application/json", "https://fixture.invalid/a", body).disposition)
        assertFalse(MediaEndpointProbePolicy.classify(429, "", "https://fixture.invalid/a", body).mayTryVerifiedAlternative)
        assertTrue(MediaEndpointProbePolicy.classify(408, "", "https://fixture.invalid/a", body).mayTryVerifiedAlternative)
        assertTrue(MediaEndpointProbePolicy.classify(502, "", "https://fixture.invalid/a", body).mayTryVerifiedAlternative)
        assertEquals(MediaEndpointDisposition.UNKNOWN,
            MediaEndpointProbePolicy.classify(302, "video/mp4", "https://fixture.invalid/a", body).disposition)
    }

    @Test fun unknownContainerIsNotRejectedAsUnplayable() {
        val result = MediaEndpointProbePolicy.classify(206, "application/octet-stream", "https://fixture.invalid/stream", byteArrayOf(1, 2, 3))
        assertEquals(MediaEndpointDisposition.UNKNOWN, result.disposition)
        val mislabeledHtml = MediaEndpointProbePolicy.classify(200, "video/mp4", "https://fixture.invalid/stream",
            "<html>success</html>".toByteArray())
        assertEquals(MediaEndpointDisposition.UNKNOWN, mislabeledHtml.disposition)
        val unknown = MediaEndpointProbePolicy.classify(200, "application/json", "https://fixture.invalid/stream", byteArrayOf(1, 2, 3))
        assertEquals(MediaEndpointDisposition.UNKNOWN, unknown.disposition)
    }

    @Test fun hlsNeedsAnActualSegmentOrVariantUri() {
        val tagOnly = "#EXTM3U\n#EXTINF:4.0,\n#EXT-X-ENDLIST\n".toByteArray()
        assertEquals(MediaEndpointDisposition.UNKNOWN,
            MediaEndpointProbePolicy.classify(200, "application/vnd.apple.mpegurl", "https://fixture.invalid/list.m3u8", tagOnly).disposition)
    }

@Test fun hlsAllowsOtherTagsBetweenExtInfAndUri() {
        val segment = ("#EXTM3U\n#EXT-X-PROGRAM-DATE-TIME:2026-01-01T00:00:00Z\n#EXTINF:4.0,\n" +
            "#EXT-X-DISCONTINUITY\n#EXT-X-BYTERANGE:10@0\nseg1.ts\n").toByteArray()
        assertEquals(MediaEndpointDisposition.HLS_PLAYLIST_AVAILABLE,
            MediaEndpointProbePolicy.classify(200, "application/vnd.apple.mpegurl", "https://fixture.invalid/list.m3u8", segment).disposition)
        assertEquals("https://fixture.invalid/seg1.ts",
            MediaEndpointProbePolicy.firstHlsEntry("https://fixture.invalid/list.m3u8", segment))
    }

    @Test fun hlsVariantAllowsTagsBetweenStreamInfAndUri() {
        val variant = ("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=800000\n#EXT-X-FAKE:ignored\n" +
            "high.m3u8\n#EXTINF:2,\nlow.ts\n").toByteArray()
        assertEquals(MediaEndpointDisposition.HLS_PLAYLIST_AVAILABLE,
            MediaEndpointProbePolicy.classify(200, "application/vnd.apple.mpegurl", "https://fixture.invalid/list.m3u8", variant).disposition)
        assertEquals("https://fixture.invalid/high.m3u8",
            MediaEndpointProbePolicy.firstHlsEntry("https://fixture.invalid/list.m3u8", variant))
    }
}
