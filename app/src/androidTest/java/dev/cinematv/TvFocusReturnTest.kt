package dev.cinematv

import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.cinematv.data.MediaItem
import dev.cinematv.data.TvSource
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Focus-return regressions on real pages: a dismissed dialog returns to its trigger,
 * leaving the player returns to the play action that opened it, and a player route
 * whose session disappeared still exposes one focused exit.
 */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class)
class TvFocusReturnTest {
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

    @Test fun libraryDialogBackReturnsFocusToItsTrigger() {
        val item = MediaItem("focus-return", "Focus fixture", isTv = true, seasonNumber = 1,
            source = TvSource("focus", "Offline fixture", "${server.base}/provider"),
            episodes = listOf("${server.base}/stream.mp4?episode=0"),
            playlistKnown = true, poster = server.poster, backdrop = server.backdrop(0))
        server.registerDetail(item)
        runBlocking {
            model.repo.library.initialize()
            model.repo.library.clearHistory()
            model.repo.library.cacheItem(item)
            model.repo.library.saveProgress(item, 12_000, 0, 90_000)
        }
        rule.runOnIdle { model.navigate(Page.LIBRARY) }
        rule.waitUntil(10_000) { model.history().isNotEmpty() }

        val trigger = rule.onNodeWithText("清空全部观看历史")
        trigger.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        trigger.assertIsFocused()
        trigger.performKeyInput { pressKey(Key.DirectionCenter) }
        rule.onNodeWithText("清空全部观看历史？").assertExists()
        rule.onNodeWithText("取消").assertIsFocused()

        back()
        rule.onNodeWithText("清空全部观看历史？").assertDoesNotExist()
        trigger.assertIsFocused()
        assertEquals("Closing a dialog must not navigate away from its page", Page.LIBRARY, model.page)
    }

    @Test fun playerBackReturnsFocusToThePlayAction() {
        openPlayer()
        rule.onNodeWithText("暂停").performClick()
        rule.waitForIdle()
        // Anchor a visible control surface before walking the ladder: the auto-hide
        // timer can already have fired while the first frame buffered.
        rule.onNodeWithText("音轨").assertExists().performClick()
        rule.onNodeWithText("自动选择").assertExists()

        // panel -> hidden controls -> shown and armed -> exit
        back()
        back()
        back()
        back()
        rule.waitUntil(5_000) { model.page == Page.DETAIL }
        rule.waitUntil(5_000) {
            runCatching {
                rule.onNodeWithTag("detail-play-action").assertIsFocused()
                true
            }.getOrDefault(false)
        }
        rule.onNodeWithTag("detail-play-action").assertIsFocused()
    }

    @Test fun missingSessionPlayerSurfaceFocusesItsOnlyAction() {
        openPlayer()
        rule.runOnIdle { model.playbackSession = null }
        rule.waitUntil(5_000) {
            rule.onAllNodesWithText("播放会话未就绪").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("返回").assertIsFocused()
        assertEquals(Page.PLAYER, model.page)
    }

    private fun openPlayer() {
        rule.runOnIdle { model.open(model.featured.first()) }
        rule.waitUntil(15_000) { model.page == Page.DETAIL && !model.busy }
        rule.onNodeWithText("▶ 立即播放").performClick()
        rule.waitUntil(20_000) { model.page == Page.PLAYER && (model.selected?.durationMs ?: 0) > 0 }
        rule.waitForIdle()
    }

    private fun back() {
        // A physical press shares one downTime; sendKeyDownUpSync does not and the
        // player's RemoteBackPress ownership check rejects its synthetic up event.
        val down = SystemClock.uptimeMillis()
        instrumentation.sendKeySync(KeyEvent(down, down, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0))
        instrumentation.sendKeySync(KeyEvent(down, down, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, 0))
        rule.waitForIdle()
    }
}
