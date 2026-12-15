package dev.cinematv.domain.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteRestorationPolicyTest {
    private val entryId = "entry:" + "a".repeat(64)

    @Test fun detailIsRestoredOnlyWhenItsLocalEntryStillExists() {
        val saved = RouteRestorationState(RestorableRoute.DETAIL, entryId,
            detailReturnRoute = RestorableRoute.SERIES)

        val available = RouteRestorationPolicy.normalize(saved, hasLocalEntry = true)
        assertEquals(RestorableRoute.DETAIL, available?.route)
        assertEquals(RestorableRoute.SERIES, available?.detailReturnRoute)

        val missing = RouteRestorationPolicy.normalize(saved, hasLocalEntry = false)
        assertEquals(RouteRestorationState(RestorableRoute.HOME), missing)
    }

    @Test fun playerIsNeverSerializedAsAResumableRoute() {
        assertFalse(RestorableRoute.values().any { it.name == "PLAYER" })
        val bundleValues = RouteRestorationPolicy.encode(
            RouteRestorationState(RestorableRoute.DETAIL, entryId)
        )
        assertFalse(bundleValues.values.contains("PLAYER"))
        assertFalse(bundleValues.keys.any { it.contains("url", ignoreCase = true) ||
            it.contains("position", ignoreCase = true) || it.contains("password", ignoreCase = true) })
    }

    @Test fun settingsLeafAndReturnAnchorRoundTripWithoutRestoringAPlayer() {
        val saved = RouteRestorationState(
            route = RestorableRoute.SETTINGS,
            entryId = entryId,
            detailReturnRoute = RestorableRoute.MOVIES,
            settingsSection = SettingsSection.PLAYBACK,
            settingsTarget = SettingsTarget.SMART_PLAYBACK,
            settingsReturnAnchor = SettingsReturnAnchor.PLAYER
        )
        val encoded = RouteRestorationPolicy.encode(saved)
        val decoded = RouteRestorationPolicy.decode(encoded)
        val restored = RouteRestorationPolicy.normalize(decoded, hasLocalEntry = true)

        assertEquals(SettingsSection.PLAYBACK, restored?.settingsSection)
        assertEquals(SettingsTarget.SMART_PLAYBACK, restored?.settingsTarget)
        assertEquals(SettingsReturnAnchor.DETAIL, restored?.settingsReturnAnchor)
        assertEquals(RestorableRoute.MOVIES, restored?.detailReturnRoute)

        val withoutLocal = RouteRestorationPolicy.normalize(decoded, hasLocalEntry = false)
        assertEquals(SettingsReturnAnchor.HOME, withoutLocal?.settingsReturnAnchor)
        assertNull(withoutLocal?.entryId)
    }

    @Test fun malformedOrMismatchedRouteDataFallsBackToHome() {
        assertEquals(RouteRestorationState(RestorableRoute.HOME), RouteRestorationPolicy.normalize(
            RouteRestorationState(RestorableRoute.DETAIL, "https://private.invalid/video"),
            hasLocalEntry = true))
        assertEquals(RouteRestorationState(RestorableRoute.HOME), RouteRestorationPolicy.normalize(
            RouteRestorationState(RestorableRoute.SETTINGS,
                settingsSection = SettingsSection.PLAYBACK,
                settingsTarget = SettingsTarget.SERVER_CONNECTION,
                settingsReturnAnchor = SettingsReturnAnchor.SEARCH),
            hasLocalEntry = false))
        assertNotNull(RouteRestorationPolicy.decode(mapOf("cinematv.route.version" to "unknown")))
        assertEquals(RouteRestorationState(RestorableRoute.HOME), RouteRestorationPolicy.decode(
            mapOf("cinematv.route.version" to "1", "cinematv.route.page" to "PLAYER")))
        assertTrue(RouteRestorationPolicy.normalize(null, hasLocalEntry = false) == null)
    }
}
