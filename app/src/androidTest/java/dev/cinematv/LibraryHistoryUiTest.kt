package dev.cinematv

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.cinematv.data.MediaItem
import dev.cinematv.data.TvSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class)
class LibraryHistoryUiTest {
    @get:Rule val rule = createAndroidComposeRule<TvTestActivity>()

    @Test
    fun completedItemsStayInHistoryButNotContinueAndOpenDetails() {
        val model = ViewModelProvider(rule.activity)[CinemaViewModel::class.java]
        val token = UUID.randomUUID().toString()
        fun item(id: String, title: String) = MediaItem(
            id = "$id-$token",
            title = "$title $token",
            source = TvSource("history-fixture", "Synthetic local fixture", "http://127.0.0.1/$token/source"),
            episodes = listOf("http://127.0.0.1/$token/episode.mp4"),
            episodeIds = listOf("episode-$token"),
            playlistKnown = true,
        )
        val completed = item("completed", "Completed history fixture")
        val unfinished = item("unfinished", "Unfinished history fixture")
        runBlocking {
            model.repo.library.initialize()
            model.repo.library.cacheItem(completed)
            model.repo.library.cacheItem(unfinished)
            model.repo.library.saveProgress(completed, 96_000L, 0, 100_000L)
            model.repo.library.saveProgress(unfinished, 42_000L, 0, 100_000L)
        }
        rule.runOnIdle { model.navigate(Page.LIBRARY) }
        rule.waitUntil(10_000) {
            model.history().any { it.id == completed.id } &&
                model.continueWatching().any { it.id == unfinished.id }
        }
        rule.runOnIdle {
            assertFalse(model.continueWatching().any { it.id == completed.id })
            assertTrue(model.history().any { it.id == completed.id })
        }

        // All shows the actionable unfinished rail without adding a duplicate full history rail.
        rule.onNodeWithContentDescription(completed.title).assertDoesNotExist()
        rule.onNodeWithContentDescription(unfinished.title).assertExists()

        val historyFilter = rule.onNodeWithText("观看历史")
        historyFilter.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        historyFilter.assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        val completedCard = rule.onNodeWithContentDescription(completed.title)
        completedCard.assertIsDisplayed()
        rule.onNodeWithText("已看完", useUnmergedTree = true).assertIsDisplayed()

        completedCard.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        completedCard.performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitUntil(10_000) { model.page == Page.DETAIL && model.selected?.id == completed.id }
    }
}
