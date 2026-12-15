package dev.cinematv.domain.navigation

import org.junit.Assert.*
import org.junit.Test

class SettingsDestinationTest {
    @Test fun legacyWireNamesMapToRealDestinationsAndKeepReturnAnchor() {
        val live = SettingsDestination.fromWireName("subscriptions", SettingsReturnAnchor.LIVE)
        assertEquals(SettingsSection.SOURCES, live?.section)
        assertEquals(SettingsTarget.SOURCE_LIST_SUBSCRIPTIONS, live?.target)
        assertEquals(SettingsReturnAnchor.LIVE, live?.returnAnchor)
        assertEquals(SettingsTarget.DIAGNOSTICS,
            SettingsDestination.fromWireName("advanced")?.target)
        assertNull(SettingsDestination.fromWireName("future-fake-page"))
    }

    @Test fun mismatchedSectionAndTargetAreRejected() {
        try {
            SettingsDestination(SettingsSection.PLAYBACK, SettingsTarget.VOD_SOURCES)
            fail("A stale section/target pair must be rejected")
        } catch (_: IllegalArgumentException) { }
    }
}
