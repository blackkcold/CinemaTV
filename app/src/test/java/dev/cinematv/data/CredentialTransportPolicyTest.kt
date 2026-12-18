package dev.cinematv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CredentialTransportPolicyTest {
    @Test fun httpsAndLoopbackHttpNeedNoAcknowledgement() {
        assertTrue(CredentialTransportPolicy.credentialsAllowed("https://libretv.example/base", null))
        assertTrue(CredentialTransportPolicy.credentialsAllowed("http://127.0.0.1:8080", null))
        assertTrue(CredentialTransportPolicy.credentialsAllowed("http://[::1]:8080/", null))
        assertTrue(CredentialTransportPolicy.credentialsAllowed("http://localhost:8080", null))
    }

    @Test fun nonLoopbackHttpRequiresExactOriginAcknowledgement() {
        val server = "http://192.168.1.20:8080/libre"
        assertFalse(CredentialTransportPolicy.credentialsAllowed(server, null))
        val origin = CredentialTransportPolicy.originKey(server)
        assertTrue(CredentialTransportPolicy.credentialsAllowed(server, origin))
        assertTrue("Trailing slash and case normalize to the same origin",
            CredentialTransportPolicy.credentialsAllowed("HTTP://192.168.1.20:8080/libre/", origin))
        assertFalse("A different host/path is never acknowledged",
            CredentialTransportPolicy.credentialsAllowed("http://192.168.1.21:8080/libre", origin))
        assertFalse(CredentialTransportPolicy.credentialsAllowed("http://192.168.1.20:8080/other", origin))
        assertFalse(CredentialTransportPolicy.credentialsAllowed("http://192.168.1.20:9090/libre", origin))
    }

    @Test fun originKeyRejectsMalformedAndCredentialBearingUrls() {
        assertNull(CredentialTransportPolicy.originKey(""))
        assertNull(CredentialTransportPolicy.originKey("not a url"))
        assertNull(CredentialTransportPolicy.originKey("https://user:pass@example.test/a"))
        assertNull(CredentialTransportPolicy.originKey("https://example.test/a?q=1"))
        assertNull(CredentialTransportPolicy.originKey("https://example.test/a#frag"))
        assertNull(CredentialTransportPolicy.originKey("ftp://example.test/a"))
        assertEquals("https://example.test:443/a",
            CredentialTransportPolicy.originKey("https://Example.TEST:443/a/"))
        assertEquals("http://example.test:80",
            CredentialTransportPolicy.originKey("http://example.test/"))
    }

    @Test fun metadataOnlyAcceptsHttpsOrLoopbackHttp() {
        assertTrue(CredentialTransportPolicy.metadataUrlAllowed("https://bff.example"))
        assertTrue(CredentialTransportPolicy.metadataUrlAllowed("http://127.0.0.1:8787"))
        assertTrue(CredentialTransportPolicy.metadataUrlAllowed("http://localhost:8787/base"))
        assertFalse(CredentialTransportPolicy.metadataUrlAllowed("http://bff.example"))
        assertFalse(CredentialTransportPolicy.metadataUrlAllowed("http://192.168.1.5:8787"))
        assertFalse(CredentialTransportPolicy.metadataUrlAllowed("file:///tmp/x"))
    }

    @Test fun sameOriginComparesNormalizedBaseUrls() {
        assertTrue(CredentialTransportPolicy.sameOrigin("https://host/base/", "https://HOST:443/base"))
        assertFalse(CredentialTransportPolicy.sameOrigin("https://host/base", "https://host/other"))
        assertFalse(CredentialTransportPolicy.sameOrigin("", "https://host"))
    }


    @Test fun originSetAcknowledgementAllowsMultipleInsecureOrigins() {
        val firstOrigin = CredentialTransportPolicy.originKey("http://192.168.1.20:8080")!!
        val secondOrigin = CredentialTransportPolicy.originKey("http://192.168.1.20:8787")!!
        val acknowledged = setOf(firstOrigin, secondOrigin)
        assertTrue(CredentialTransportPolicy.credentialsAllowed("http://192.168.1.20:8080", acknowledged))
        assertTrue(CredentialTransportPolicy.credentialsAllowed("http://192.168.1.20:8787", acknowledged))
        assertFalse(CredentialTransportPolicy.credentialsAllowed("http://192.168.1.21:8080", acknowledged))
    }

    @Test fun metadataCredentialsUseTheSameOriginScopedConsent() {
        val origin = CredentialTransportPolicy.originKey("http://192.168.1.20:8787")!!
        assertFalse(CredentialTransportPolicy.metadataCredentialsAllowed("http://192.168.1.20:8787", emptySet()))
        assertTrue(CredentialTransportPolicy.metadataCredentialsAllowed("http://192.168.1.20:8787", setOf(origin)))
        assertTrue(CredentialTransportPolicy.metadataCredentialsAllowed("https://bff.example", emptySet()))
        assertTrue(CredentialTransportPolicy.metadataCredentialsAllowed("http://127.0.0.1:8787", emptySet()))
    }

}
