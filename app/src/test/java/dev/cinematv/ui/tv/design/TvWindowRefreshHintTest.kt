package dev.cinematv.ui.tv.design

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TvWindowRefreshHintTest {
    private val modes = listOf(Triple(1920, 1080, 60f), Triple(1920, 1080, 120f),
        Triple(3840, 2160, 240f), Triple(1920, 1080, Float.NaN))

    private fun hint(
        preference: TvPerformancePreference = TvPerformancePreference.SMOOTH,
        api: Int = 34, player: Boolean = false, reduced: Boolean = false,
        power: Boolean = false, thermal: GlassThermalState = GlassThermalState.NONE,
    ) = tvWindowRefreshHint(preference, api, player, reduced, power, thermal, 1920, 1080, modes)

    @Test fun selectsOnlySupportedSameResolutionHighRefresh() {
        assertEquals(120f, hint()!!, 0f)
    }

    @Test fun followsSystemWhenNotEligible() {
        assertNull(hint(preference = TvPerformancePreference.SYSTEM))
        assertNull(hint(preference = TvPerformancePreference.COMPATIBLE))
        assertNull(hint(api = 33))
        assertNull(hint(player = true))
        assertNull(hint(reduced = true))
        assertNull(hint(power = true))
        assertNull(hint(thermal = GlassThermalState.UNKNOWN))
        assertNull(hint(thermal = GlassThermalState.MODERATE))
        assertNull(hint(thermal = GlassThermalState.SEVERE))
    }

    @Test fun noHighRefreshAtCurrentResolution() {
        assertNull(tvWindowRefreshHint(TvPerformancePreference.SMOOTH, 34, false, false,
            false, GlassThermalState.NONE, 1280, 720, modes))
    }

    @Test fun roundingAtSixtyDoesNotRequestAHighRefresh() {
        assertNull(tvWindowRefreshHint(TvPerformancePreference.SMOOTH, 34, false, false,
            false, GlassThermalState.NONE, 1920, 1080, listOf(Triple(1920, 1080, 60.000004f))))
    }
}
