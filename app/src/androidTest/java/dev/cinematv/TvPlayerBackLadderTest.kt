package dev.cinematv

import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.cinematv.data.MediaItem
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The player's Back ladder is local to the player: its panel, then its controls, then
 * the route it came from. Driven through the real system Back so the preview handler and
 * the activity dispatcher stay in the same order production uses.
 */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class)
class TvPlayerBackLadderTest {
    @get:Rule val rule = createAndroidComposeRule<TvTestActivity>()
    private lateinit var server: UiFixtureServer
    private val model get() = rule.activity.model
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    @Before fun connectFixture() {
        rule.waitUntil(10_000) { rule.activity.hasWindowFocus() }
        server = UiFixtureServer(InstrumentationRegistry.getInstrumentation().context).apply { homeCatalog = true }
        rule.runOnIdle {
            model.updateReducedMotion(true)
            model.repo.configureMetadata(server.base, "offline-fixture-token")
            model.serverAddress = server.base
            model.connect()
            model.navigate(Page.HOME)
        }
        rule.waitUntil(20_000) { model.authorized && model.featured.size == 24 }
        rule.waitForIdle()
    }

    @After fun closeFixture() {
        if (::server.isInitialized) server.close()
        // Quality and motion are persisted app settings; a later lane must start clean.
        rule.activity.getSharedPreferences("cinema_settings", 0).edit().clear().commit()
    }

    @Test fun backClosesThePanelThenHidesTheControlsThenLeavesThePlayer() {
        openPlayer()

        // Playing hides the controls after a pause of inactivity; pause so each Back step
        // is observable instead of racing the auto-hide timer.
        rule.onNodeWithText("暂停").assertIsFocused()
        dpad(Key.DirectionCenter)
        rule.onNodeWithText("播放").assertIsFocused()
        rule.waitForIdle()
        openAudioPanelRemotely()
        rule.onNodeWithText("自动选择").assertExists()

        back()
        rule.onNodeWithText("自动选择").assertDoesNotExist()
        rule.onNodeWithText("更多").assertIsFocused()
        assertEquals("Closing a panel must not leave the player", Page.PLAYER, model.page)

        back()
        rule.onNodeWithText("更多").assertDoesNotExist()
        assertEquals("Hiding the controls must not leave the player", Page.PLAYER, model.page)

        back()
        rule.onNodeWithText("更多").assertExists()
        assertEquals("Bringing the controls back must not leave the player", Page.PLAYER, model.page)

        back()
        rule.waitUntil(5_000) { model.page == Page.DETAIL }
    }

    @Test fun aHeldBackMovesTheLadderExactlyOneStep() {
        openPlayer()
        rule.onNodeWithText("暂停").assertIsFocused()
        dpad(Key.DirectionCenter)
        rule.onNodeWithText("播放").assertIsFocused()
        rule.waitForIdle()
        rule.onNodeWithText("更多").assertExists()

        // One physical press with repeats: the preview handler owns the whole gesture and
        // must not treat each repeat as a new Back.
        val down = SystemClock.uptimeMillis()
        instrumentation.sendKeySync(KeyEvent(down, down, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0))
        instrumentation.sendKeySync(KeyEvent(down, down, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 1))
        instrumentation.sendKeySync(KeyEvent(down, down, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 2))
        instrumentation.sendKeySync(KeyEvent(down, down, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, 0))
        rule.waitForIdle()

        assertEquals("A held Back hides the controls once", Page.PLAYER, model.page)
        rule.onNodeWithText("更多").assertDoesNotExist()
    }

    @Test fun playbackErrorKeepsFocusInRecoveryAndReturnsToSourceSearch() {
        val source = model.repo.sources().first { it.key == "fixture" && it.enabled }
        val token = java.util.UUID.randomUUID().toString()
        val broken = MediaItem(
            id = "broken-playback-$token",
            title = "Broken playback fixture",
            isTv = true,
            source = source,
            episodes = listOf("${server.base}/not-a-media-file/$token"),
            episodeIds = listOf("broken-episode-$token"),
            playlistKnown = true,
        )
        server.registerDetail(broken)
        runBlocking {
            model.repo.library.initialize()
            model.repo.library.cacheItem(broken)
            model.repo.library.saveProgress(broken, 5_000L, 0, 30_000L)
        }
        rule.runOnIdle { model.open(broken) }
        rule.waitUntil(15_000) {
            model.page == Page.DETAIL && model.selected?.id == broken.id &&
                !model.detailLoading && model.selected?.episodes?.singleOrNull() == broken.episodes.single()
        }
        rule.onNodeWithTag("detail-play").assertIsFocused()
        dpad(Key.DirectionCenter)
        rule.waitUntil(20_000) {
            model.page == Page.PLAYER && !model.failoverBusy &&
                model.failoverMessage.startsWith("无法确认同一集")
        }
        val retry = rule.onNodeWithText("重试播放")
        rule.waitUntil(5_000) { runCatching { retry.assertIsFocused(); true }.getOrDefault(false) }
        retry.assertIsFocused()
        rule.onNodeWithText("暂停").assertDoesNotExist()
        rule.onNodeWithText("更多").assertDoesNotExist()
        dpad(Key.DirectionLeft)
        retry.assertIsFocused()
        dpad(Key.DirectionRight)
        retry.assertIsFocused()
        dpad(Key.DirectionDown)
        rule.onNodeWithText("返回换源").assertIsFocused()
        dpad(Key.DirectionUp)
        retry.assertIsFocused()
        dpad(Key.DirectionDown)
        rule.onNodeWithText("返回换源").assertIsFocused()
        dpad(Key.DirectionCenter)

        rule.waitUntil(15_000) {
            model.page == Page.DETAIL && rule.onAllNodesWithTag("detail-source-search")
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("detail-source-search").assertIsFocused()
        rule.onNodeWithText("返回详情").assertExists()
        back()
        rule.waitUntil(5_000) {
            model.page == Page.DETAIL && runCatching { rule.onNodeWithText("换源").assertIsFocused(); true }
                .getOrDefault(false)
        }
        rule.onNodeWithText("换源").assertIsFocused()
        rule.runOnIdle {
            assertEquals("A failed, pre-frame playback attempt must keep the old checkpoint",
                5_000L, model.repo.library.snapshot.progress(broken, 0)?.positionMs)
        }
    }

    private fun openPlayer() {
        rule.runOnIdle { model.open(model.featured.first()) }
        rule.waitUntil(15_000) { model.page == Page.DETAIL && !model.busy }
        rule.onNodeWithText("▶ 立即播放").assertIsFocused()
        dpad(Key.DirectionCenter)
        rule.waitUntil(20_000) { model.page == Page.PLAYER && (model.selected?.durationMs ?: 0) > 0 }
        rule.waitForIdle()
    }

    private fun openAudioPanelRemotely() {
        repeat(3) { dpad(Key.DirectionRight) }
        rule.onNodeWithText("更多").assertIsFocused()
        dpad(Key.DirectionCenter)
        repeat(3) { dpad(Key.DirectionDown) }
        rule.onNodeWithText("音轨").assertIsFocused()
        dpad(Key.DirectionCenter)
    }

    private fun dpad(key: Key) {
        rule.onRoot().performKeyInput { pressKey(key) }
    }

    private fun back() {
        // sendKeyDownUpSync builds the up event with its own downTime, which the player's
        // RemoteBackPress ownership check must reject. A physical press shares one downTime.
        val down = SystemClock.uptimeMillis()
        instrumentation.sendKeySync(KeyEvent(down, down, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0))
        instrumentation.sendKeySync(KeyEvent(down, down, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, 0))
        rule.waitForIdle()
    }
}
