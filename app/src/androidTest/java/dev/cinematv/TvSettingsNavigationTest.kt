package dev.cinematv

import android.content.Context
import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.platform.app.InstrumentationRegistry
import dev.cinematv.domain.navigation.SettingsDestination
import dev.cinematv.domain.navigation.SettingsReturnAnchor
import dev.cinematv.domain.navigation.SettingsTarget
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain

@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class)
class TvSettingsNavigationTest {
    private val composeRule = createAndroidComposeRule<TvTestActivity>()
    private val libraryIsolation = TvTestLibraryIsolationRule()
    private val isolatedPreferences = object : ExternalResource() {
        override fun before() {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val settings = context.getSharedPreferences("cinema_settings", Context.MODE_PRIVATE)
            check(settings.edit().clear().commit())
        }
    }
    @get:Rule val activityRules: RuleChain = RuleChain.outerRule(isolatedPreferences)
        .around(libraryIsolation).around(composeRule)
    private val rule get() = composeRule
    private val model get() = rule.activity.model

    private fun press(key: Key) {
        rule.onRoot().performKeyInput { pressKey(key) }
    }

    private fun captureIfRequested(name: String) {
        val arguments = InstrumentationRegistry.getArguments()
        if (arguments.getString("reviewCapture") != "true") return
        rule.waitForIdle()
        val root = rule.onRoot().fetchSemanticsNode()
        val bitmap = TvWindowCapture.capture(rule.activity, root.size.width, root.size.height)
        try {
            val base = File(requireNotNull(arguments.getString("additionalTestOutputDir")))
            val directory = File(base, "tv-settings-review").apply { check(mkdirs() || isDirectory) }
            check(File(directory, "$name.png").outputStream().use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            })
        } finally {
            bitmap.recycle()
        }
    }

    private fun captureSettingsTargets() {
        val targets = listOf(
            SettingsTarget.SERVER_CONNECTION,
            SettingsTarget.VOD_SOURCES,
            SettingsTarget.LIVE_SUBSCRIPTION,
            SettingsTarget.SOURCE_LIST_SUBSCRIPTIONS,
            SettingsTarget.SMART_PLAYBACK,
            SettingsTarget.DISPLAY_MOTION,
            SettingsTarget.LIBRARY_MANAGEMENT,
            SettingsTarget.RECOMMENDATIONS,
            SettingsTarget.UPDATES,
            SettingsTarget.DIAGNOSTICS
        )
        targets.forEach { target ->
            rule.runOnUiThread {
                model.setSettingsDestination(
                    SettingsDestination(target.section, target, SettingsReturnAnchor.HOME)
                )
            }
            rule.waitForIdle()
            if (target == SettingsTarget.SMART_PLAYBACK) {
                rule.onNodeWithText("播放与换源").assertExists()
                rule.onNodeWithText("自动尝试其他来源").assertExists()
                rule.onNodeWithTag("settings-smart-playback-current-choice")
                    .assertTextContains("当前选择：自动尝试其他来源")
                rule.onNodeWithText("无论选择哪种策略，开始播放仍会立即响应；当前来源重试始终可用。")
                    .assertDoesNotExist()
            }
            captureIfRequested("settings-${target.name.lowercase()}")
        }
    }

    @Test fun homeHeroUpLeftCenterOpensVisibleSettings() {
        rule.runOnUiThread { model.navigate(Page.HOME) }
        rule.waitUntil(10_000) {
            model.page == Page.HOME &&
                rule.onAllNodesWithTag("home-hero-primary-action").fetchSemanticsNodes().isNotEmpty()
        }
        val hero = rule.onNodeWithTag("home-hero-primary-action")
        rule.waitUntil(10_000) {
            runCatching { hero.assertIsFocused(); true }.getOrDefault(false)
        }
        hero.assertIsFocused()

        press(Key.DirectionUp)
        rule.onNodeWithText("精选").assertIsFocused()
        press(Key.DirectionLeft)
        rule.onNodeWithTag("tv-settings-action").assertIsFocused()
        press(Key.DirectionCenter)

        rule.waitUntil(10_000) {
            model.page == Page.SETTINGS &&
                rule.onAllNodesWithTag("settings-server-address").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("settings-group:connection").assertIsFocused()
        rule.onNodeWithTag("settings-server-address").assertIsDisplayed()
        rule.onNodeWithTag("settings-metadata-advanced").assertExists()
        rule.onNodeWithTag("settings-connection-summary").assertDoesNotExist()
        rule.onNodeWithText("BFF 服务地址").assertDoesNotExist()
        captureIfRequested("settings-connection-entry")

        press(Key.DirectionDown)
        press(Key.DirectionDown)
        rule.onNodeWithTag("settings-group:playback").assertIsFocused()
        press(Key.DirectionCenter)
        rule.waitUntil(10_000) {
            model.settingsDestination.target == SettingsTarget.SMART_PLAYBACK
        }
        rule.onNodeWithTag("settings-smart-playback-current-choice")
            .assertTextContains("当前选择：自动尝试其他来源")
        captureSettingsTargets()
    }

    @Test fun liveEmptyOpensM3uTaskAndBackRestoresTheLiveAction() {
        rule.runOnUiThread {
            // A previous HELP visit must not override this new LIVE task's source group.
            model.focusCoordinator.remember(Page.SETTINGS.name, "settings-menu", "5")
            model.liveSources.toList().forEach { source ->
                if (model.canRemoveManualSource(source.url, live = true)) {
                    model.removeSource(source.url, live = true)
                }
            }
            model.navigate(Page.LIVE)
        }
        rule.waitUntil(10_000) {
            model.page == Page.LIVE && model.liveSources.isEmpty() &&
                rule.onAllNodesWithTag("live-add-subscription").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("live-add-subscription").assertIsFocused()
        captureIfRequested("live-empty")
        press(Key.DirectionCenter)

        rule.waitUntil(10_000) {
            model.page == Page.SETTINGS &&
                model.settingsDestination.target == SettingsTarget.LIVE_SUBSCRIPTION
        }
        rule.onNodeWithTag("settings-group:sources").assertIsFocused()
        rule.onNodeWithText("M3U 订阅 URL").assertIsDisplayed()
        rule.onNodeWithTag("settings-group:sources").assertIsDisplayed()
        captureIfRequested("settings-live-subscription-from-live")

        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        rule.waitUntil(10_000) { model.page == Page.LIVE }
        rule.onNodeWithTag("live-add-subscription").assertIsFocused()
    }

    @Test fun settingsReentryStartsAtConnectionAfterDpadVisitedHelp() {
        rule.runOnUiThread { model.navigate(Page.HOME) }
        rule.waitUntil(10_000) {
            model.page == Page.HOME &&
                rule.onAllNodesWithTag("home-hero-primary-action").fetchSemanticsNodes().isNotEmpty()
        }
        val hero = rule.onNodeWithTag("home-hero-primary-action")
        rule.waitUntil(10_000) { runCatching { hero.assertIsFocused(); true }.getOrDefault(false) }

        press(Key.DirectionUp)
        rule.onNodeWithText("精选").assertIsFocused()
        press(Key.DirectionLeft)
        rule.onNodeWithTag("tv-settings-action").assertIsFocused()
        press(Key.DirectionCenter)
        rule.waitUntil(10_000) {
            model.page == Page.SETTINGS &&
                rule.onAllNodesWithTag("settings-server-address").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("settings-group:connection").assertIsFocused()

        repeat(5) { press(Key.DirectionDown) }
        val help = rule.onNodeWithTag("settings-group:help")
        rule.waitUntil(10_000) { runCatching { help.assertIsFocused(); true }.getOrDefault(false) }
        help.assertIsFocused()
        press(Key.DirectionCenter)
        rule.waitUntil(10_000) { model.settingsDestination.target == SettingsTarget.UPDATES }

        val homeBookmark = model.focusCoordinator.last(Page.HOME.name)
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        rule.waitUntil(10_000) { model.page == Page.HOME }
        assertEquals("Settings must not clear the caller's Home focus bookmark", homeBookmark,
            model.focusCoordinator.last(Page.HOME.name))
        rule.waitUntil(10_000) { runCatching { hero.assertIsFocused(); true }.getOrDefault(false) }

        press(Key.DirectionUp)
        rule.onNodeWithText("精选").assertIsFocused()
        press(Key.DirectionLeft)
        rule.onNodeWithTag("tv-settings-action").assertIsFocused()
        press(Key.DirectionCenter)
        rule.waitUntil(10_000) {
            model.page == Page.SETTINGS &&
                model.settingsDestination.target == SettingsTarget.SERVER_CONNECTION &&
                rule.onAllNodesWithTag("settings-server-address").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("settings-group:connection").assertIsFocused()
        rule.onNodeWithTag("settings-server-address").assertIsDisplayed()
    }

    @Test fun unconfiguredHomeHasOneConnectionActionAndHelpfulNonFocusableGuidance() {
        // This opted-in UI test uses its own empty in-memory Room database, independent of other
        // test classes' synthetic history and cached library items.
        rule.waitUntil(10_000) {
            val snapshot = model.repo.library.snapshot
            snapshot.ready && snapshot.records.isEmpty() && snapshot.history().isEmpty() &&
                model.history().isEmpty() && model.continueWatching().isEmpty()
        }
        rule.runOnUiThread {
            model.serverAddress = ""
            model.navigate(Page.HOME)
        }
        rule.waitUntil(10_000) {
            model.page == Page.HOME &&
                model.connectionState == ConnectionState.Unconfigured &&
                rule.onAllNodesWithTag("home-hero-primary-action").fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()
        assertTrue(model.repo.library.snapshot.ready)
        assertTrue(model.repo.library.snapshot.records.isEmpty())
        assertTrue(model.history().isEmpty())
        assertTrue(model.continueWatching().isEmpty())

        rule.onAllNodesWithText("打开连接设置").assertCountEquals(1)
        rule.onNodeWithTag("home-hero-primary-action").assertTextContains("打开连接设置")
        rule.onNodeWithText("暂无点播源").assertDoesNotExist()
        rule.onNodeWithTag("home-empty-primary").assertDoesNotExist()
        rule.onNodeWithTag("home-unconfigured-guidance").assertIsDisplayed()
        rule.onNodeWithText("第一次使用").assertIsDisplayed()
        rule.onNodeWithText("连接后，就能在这里找片、选集和继续观看。").assertIsDisplayed()
        rule.onNodeWithText("在「设置 → 连接服务」填写你的 LibreTV 服务地址，再选择「连接 / 刷新」。")
            .assertIsDisplayed()
        captureIfRequested("home-unconfigured-first-run")
    }

    @Test fun firstConnectionTaskStartsWithoutAStoredServer() {
        rule.runOnUiThread { model.navigate(Page.HOME) }
        rule.waitUntil(10_000) { model.page == Page.HOME }
        captureIfRequested("home-no-configured-source")
        rule.runOnUiThread {
            model.serverAddress = ""
            model.navigate(Page.SETTINGS)
        }
        rule.waitUntil(10_000) {
            model.page == Page.SETTINGS &&
                rule.onAllNodesWithTag("settings-server-address").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(model.serverAddress.isBlank())
        rule.onNodeWithTag("settings-group:connection").assertIsFocused()
        rule.onNodeWithText("连接 / 刷新").assertIsDisplayed()
        rule.onNodeWithText("https://your-libretv.example").assertExists()
        captureIfRequested("settings-first-connection")
    }
}
