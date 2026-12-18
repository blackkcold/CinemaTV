package dev.cinematv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaUrlPolicyTest {
    @Test fun acceptsHttpHttpsAndOwnBundledResource() {
        assertEquals("https://cdn.example/p.jpg?token=signed", MediaUrlPolicy.artworkUrl("https://cdn.example/p.jpg?token=signed"))
        assertEquals("http://192.168.1.20:8080/live/logo.png", MediaUrlPolicy.artworkUrl("http://192.168.1.20:8080/live/logo.png"))
        assertEquals("android.resource://dev.cinematv/2131034112",
            MediaUrlPolicy.artworkUrl("android.resource://dev.cinematv/2131034112"))
    }

    @Test fun dropsDangerousSchemesCredentialsAndForeignPackages() {
        listOf(
            "file:///data/data/dev.cinematv/files/secret",
            "content://com.example.provider/item",
            "javascript:alert(1)",
            "intent://scan/#Intent;scheme=zxing;end",
            "data:text/html,hi",
            "//evil.example/x.png",
            "https://user:pass@cdn.example/x.png",
            "https://cdn.example:99999/x.png",
            "android.resource://other.pkg/123",
            "android.resource://dev.cinematv/123?x=1",
            "relative/path.png",
            ""
        ).forEach { value ->
            assertFalse(value, MediaUrlPolicy.isAllowedArtworkUrl(value))
            assertEquals(value, "", MediaUrlPolicy.artworkUrl(value))
        }
    }

    @Test fun playableUrlsRejectLocalSchemesButKeepLanHttp() {
        assertTrue(MediaUrlPolicy.isPlayableUrl("http://192.168.1.20:8080/live/stream.m3u8"))
        assertTrue(MediaUrlPolicy.isPlayableUrl("https://cdn.example/video.mp4?token=1"))
        assertFalse(MediaUrlPolicy.isPlayableUrl("file:///etc/hosts"))
        assertFalse(MediaUrlPolicy.isPlayableUrl("content://media/video"))
        assertFalse(MediaUrlPolicy.isPlayableUrl("javascript:alert(1)"))
        assertFalse(MediaUrlPolicy.isPlayableUrl("https://user:pass@cdn.example/a.mp4"))
    }
}
