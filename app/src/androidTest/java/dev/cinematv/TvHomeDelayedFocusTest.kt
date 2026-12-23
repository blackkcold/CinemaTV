package dev.cinematv

import android.view.KeyEvent
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

/** A catalog arriving after the empty hero must not steal focus from navigation. */
@RunWith(AndroidJUnit4::class)
class TvHomeDelayedFocusTest {
    private val compose = createAndroidComposeRule<TvTestActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(TvTestLibraryIsolationRule()).around(compose)

    @Test fun catalogArrivalKeepsNavigationFocus() {
        val model = compose.activity.model
        val previous = model.tvFocusTabSwitch
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        UiFixtureServer(compose.activity).use { fixture ->
            try {
                compose.runOnUiThread {
                    model.updateTvFocusTabSwitch(false)
                    fixture.homeCatalog = false
                    model.repo.configureMetadata(fixture.base, "offline-fixture-token")
                    model.serverAddress = fixture.base
                    model.connect()
                    model.navigate(Page.HOME)
                }
                compose.waitUntil(20_000) {
                    model.authorized && model.homeSettledGeneration > 0 && model.featured.isEmpty()
                }
                val hero = compose.onNodeWithTag("home-hero-primary-action")
                compose.waitUntil(10_000) { runCatching { hero.assertIsFocused(); true }.getOrDefault(false) }
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
                val home = compose.onNodeWithTag("tv-main-tab:HOME")
                compose.waitUntil(10_000) { runCatching { home.assertIsFocused(); true }.getOrDefault(false) }
                val emptyGeneration = model.homeSettledGeneration

                fixture.homeCatalog = true
                compose.runOnUiThread { model.refreshCatalog() }
                compose.waitUntil(20_000) {
                    model.featured.isNotEmpty() && model.homeSettledGeneration > emptyGeneration
                }
                // Apply the frames used by the HOME entry effect before checking ownership.
                compose.mainClock.advanceTimeByFrame()
                compose.mainClock.advanceTimeByFrame()
                home.assertIsFocused()
                compose.runOnIdle {
                    assertEquals(Page.HOME, model.page)
                    assertFalse(model.tvFocusTabSwitch)
                }
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
                compose.onNodeWithTag("tv-main-tab:MOVIES").assertIsFocused()
                compose.runOnIdle { assertEquals(Page.HOME, model.page) }
            } finally {
                compose.runOnUiThread { model.updateTvFocusTabSwitch(previous) }
            }
        }
    }
}
