package dev.cinematv

import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.rules.RuleChain

@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class)
class TvTabFocusNavigationTest {
    private val composeRule = createAndroidComposeRule<TvTestActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(TvTestLibraryIsolationRule()).around(composeRule)
    private val rule get() = composeRule
    private val model get() = rule.activity.model
    private fun press(key: Key) = rule.onRoot().performKeyInput { pressKey(key) }

    private fun awaitCard(title: String) {
        rule.waitUntil(10_000) {
            runCatching { rule.onNodeWithContentDescription(title).assertIsFocused(); true }.getOrDefault(false)
        }
    }

    @Test fun homeRailsRestoreTheChosenNonFirstCardAcrossRepeatedEntries() {
        UiFixtureServer(rule.activity).use { server ->
            server.homeCatalog = true
            rule.runOnUiThread {
                model.repo.configureMetadata(server.base, "offline-fixture-token")
                model.serverAddress = server.base
                model.connect()
                model.navigate(Page.HOME)
            }
            rule.waitUntil(20_000) { model.featured.size == 24 && model.tvShows.size == 24 }
            rule.waitUntil(10_000) {
                runCatching { rule.onNodeWithText("观看详情").assertIsFocused(); true }.getOrDefault(false)
            }
            press(Key.DirectionDown)
            awaitCard(server.title(0))
            press(Key.DirectionRight)
            awaitCard(server.title(1))
            press(Key.DirectionDown)
            awaitCard(server.title(0, tv = true))
            press(Key.DirectionRight)
            awaitCard(server.title(1, tv = true))
            repeat(4) {
                press(Key.DirectionUp)
                awaitCard(server.title(1))
                press(Key.DirectionDown)
                awaitCard(server.title(1, tv = true))
            }
        }
    }

    @Test fun remoteNavigationRespectsTheSavedPreference() {
        val previous = model.tvFocusTabSwitch
        UiFixtureServer(rule.activity).use { server ->
            server.homeCatalog = true
            try {
                rule.runOnUiThread {
                    model.updateTvFocusTabSwitch(false)
                    model.repo.configureMetadata(server.base, "offline-fixture-token")
                    model.serverAddress = server.base
                    model.connect()
                    model.navigate(Page.HOME)
                }
                rule.waitUntil(20_000) {
                    rule.onAllNodesWithTag("home-hero-primary-action").fetchSemanticsNodes().isNotEmpty()
                }
                val hero = rule.onNodeWithTag("home-hero-primary-action")
                rule.waitUntil(10_000) { runCatching { hero.assertIsFocused(); true }.getOrDefault(false) }
                press(Key.DirectionUp)
                rule.onNodeWithTag("tv-main-tab:HOME").assertIsFocused()
                press(Key.DirectionRight)
                rule.onNodeWithTag("tv-main-tab:MOVIES").assertIsFocused()
                rule.runOnIdle {
                    assertEquals(Page.HOME, model.page)
                    assertFalse(model.repo.tvFocusTabSwitch)
                    model.updateTvFocusTabSwitch(true)
                    assertTrue(model.repo.tvFocusTabSwitch)
                }
                press(Key.DirectionLeft)
                rule.waitUntil(10_000) { model.page == Page.HOME }
                var sentAt = 0L
                rule.onRoot().performKeyInput {
                    keyDown(Key.DirectionRight)
                    sentAt = SystemClock.elapsedRealtimeNanos()
                    keyUp(Key.DirectionRight)
                }
                rule.waitUntil(10_000) { model.page == Page.MOVIES }
                rule.onNodeWithTag("tv-main-tab:MOVIES").assertIsFocused()
                Log.i("TvTabFocusNavigation", "key-up to observed MOVIES + focus: ${(SystemClock.elapsedRealtimeNanos() - sentAt) / 1_000_000} ms")
                val args = InstrumentationRegistry.getArguments()
                if (args.getString("reviewCapture") == "true") {
                    rule.waitForIdle()
                    val root = rule.onRoot().fetchSemanticsNode()
                    val image = TvWindowCapture.capture(rule.activity, root.size.width, root.size.height)
                    try {
                        val dir = File(requireNotNull(args.getString("additionalTestOutputDir")))
                        check(dir.mkdirs() || dir.isDirectory)
                        check(File(dir, "tv-tab-focus-navigation.png").outputStream().use {
                            image.compress(Bitmap.CompressFormat.PNG, 100, it)
                        })
                    } finally { image.recycle() }
                }

                // A burst should settle on the last tab without waiting between keys.
                rule.onRoot().performKeyInput {
                    pressKey(Key.DirectionRight)
                    pressKey(Key.DirectionRight)
                }
                rule.waitUntil(10_000) { model.page == Page.EXPLORE }
                rule.onNodeWithTag("tv-main-tab:EXPLORE").assertIsFocused()
                rule.onRoot().performKeyInput {
                    pressKey(Key.DirectionLeft)
                    pressKey(Key.DirectionLeft)
                    pressKey(Key.DirectionLeft)
                }
                rule.waitUntil(10_000) { model.page == Page.HOME }
                rule.onNodeWithTag("tv-main-tab:HOME").assertIsFocused()

                // Focusing an icon alone must not navigate.
                press(Key.DirectionLeft)
                rule.onNodeWithTag("tv-settings-action").assertIsFocused()
                Thread.sleep(250)
                rule.runOnIdle { assertEquals(Page.HOME, model.page) }
                press(Key.DirectionRight)
                rule.onNodeWithTag("tv-main-tab:HOME").assertIsFocused()

                // Hold Back while a preview is pending. Dispatch the system Back
                // through the activity, as Android does after the key is released.
                rule.onRoot().performKeyInput {
                    pressKey(Key.DirectionRight)
                    keyDown(Key.Back)
                }
                Thread.sleep(250)
                rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
                rule.onRoot().performKeyInput { keyUp(Key.Back) }
                rule.waitUntil(10_000) {
                    runCatching { rule.onNodeWithTag("tv-main-tab:HOME").assertIsFocused(); true }.getOrDefault(false)
                }
                rule.runOnIdle { assertEquals(Page.HOME, model.page) }

                // OK commits before the settle timer and transfers focus to content.
                rule.onRoot().performKeyInput {
                    pressKey(Key.DirectionRight)
                    pressKey(Key.DirectionCenter)
                }
                rule.waitUntil(10_000) { model.page == Page.MOVIES }
                rule.onNodeWithTag("tv-page-movies").assertExists()
                rule.waitUntil(10_000) {
                    runCatching { rule.onNodeWithText("全部").assertIsFocused(); true }.getOrDefault(false)
                }
                press(Key.DirectionUp)
                rule.onNodeWithTag("tv-main-tab:MOVIES").assertIsFocused()
                rule.onRoot().performKeyInput {
                    pressKey(Key.DirectionRight)
                    pressKey(Key.DirectionDown)
                }
                rule.waitUntil(10_000) { model.page == Page.SERIES }
                rule.onNodeWithTag("tv-page-series").assertExists()
            } finally {
                rule.runOnUiThread { model.updateTvFocusTabSwitch(previous) }
            }
        }
    }
}
