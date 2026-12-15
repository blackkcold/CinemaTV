package dev.cinematv

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performClick
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.cinematv.playback.SmartPlaybackPreference
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import kotlinx.coroutines.runBlocking

/** Read-only preflight UI with synthetic loopback catalog/media responses only. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class TvPlaybackPreflightUiTest {
    private val composeRule = createAndroidComposeRule<TvTestActivity>()
    private val isolatedPreferences = object : ExternalResource() {
        override fun before() = clearFixtureSettings()
        override fun after() = clearFixtureSettings()
    }
    @get:Rule val activityRules: RuleChain = RuleChain.outerRule(isolatedPreferences).around(composeRule)
    private val rule get() = composeRule
    private val model get() = rule.activity.model
    private lateinit var fixture: UiFixtureServer

    private fun clearFixtureSettings() {
        val settings = InstrumentationRegistry.getInstrumentation().targetContext
            .getSharedPreferences("cinema_settings", 0)
        check(settings.edit().clear().commit())
    }

    @Before fun connectSyntheticCatalog() {
        // This component lane runs in its own synthetic TvTestActivity. Clear prior test history
        // so the resume episode is deterministic and cannot inherit another test's fixture state.
        rule.runOnUiThread { model.clearWatchHistory() }
        rule.waitUntil(10_000) { model.history().isEmpty() }
        fixture = UiFixtureServer(InstrumentationRegistry.getInstrumentation().context).apply {
            homeCatalog = true
        }
        rule.runOnUiThread {
            model.updateReducedMotion(true)
            model.updateSmartPlaybackPreference(SmartPlaybackPreference.AUTO)
            model.updatePlaybackPreflightEnabled(true)
            model.repo.configureMetadata(fixture.base, "offline-fixture-token")
            model.serverAddress = fixture.base
            model.connect()
        }
        rule.waitUntil(15_000) { model.authorized && model.featured.isNotEmpty() }
        rule.runOnUiThread { model.open(model.featured.first()) }
        rule.waitUntil(15_000) {
            model.page == Page.DETAIL && model.selected?.episodes?.isNotEmpty() == true && !model.detailLoading
        }
    }

    @After fun closeFixture() {
        try {
            if (::fixture.isInitialized) {
                rule.runOnUiThread {
                    model.cancelPlaybackPreflight()
                    model.cancelPlaybackRecovery()
                    model.repo.configureMetadata("", "")
                }
            }
        } finally {
            if (::fixture.isInitialized) fixture.close()
        }
    }

    @Test fun manualCheckCanBeCancelledAndLeavingDetailCancelsPendingCheck() {
        fixture.streamDelayMs = 1_500L
        // The automatic check may already be running; cancellation is owned by the visible action.
        rule.waitUntil(10_000) { model.playbackAvailability.isChecking }
        rule.onNodeWithTag("detail-preflight-toggle").assertIsDisplayed().performClick()
        rule.waitUntil(5_000) { !model.playbackAvailability.isChecking }

        rule.onNodeWithTag("detail-preflight-toggle").performClick()
        rule.waitUntil(5_000) { model.playbackAvailability.isChecking }
        rule.runOnUiThread { model.back() }
        rule.waitUntil(10_000) { model.page != Page.DETAIL }
        assertTrue("Leaving detail must stop its pending address check", !model.playbackAvailability.isChecking)
    }

    @Test fun playRouteStartsWithoutWaitingForAddressProbe() {
        fixture.streamDelayMs = 2_000L
        rule.waitUntil(10_000) { model.playbackAvailability.isChecking }
        rule.waitUntil(5_000) { fixture.requests.any { it.contains("/stream.mp4") } }
        rule.onNodeWithTag("detail-play").performClick()
        rule.waitUntil(5_000) { model.page == Page.PLAYER }
    }

    @Test fun resumeProbeStaysOnLastEpisodeWhenFocusMovesToAnotherEpisode() {
        val original = rule.runOnIdle { model.selected!! }
        val resumeIndex = 3
        runBlocking { model.repo.saveProgress(original, positionMs = 21_000L,
            episodeIndex = resumeIndex, durationMs = 120_000L) }
        rule.runOnUiThread { model.open(original) }
        rule.waitUntil(15_000) {
            model.page == Page.DETAIL && !model.detailLoading && model.selected?.lastEpisode == resumeIndex
        }
        rule.waitUntil(15_000) {
            val state = model.playbackAvailability
            state.episodeIndex == resumeIndex && !state.isChecking && state.label.isNotBlank()
        }
        assertTrue("Fixture must contain at least three episodes", model.selected!!.episodes.size > 2)
        val requestsBeforeFocus = fixture.requests.count { it.contains("/stream.mp4") }

        rule.onNodeWithTag("detail-play").assertIsFocused()
        rule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        rule.onNodeWithTag("detail-episode-first").assertIsFocused()
        rule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        rule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        val focusedEpisode = 2
        assertTrue("Focus target differs from the last-played episode", focusedEpisode != resumeIndex)
        rule.onNodeWithTag("detail-episode:$focusedEpisode").assertIsFocused()

        rule.runOnIdle {
            assertTrue("Address preflight must remain associated with the last-played episode",
                model.playbackAvailability.episodeIndex == resumeIndex)
        }
        assertEquals("Moving focus must not issue another media-address request", requestsBeforeFocus,
            fixture.requests.count { it.contains("/stream.mp4") })
    }

    @Test fun manualSwitchPreferenceDoesNotDisableEnabledReadOnlyPreflight() {
        fixture.streamDelayMs = 1_200L
        val item = rule.runOnIdle { model.selected!! }
        rule.runOnUiThread { model.back() }
        rule.waitUntil(10_000) { model.page != Page.DETAIL }
        rule.runOnUiThread {
            model.updateSmartPlaybackPreference(SmartPlaybackPreference.MANUAL)
            model.updatePlaybackPreflightEnabled(true)
            model.open(item)
        }
        rule.waitUntil(15_000) {
            model.page == Page.DETAIL && !model.detailLoading && model.selected?.episodes?.isNotEmpty() == true
        }
        rule.waitUntil(10_000) { model.playbackAvailability.isChecking }
        rule.waitUntil(5_000) { fixture.requests.any { it.contains("/stream.mp4") } }
        assertTrue("An enabled read-only check still probes the selected episode in manual switch mode",
            fixture.requests.any { it.contains("/stream.mp4") })
    }

    @Test fun disablingAutomaticPreflightStillAllowsExplicitCheck() {
        fixture.streamDelayMs = 1_200L
        val item = rule.runOnIdle { model.selected!! }
        rule.runOnUiThread { model.back() }
        rule.waitUntil(10_000) { model.page != Page.DETAIL }
        rule.runOnUiThread {
            model.updateSmartPlaybackPreference(SmartPlaybackPreference.MANUAL)
            model.updatePlaybackPreflightEnabled(false)
            fixture.requests.clear()
            model.open(item)
        }
        rule.waitUntil(15_000) {
            model.page == Page.DETAIL && !model.detailLoading && model.selected?.episodes?.isNotEmpty() == true
        }
        rule.waitUntil(5_000) { !model.playbackAvailability.isChecking }
        assertTrue("Disabled automatic preflight must not send a media request",
            fixture.requests.none { it.contains("/stream.mp4") })

        rule.onNodeWithTag("detail-preflight-toggle").assertIsDisplayed().performClick()
        rule.waitUntil(5_000) { model.playbackAvailability.isChecking }
        rule.waitUntil(5_000) { fixture.requests.any { it.contains("/stream.mp4") } }
        assertTrue("The explicit check must send a media request",
            fixture.requests.any { it.contains("/stream.mp4") })
    }
}
