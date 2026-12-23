package dev.cinematv

import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.cinematv.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MobileLibraryCatalogControlsTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    @Test fun unconfiguredCatalogNeverRequestsUpstream() = metadataBoundary(rule, rule.activity)
    @Test fun browseAndSearchLoadMore() = catalogControls(rule, rule.activity, false)
    @Test fun partialThenExpiredPage() = catalogControls(rule, rule.activity, false, expired = true)
    @Test fun cleanupCancelBackConfirmAndStatusRemoval() = libraryControls(rule, rule.activity, false)
}

@RunWith(AndroidJUnit4::class)
class TvLibraryCatalogControlsTest {
    val rule = createAndroidComposeRule<TvTestActivity>()
    @get:Rule val rules = org.junit.rules.RuleChain.outerRule(TvTestLibraryIsolationRule()).around(rule)
    @Test fun unconfiguredCatalogNeverRequestsUpstream() = metadataBoundary(rule, rule.activity)
    @Test fun browseAndSearchLoadMore() = catalogControls(rule, rule.activity, true)
    @Test fun partialThenExpiredPage() = catalogControls(rule, rule.activity, true, expired = true)
    @Test fun discoveryPagingPreservesCoverflowAndRemoteReturn() = discoveryCatalogControls(rule, rule.activity)
    @Test fun cleanupCancelBackConfirmAndStatusRemoval() = libraryControls(rule, rule.activity, true)
}

@OptIn(ExperimentalTestApi::class)
private fun activate(node: SemanticsNodeInteraction, tv: Boolean) {
    if (tv) {
        node.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        node.assertIsFocused()
        node.performKeyInput { pressKey(Key.DirectionCenter) }
    } else node.performClick()
}

/** Real screen controls, real VM and repository, only loopback synthetic BFF responses. */
@OptIn(ExperimentalTestApi::class)
private fun catalogControls(rule: ComposeContentTestRule, activity: ComponentActivity, tv: Boolean, expired: Boolean = false) {
    val model = ViewModelProvider(activity)[CinemaViewModel::class.java]
    UiFixtureServer(activity).use { server ->
        server.pagedCatalog = true
        server.catalogPartial = expired
        rule.runOnIdle {
            model.repo.configureServer(server.base)
            model.repo.configureMetadata(server.base, "offline-fixture-token")
            model.refreshCatalog()
            model.navigate(Page.MOVIES)
        }
        rule.waitUntil(15000) {
            model.page == Page.MOVIES && model.movieBrowse.pages == 1 && model.seriesBrowse.pages == 1 &&
                !model.movieBrowse.loading
        }
        rule.runOnIdle { assertEquals(2, model.browseMovies.size); assertTrue(model.movieBrowse.canLoadMore) }
        if (tv) {
            // Model changes can settle before the Compose page and its focus effects.
            // Wait passively for the actual page root and All filter focus before using D-pad.
            rule.waitUntil(5_000) {
                runCatching {
                    rule.onNodeWithTag("tv-page-movies").assertExists()
                    rule.onNodeWithText("全部").assertIsFocused()
                    true
                }.getOrDefault(false)
            }
            // The first row's title must fit before focus scrolls the grid. Paging
            // above the grid previously pushed every portrait caption below screen.
            val caption = rule.onNodeWithText("Paging fixture movie 0", useUnmergedTree = true)
            caption.assertIsDisplayed()
            val bounds = caption.getUnclippedBoundsInRoot()
            val viewport = rule.onRoot().getUnclippedBoundsInRoot()
            assertTrue("Initial portrait caption is clipped: $bounds outside $viewport", bounds.bottom <= viewport.bottom)
            rule.onNodeWithText("全部").assertIsFocused()
            rule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
            rule.onNodeWithContentDescription("Paging fixture movie 0").assertIsFocused()
            rule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
            rule.onNodeWithTag("catalog-more:false").assertIsFocused().assertIsDisplayed()
        }
        if (expired) {
            rule.onNodeWithText("来源快照尚未完整或为旧缓存", substring = true).assertExists()
            server.catalogExpired = true
        }
        if (tv) rule.onNodeWithTag("catalog-more:false").performKeyInput { pressKey(Key.DirectionCenter) }
        else activate(rule.onNodeWithText("加载更多"), false)
        if (expired) {
            rule.waitUntil(15000) { model.movieBrowse.restartRequired }
            rule.runOnIdle {
                assertTrue(model.movieBrowse.items.isEmpty())
                assertFalse(model.movieBrowse.canLoadMore)
            }
            rule.onNodeWithText("目录授权已过期或无效", substring = true).assertExists()
        } else {
            rule.waitUntil(15000) { model.movieBrowse.pages == 2 && !model.movieBrowse.loading }
            rule.runOnIdle { assertEquals(4, model.browseMovies.size); assertFalse(model.movieBrowse.canLoadMore) }
            if (tv) rule.onNodeWithText("本次加载结束").assertIsFocused()
            rule.runOnIdle { model.navigate(Page.SEARCH); model.query = "Paging fixture"; model.search() }
            rule.waitUntil(15000) {
                !model.busy && !model.searchLoading && !model.searchCatalogLoading &&
                    model.movieSearchBrowse.pages == 1 && model.seriesSearchBrowse.pages == 1
            }
            val before = model.results.size
            activate(rule.onNodeWithText("加载更多目录"), tv)
            rule.waitUntil(15000) {
                !model.busy && !model.searchLoading && !model.searchCatalogLoading &&
                    model.movieSearchBrowse.pages == 2 && model.seriesSearchBrowse.pages == 2 &&
                    model.results.size > before && model.results.any { it.title == "Paging fixture series 3" }
            }
            rule.runOnIdle {
                assertTrue("The second catalog page must reach visible search results", model.results.size > before)
                assertTrue("New series page content must be searchable", model.results.any { it.title == "Paging fixture series 3" })
                assertFalse(model.canLoadSearchCatalog)
            }
            if (tv) rule.onNodeWithText("本次加载结束").assertIsFocused()
            assertTrue(server.catalogRequests.any { it.contains("offset=2") && it.contains("query=Paging") })
        }
        rule.runOnIdle { model.repo.configureMetadata("", "") }
    }
}

/** Paging is reached with the remote, without shrinking or clipping side posters. */
@OptIn(ExperimentalTestApi::class)
private fun discoveryCatalogControls(rule: ComposeContentTestRule, activity: ComponentActivity) {
    val model = ViewModelProvider(activity)[CinemaViewModel::class.java]
    UiFixtureServer(activity).use { server ->
        server.pagedCatalog = true
        rule.runOnIdle {
            model.updateReducedMotion(true)
            model.repo.configureServer(server.base)
            model.repo.configureMetadata(server.base, "offline-fixture-token")
            model.refreshCatalog()
        }
        rule.waitUntil(15000) { model.movieBrowse.pages == 1 && model.seriesBrowse.pages == 1 && !model.movieBrowse.loading }
        rule.runOnIdle { model.navigate(Page.EXPLORE) }
        rule.onNodeWithContentDescription("Paging fixture movie 0").assertIsFocused()
        repeat(3) { rule.onRoot().performKeyInput { pressKey(Key.DirectionRight) } }
        rule.onNodeWithContentDescription("Paging fixture series 1").assertIsFocused()
        val rail = rule.onNodeWithTag("discovery-coverflow").getUnclippedBoundsInRoot()
        for (title in listOf("Paging fixture series 0", "Paging fixture series 1")) {
            val card = rule.onNodeWithContentDescription(title).assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue("Coverflow poster is vertically clipped: $card outside $rail", card.top >= rail.top && card.bottom <= rail.bottom)
            assertTrue("Portrait was height-constrained before its translucent layer: $card",
                (card.bottom - card.top).value >= (card.right - card.left).value * 1.5f - 1.5f)
        }
        rule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        rule.onNodeWithTag("catalog-panel-open").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        rule.onNodeWithTag("catalog-panel-close").assertIsFocused()
        PilotV2Evidence.capture(activity, "discovery-pagination", rule)
        rule.onNode(isDialog()).performKeyInput { pressKey(Key.DirectionDown) }
        rule.onNodeWithTag("catalog-more:false").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitUntil(15000) { model.movieBrowse.pages == 2 && !model.movieBrowse.loading }
        rule.onNodeWithTag("catalog-more:false").assertIsFocused()
        rule.onNode(isDialog()).performKeyInput { pressKey(Key.DirectionDown) }
        rule.onNodeWithTag("catalog-more:true").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitUntil(15000) { model.seriesBrowse.pages == 2 && !model.seriesBrowse.loading }
        rule.onNodeWithTag("catalog-more:true").assertIsFocused()
        rule.onNode(isDialog()).performKeyInput { pressKey(Key.DirectionUp); pressKey(Key.DirectionUp) }
        rule.onNodeWithTag("catalog-panel-close").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        rule.onNode(isDialog()).assertDoesNotExist()
        rule.onNodeWithTag("catalog-panel-open").assertIsFocused()
        rule.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
        // New movies were inserted before the selected series. Return to its key,
        // not the movie now occupying that series' previous numeric position.
        rule.onNodeWithContentDescription("Paging fixture series 1").assertIsFocused()
        rule.onRoot().performKeyInput { pressKey(Key.DirectionDown); pressKey(Key.DirectionCenter) }
        rule.onNodeWithTag("catalog-panel-close").assertIsFocused()
        Espresso.onView(androidx.test.espresso.matcher.ViewMatchers.isRoot())
            .inRoot(androidx.test.espresso.matcher.RootMatchers.isDialog())
            .perform(androidx.test.espresso.action.ViewActions.pressBack())
        rule.waitForIdle()
        rule.onNode(isDialog()).assertDoesNotExist()
        rule.onNodeWithTag("catalog-panel-open").assertIsFocused()
        rule.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
        rule.onNodeWithContentDescription("Paging fixture series 1").assertIsFocused()
        rule.runOnIdle { model.repo.configureMetadata("", "") }
    }
}

@OptIn(ExperimentalTestApi::class)
private fun libraryControls(rule: ComposeContentTestRule, activity: ComponentActivity, tv: Boolean) {
    val model = ViewModelProvider(activity)[CinemaViewModel::class.java]
    UiFixtureServer(activity).use { server ->
        fun remote(key: Key) {
            val dialogOpen = rule.onAllNodes(isDialog()).fetchSemanticsNodes().isNotEmpty()
            val target = if (dialogOpen) rule.onNode(isDialog()) else rule.onRoot()
            target.performKeyInput { pressKey(key) }
        }
        val item = MediaItem("cleanup-${server.base}", "Cleanup fixture", isTv = true, seasonNumber = 1,
            source = TvSource("cleanup", "Offline fixture", "${server.base}/provider"),
            episodes = listOf("${server.base}/stream.mp4?episode=0", "${server.base}/stream.mp4?episode=1"),
            playlistKnown = true, poster = server.poster, backdrop = server.backdrop(0))
        server.registerDetail(item)
        runBlocking {
            model.repo.library.initialize()
            model.repo.library.cacheItem(item)
            model.repo.library.saveProgress(item, 12000, 0, 90000)
            model.repo.library.saveProgress(item, 23000, 1, 90000)
            model.repo.setLibraryStatus(item, LibraryStatus.WATCHING)
            if (!model.repo.isFavorite(item)) model.repo.toggleFavorite(item)
        }
        rule.runOnIdle { model.repo.configureServer(server.base); model.navigate(Page.LIBRARY) }
        val trigger = if (tv) "清空全部观看历史" else "清空全部观看记录"
        val title = "$trigger？"
        fun openConfirmation() {
            activate(rule.onNodeWithText(trigger).performScrollTo(), tv)
            rule.onNodeWithText(title).assertExists()
            if (tv) rule.onNodeWithText("取消").assertIsFocused()
        if (tv) PilotV2Evidence.capture(activity, "history-cleanup-confirm", rule)
        }
        fun assertPreserved() = rule.runOnIdle {
            assertEquals(12000L, model.repo.library.snapshot.progress(item, 0)!!.positionMs)
            assertEquals(23000L, model.repo.library.snapshot.progress(item, 1)!!.positionMs)
            assertTrue(model.repo.isFavorite(item))
            assertEquals(LibraryStatus.WATCHING, model.repo.libraryStatus(item))
        }
        openConfirmation()
        activate(rule.onNodeWithText("取消"), tv)
        rule.onNodeWithText(title).assertDoesNotExist()
        assertPreserved()
        if (tv) rule.onNodeWithText(trigger).assertIsFocused()
        openConfirmation()
        // The dialog has a separate Android window; target it rather than the unfocused Activity.
        Espresso.onView(androidx.test.espresso.matcher.ViewMatchers.isRoot())
            .inRoot(androidx.test.espresso.matcher.RootMatchers.isDialog())
            .perform(androidx.test.espresso.action.ViewActions.pressBack())
        rule.waitForIdle()
        rule.onNodeWithText(title).assertDoesNotExist()
        assertPreserved()
        if (tv) rule.onNodeWithText(trigger).assertIsFocused()

        // Removing a status must preserve the independent favorite and BOTH episode checkpoints.
        rule.runOnIdle { model.open(item) }
        rule.waitUntil(15000) { !model.busy && model.selected?.id == item.id }
        if (tv) {
            // Follow the visible action row into More, then use the dialog's real D-pad path.
            // The status control is below the first viewport of the lazy dialog list.
            rule.onNodeWithTag("detail-play").assertIsFocused()
            val more = rule.onNodeWithTag("detail-more")
            repeat(8) {
                if (runCatching { more.assertIsFocused(); true }.getOrDefault(false)) return@repeat
                remote(Key.DirectionRight)
            }
            more.assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
            rule.waitUntil(5_000) {
                runCatching { rule.onNodeWithText("返回详情").assertIsFocused(); true }.getOrDefault(false)
            }
            val status = rule.onNodeWithText("片库状态")
            var reachedStatus = false
            repeat(12) {
                if (runCatching { status.assertIsFocused(); true }.getOrDefault(false)) {
                    reachedStatus = true
                } else if (!reachedStatus) {
                    remote(Key.DirectionDown)
                    rule.waitForIdle()
                }
            }
            assertTrue("The lazy More dialog must expose library status through D-pad traversal", reachedStatus)
            status.assertIsFocused()
                .performKeyInput { pressKey(Key.DirectionCenter) }
            rule.waitUntil(5_000) {
                runCatching { rule.onNodeWithText("取消").assertIsFocused(); true }.getOrDefault(false)
            }
        }
        val remove = rule.onNodeWithText(if (tv) "移除片库状态" else "移除片库状态（保留收藏和进度）")
        if (tv) {
            remote(Key.DirectionUp)
            remove.assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        } else activate(remove.performScrollTo(), false)
        rule.waitUntil(15000) { !model.hasLibraryStatus(item) }
        rule.runOnIdle {
            assertTrue(model.repo.isFavorite(item))
            assertEquals(12000L, model.repo.library.snapshot.progress(item, 0)!!.positionMs)
            assertEquals(23000L, model.repo.library.snapshot.progress(item, 1)!!.positionMs)
        }
        // Restore status before clear to independently verify clear preserves it.
        runBlocking { model.repo.setLibraryStatus(item, LibraryStatus.WATCHED) }
        Espresso.pressBack()
        rule.waitForIdle()
        rule.runOnIdle { assertEquals(Page.LIBRARY, model.page) }
        openConfirmation()
        activate(rule.onNodeWithText(if (tv) "永久清空" else "确认清空"), tv)
        rule.waitUntil(15000) { model.history().isEmpty() }
        rule.runOnIdle {
            assertNull(model.repo.library.snapshot.progress(item, 0))
            assertNull(model.repo.library.snapshot.progress(item, 1))
            assertTrue(model.repo.isFavorite(item))
            assertEquals(LibraryStatus.WATCHED, model.repo.libraryStatus(item))
        }
        rule.onNodeWithText(title).assertDoesNotExist()
        rule.onNodeWithText(trigger).assertDoesNotExist()
        if (tv) rule.onNodeWithText("全部").assertIsFocused()
        else rule.onNodeWithText("继续观看").assertDoesNotExist()

        // A new checkpoint must restore the controls without navigating away. This
        // catches stale lazy content in both directions, not just after confirmation.
        runBlocking { model.repo.library.saveProgress(item, 34000, 1, 90000) }
        if (tv) {
            // Clear restores All and scrolls the header out of lazy composition.
            // Follow the remote path to reveal it; performScrollTo cannot locate an
            // uncomposed button. Focus also proves the new history reached the UI.
            rule.onNodeWithText("全部").assertIsFocused().performKeyInput { pressKey(Key.DirectionUp) }
            rule.onNodeWithText("管理观看记录").assertIsFocused()
            remote(Key.DirectionDown)
            rule.onNodeWithText(trigger).assertIsFocused()
        }
        openConfirmation()
        activate(rule.onNodeWithText("取消"), tv)
        rule.onNodeWithText(title).assertDoesNotExist()
        rule.runOnIdle {
            assertEquals(Page.LIBRARY, model.page)
            assertNull(model.repo.library.snapshot.progress(item, 0))
            assertEquals(34000L, model.repo.library.snapshot.progress(item, 1)!!.positionMs)
            assertTrue(model.repo.isFavorite(item))
            assertEquals(LibraryStatus.WATCHED, model.repo.libraryStatus(item))
        }
        openConfirmation()
        activate(rule.onNodeWithText(if (tv) "永久清空" else "确认清空"), tv)
        rule.waitUntil(15000) { model.history().isEmpty() }
        rule.onNodeWithText(title).assertDoesNotExist()
        rule.onNodeWithText(trigger).assertDoesNotExist()
        if (tv) rule.onNodeWithText("全部").assertIsFocused()
        else rule.onNodeWithText("继续观看").assertDoesNotExist()
        rule.runOnIdle {
            assertNull(model.repo.library.snapshot.progress(item, 0))
            assertNull(model.repo.library.snapshot.progress(item, 1))
            assertTrue(model.repo.isFavorite(item))
            assertEquals(LibraryStatus.WATCHED, model.repo.libraryStatus(item))
        }
    }
}

private fun metadataBoundary(rule: ComposeContentTestRule, activity: ComponentActivity) {
    val model = ViewModelProvider(activity)[CinemaViewModel::class.java]
    UiFixtureServer(activity).use { server ->
        rule.runOnIdle {
            model.repo.configureServer(server.base)
            model.repo.configureMetadata("", "")
            model.refreshCatalog()
            model.navigate(Page.MOVIES)
        }
        rule.waitUntil(15000) { model.movieBrowse.nextOffset == null && model.seriesBrowse.nextOffset == null }
        assertFalse(server.requests.any { it.startsWith("/api/douban") })
        val requestsBefore = server.requests.toList()
        runBlocking { model.repo.recommend() }
        assertEquals("No configured metadata catalog must never trigger an upstream request", requestsBefore, server.requests.toList())
        server.homeCatalog = true
        rule.runOnIdle { model.repo.configureMetadata(server.base, "offline-fixture-token") }
        val items = runBlocking { model.repo.recommend() }
        assertEquals(24, items.size)
        assertTrue(items.all { it.ratingSource == "Synthetic" && it.catalogProvider == "synthetic" })
        assertTrue(server.requests.any { it.startsWith("/v1/catalog?") })
        assertFalse(server.requests.any { it.startsWith("/api/douban") })
        rule.runOnIdle { model.repo.configureMetadata("", "") }
    }
}
