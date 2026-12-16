package dev.cinematv.data

import org.junit.Assert.*
import org.junit.Test

class SourceCapabilitiesTest {
    @Test fun disabledOrLiveOnlyServicesDoNotClaimVodSearchCapability() {
        val liveOnly = SourceCapabilities(connected = true, authorized = true, enabledVodCount = 0, enabledLiveCount = 2)
        assertFalse(liveOnly.canSearchVod)
        assertTrue(liveOnly.canOpenLive)
        assertTrue(liveOnly.needsVodSource)
    }

    @Test fun authenticationAndConnectionGateSourceCapabilities() {
        val unauthorized = SourceCapabilities(connected = true, authorized = false, enabledVodCount = 2, enabledLiveCount = 1)
        assertFalse(unauthorized.canSearchVod)
        assertFalse(unauthorized.canOpenLive)
        assertFalse(unauthorized.needsVodSource)
    }
}
