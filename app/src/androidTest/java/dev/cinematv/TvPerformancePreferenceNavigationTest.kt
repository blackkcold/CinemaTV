package dev.cinematv

import android.content.Context
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.cinematv.domain.navigation.SettingsDestination
import dev.cinematv.domain.navigation.SettingsReturnAnchor
import dev.cinematv.domain.navigation.SettingsTarget
import dev.cinematv.ui.tv.design.GlassQuality
import dev.cinematv.ui.tv.design.TvPerformancePreference
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.rules.RuleChain
import org.junit.rules.ExternalResource

@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class)
class TvPerformancePreferenceNavigationTest {
    private val compose = createAndroidComposeRule<TvTestActivity>()
    private val isolatedPreferences = object : ExternalResource() {
        override fun before() {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            check(context.getSharedPreferences("cinema_settings", Context.MODE_PRIVATE).edit().clear().commit())
        }
    }
    @get:Rule val rules: RuleChain = RuleChain.outerRule(isolatedPreferences)
        .around(TvTestLibraryIsolationRule()).around(compose)
    private fun press(key: Key) = compose.onRoot().performKeyInput { pressKey(key) }

    @Test fun settingsCyclePreservesFocusAndRequestedGlass() {
        val model = compose.activity.model
        val previousQuality = model.glassQuality
        val previousOptical = model.opticalGlassEnabled
        val previousPreference = model.tvPerformancePreference
        try {
            compose.runOnUiThread {
                model.updateGlassQuality(GlassQuality.ENHANCED)
                model.updateTvPerformancePreference(TvPerformancePreference.SYSTEM)
                model.navigate(Page.HOME)
            }
            compose.waitUntil(10_000) {
                compose.onAllNodesWithTag("home-hero-primary-action").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("home-hero-primary-action").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
            compose.onNodeWithTag("home-hero-primary-action").assertIsFocused()
            press(Key.DirectionUp)
            compose.onNodeWithText("精选").assertIsFocused()
            press(Key.DirectionDown)
            compose.onNodeWithTag("home-hero-primary-action").assertIsFocused()
            compose.runOnUiThread {
                val target = SettingsTarget.DISPLAY_MOTION
                model.navigate(Page.SETTINGS)
                model.setSettingsDestination(SettingsDestination(target.section, target, SettingsReturnAnchor.HOME))
            }
            val list = compose.onNodeWithTag("settings-target:display_motion")
            list.performScrollToNode(hasText("性能策略：跟随系统"))
            compose.onNodeWithText("性能策略：跟随系统").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
            val expected = listOf(TvPerformancePreference.SMOOTH, TvPerformancePreference.COMPATIBLE, TvPerformancePreference.SYSTEM)
            for (choice in expected) {
                press(Key.DirectionCenter)
                compose.onNodeWithText("性能策略：${choice.title}").assertIsFocused()
                compose.runOnIdle {
                    assertEquals(choice, model.tvPerformancePreference)
                    assertEquals(GlassQuality.ENHANCED, model.glassQuality)
                }
            }
        } finally {
            compose.runOnUiThread {
                model.updateTvPerformancePreference(previousPreference)
                model.updateGlassQuality(previousQuality)
                model.setOpticalGlass(previousOptical)
            }
        }
    }
}
