package dev.cinematv

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.cinematv.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Additional shared-dialog contracts, through the real TV root and remote. */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class)
class TvSharedDialogPilotTest {
    private val compose = createAndroidComposeRule<TvTestActivity>()
    @get:Rule val rules = RuleChain.outerRule(TvTestLibraryIsolationRule()).around(compose)
    private val model get() = compose.activity.model
    private fun enabled() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("pilotEvidence") == "true")
    }
    private fun key(key: Key) {
        val dialog = compose.onAllNodes(isDialog()).fetchSemanticsNodes().isNotEmpty()
        val code = when (key) {
            Key.DirectionUp -> KeyEvent.KEYCODE_DPAD_UP
            Key.DirectionDown -> KeyEvent.KEYCODE_DPAD_DOWN
            Key.DirectionLeft -> KeyEvent.KEYCODE_DPAD_LEFT
            Key.DirectionRight -> KeyEvent.KEYCODE_DPAD_RIGHT
            Key.DirectionCenter -> KeyEvent.KEYCODE_DPAD_CENTER
            Key.Back -> KeyEvent.KEYCODE_BACK
            else -> error("Unsupported remote key")
        }
        val inst = InstrumentationRegistry.getInstrumentation()
        inst.sendKeyDownUpSync(code)
        compose.waitForIdle()
        if (InstrumentationRegistry.getArguments().getString("pilotEvidence") == "true") {
            val focus = compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Focused, true))
                .fetchSemanticsNodes().map { node ->
                    val c = node.config
                    JSONObject().put("tag", if (c.contains(SemanticsProperties.TestTag)) c[SemanticsProperties.TestTag] else "")
                        .put("text", if (c.contains(SemanticsProperties.Text))
                            c[SemanticsProperties.Text].joinToString { it.text } else "")
                        .put("description", if (c.contains(SemanticsProperties.ContentDescription))
                            c[SemanticsProperties.ContentDescription].joinToString() else "")
                }
            val id = InstrumentationRegistry.getArguments().getString("runId")!!
            require(id.matches(Regex("[A-Za-z0-9_-]{1,80}")))
            val dir = File(compose.activity.getExternalFilesDir(null), "detail-pilot-v2").apply { mkdirs() }
            File(dir, "$id-key-focus.jsonl").appendText(JSONObject().put("key", key.toString())
                .put("page", model.page.name).put("dialog", dialog).put("focus", JSONArray(focus)).toString() + "\n")
        }
    }
    private fun shot(stage: String) = PilotV2Evidence.capture(compose.activity, stage, compose)
    private fun focused(node: SemanticsNodeInteraction): Boolean =
        runCatching { node.assertIsFocused(); true }.getOrDefault(false)
    private fun openNavigation(label: String, page: Page) {
        key(Key.DirectionUp)
        val target = compose.onNodeWithContentDescription("打开$label")
        repeat(12) { if (!focused(target)) key(Key.DirectionRight) }
        target.assertIsFocused()
        key(Key.DirectionCenter)
        compose.waitUntil(10000) { model.page == page }
        key(Key.DirectionDown)
    }

    @Test fun libraryReviewPreservesUnmatchedCheckpoint() {
        enabled()
        val old = MediaItem("review", "海岸旧片单", source = TvSource("review", "测试片库", "http://127.0.0.1/review"),
            isTv = true, episodes = listOf("http://127.0.0.1/old"), playlistKnown = true)
        runBlocking {
            model.repo.library.initialize()
            model.repo.library.saveProgress(old, 125000, 0, 1800000)
            model.repo.library.cacheItem(old.copy(seasonNumber = 1, episodes = listOf("http://127.0.0.1/new")))
        }
        compose.waitUntil(10000) { model.repo.library.snapshot.quarantinedProgress.isNotEmpty() }
        openNavigation("片库", Page.LIBRARY)
        val review = compose.onNodeWithText("管理观看记录")
        repeat(3) { if (!focused(review)) key(Key.DirectionUp) }
        review.assertIsFocused()
        key(Key.DirectionCenter)
        compose.onNodeWithTag("library-progress-review").assertIsDisplayed()
        compose.onNodeWithText("返回资料库").assertIsFocused()
        compose.onNode(hasText("海岸旧片单") and hasAnyAncestor(isDialog())).assertExists()
        shot("library-progress-review")
        key(Key.Back)
        compose.waitUntil(5000) { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag("library-progress-review").assertDoesNotExist()
        compose.onNodeWithText("管理观看记录").assertIsFocused()
        assertEquals(125000L, model.repo.library.snapshot.quarantinedProgress.single().progress.positionMs)
    }

    @Test fun searchFiltersPreserveQueryAndClearOnlyFilters() {
        enabled()
        compose.runOnUiThread { model.query = "深海来信" }
        openNavigation("搜索", Page.SEARCH)
        compose.onNodeWithTag("search-field-shell").assertExists()
        // The top filter action and the lower empty-results chip share a label.
        // The first is the type/year row's action and is above the empty-results chip.
        val filter = compose.onAllNodes(hasText("筛选…") and isFocused())
        key(Key.DirectionDown)
        fun filterFocused() = filter.fetchSemanticsNodes().isNotEmpty()
        if (!filterFocused()) key(Key.DirectionRight)
        if (!filterFocused()) key(Key.DirectionLeft)
        if (!filterFocused()) key(Key.DirectionUp)
        if (!filterFocused()) key(Key.DirectionRight)
        assertTrue("Filter entry must be reachable by remote", filterFocused())
        key(Key.DirectionCenter)
        compose.onNodeWithTag("search-filter-panel").assertIsDisplayed()
        compose.onNodeWithText("全部").assertIsFocused()
        shot("search-filters")
        key(Key.DirectionRight); key(Key.DirectionRight); key(Key.DirectionCenter)
        compose.waitUntil(5000) { model.searchFilters.isTv == true }
        shot("search-filters-selected")
        key(Key.Back)
        compose.onNodeWithTag("search-filter-panel").assertDoesNotExist()
        assertEquals("深海来信", model.query)
        assertEquals(true, model.searchFilters.isTv)
        compose.onNodeWithText("筛选 1 项").assertIsFocused()
        key(Key.DirectionCenter)
        compose.onNodeWithText("全部").assertIsFocused()
        // The neutral type clears only that dimension and leaves the query intact.
        key(Key.DirectionCenter)
        compose.waitUntil(5000) { model.searchFilters.isTv == null }
        key(Key.Back)
        assertEquals("深海来信", model.query)
        compose.runOnUiThread { model.updateSearchFilters(model.searchFilters.copy(year = "2025")) }
        compose.waitForIdle()
        compose.onNodeWithText("筛选 1 项").assertIsFocused()
        key(Key.DirectionCenter)
        compose.onNodeWithText("全部").assertIsFocused()
        key(Key.DirectionRight); key(Key.DirectionRight); key(Key.DirectionCenter)
        compose.waitUntil(5000) { model.searchFilters.isTv == true }
        compose.onNode(hasText("剧集") and hasAnyAncestor(isDialog())).assertIsFocused()
        key(Key.DirectionCenter)
        compose.waitUntil(5000) { model.searchFilters.isTv == null }
        assertEquals("2025", model.searchFilters.year)
        assertEquals("深海来信", model.query)
        key(Key.Back)
        // Traverse the real dialog rows and the complete tag row with the remote.
        compose.onNodeWithText("筛选 1 项").assertIsFocused()
        key(Key.DirectionCenter)
        fun dialogNode(label: String) = compose.onNode(hasText(label) and hasAnyAncestor(isDialog()))
        fun fullyVisible(label: String) {
            val node = dialogNode(label)
            node.assertIsFocused().assertIsDisplayed()
            val bounds = node.getUnclippedBoundsInRoot()
            val panel = compose.onNodeWithTag("search-filter-panel").getUnclippedBoundsInRoot()
            assertTrue("$label is clipped by the filter panel: $bounds / $panel",
                bounds.left >= panel.left && bounds.right <= panel.right &&
                    bounds.top >= panel.top && bounds.bottom <= panel.bottom)
        }
        fullyVisible("全部")
        key(Key.DirectionDown); fullyVisible("全部年份")
        fun readableYear(label: String) {
            val yearText = compose.onNode(hasText(label) and hasAnyAncestor(isDialog()), useUnmergedTree = true)
            val bounds = yearText.getUnclippedBoundsInRoot()
            assertTrue("$label must have visible width and height: $bounds",
                (bounds.right - bounds.left).value > 0 && (bounds.bottom - bounds.top).value > 0)
            val layouts = mutableListOf<TextLayoutResult>()
            yearText.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertEquals(1, layouts.size)
            val layout = layouts.single()
            assertTrue("$label must be readable without truncation", layout.size.width > 0 &&
                layout.size.height > 0 && !layout.didOverflowWidth && !layout.didOverflowHeight &&
                !layout.isLineEllipsized(0))
        }
        readableYear("全部年份"); readableYear("2025")
        key(Key.DirectionDown); fullyVisible("全部评分")
        key(Key.DirectionDown); fullyVisible("全部标签")
        for (label in listOf("热门", "悬疑", "科幻", "动画", "国产剧", "美剧")) {
            key(Key.DirectionRight); fullyVisible(label)
        }
        shot("search-filters-last-tag")
        key(Key.DirectionDown); dialogNode("完成").assertIsFocused().assertIsDisplayed()
        key(Key.DirectionCenter)
        compose.waitUntil(5000) { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText("筛选 1 项").assertIsFocused()
        assertEquals("2025", model.searchFilters.year)
        assertEquals("深海来信", model.query)
    }

    @Test fun pageEntryRemoteFocusTrace() {
        enabled()
        val trace = JSONArray()
        fun snapshot(route: Page, action: String) {
            val focused = compose.onAllNodes(
                SemanticsMatcher.expectValue(SemanticsProperties.Focused, true)
            ).fetchSemanticsNodes().map { node ->
                val c = node.config
                JSONObject().put("tag", if (c.contains(SemanticsProperties.TestTag)) c[SemanticsProperties.TestTag] else "")
                    .put("text", if (c.contains(SemanticsProperties.Text))
                        c[SemanticsProperties.Text].joinToString { it.text } else "")
                    .put("description", if (c.contains(SemanticsProperties.ContentDescription))
                        c[SemanticsProperties.ContentDescription].joinToString() else "")
            }
            trace.put(JSONObject().put("route", route.name).put("action", action).put("focus", JSONArray(focused)))
        }
        for (route in listOf(Page.LIBRARY, Page.SEARCH)) {
            compose.runOnUiThread { model.navigate(route); if (route == Page.SEARCH) model.query = "深海来信" }
            compose.waitForIdle()
            Thread.sleep(650)
            snapshot(route, "entry")
            val keys = if (route == Page.LIBRARY)
                listOf(Key.DirectionDown, Key.DirectionUp, Key.DirectionUp, Key.DirectionDown,
                    Key.DirectionRight, Key.DirectionLeft)
            else listOf(Key.DirectionDown) + List(6) { Key.DirectionRight } +
                listOf(Key.DirectionUp, Key.DirectionDown) + List(6) { Key.DirectionLeft }
            for (k in keys) {
                key(k)
                snapshot(route, when (k) {
                    Key.DirectionDown -> "down"
                    Key.DirectionUp -> "up"
                    Key.DirectionLeft -> "left"
                    Key.DirectionRight -> "right"
                    else -> k.toString()
                })
            }
        }
        val args = InstrumentationRegistry.getArguments()
        val id = args.getString("runId")!!
        require(id.matches(Regex("[A-Za-z0-9_-]{1,80}")))
        val dir = File(compose.activity.getExternalFilesDir(null), "detail-pilot-v2").apply { mkdirs() }
        File(dir, "$id-entry-focus.json").writeText(JSONObject()
            .put("sourceSha", args.getString("sourceSha")).put("apkSha256", args.getString("apkSha256"))
            .put("testApkSha256", args.getString("testApkSha256"))
            .put("method", "Direct route setup, then real D-pad only; no RequestFocus").put("trace", trace).toString(2))
        assertEquals(23, trace.length())
    }
}
