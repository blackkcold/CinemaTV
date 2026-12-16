package dev.cinematv.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class)
class TvPlayerProgressCompositionTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun oneSecondTickUpdatesHudLeavesWithoutRecomposingPlayerShell() {
        val position = mutableLongStateOf(0L)
        val duration = mutableLongStateOf(0L)
        val shellCompositions = AtomicInteger()
        val seekDeltas = mutableListOf<Long>()

        rule.setContent {
            SideEffect { shellCompositions.incrementAndGet() }
            Column(Modifier.width(700.dp)) {
                BasicText("player shell", Modifier.testTag("player-shell"))
                PlaybackTimeReadout(position, duration)
                PlaybackProgressControl(position, duration, sessionKey = 7L, onSeek = { seekDeltas.add(it) })
            }
        }
        rule.waitForIdle()
        val initialShellCompositions = shellCompositions.get()
        assertTrue("The player shell must have composed before the tick.", initialShellCompositions > 0)
        rule.onNodeWithTag("player-shell").assertExists()
        rule.onNodeWithText("00:00:00").assertExists()
        val progressNode = rule.onNodeWithContentDescription("播放进度")
        progressNode.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        progressNode.assertIsFocused()

        // The initially unknown duration becomes available without re-running the shell.
        rule.runOnIdle { duration.longValue = 70_000L }
        rule.waitForIdle()
        assertEquals(initialShellCompositions, shellCompositions.get())
        rule.onNodeWithText("00:00:00 / 00:01:10").assertExists()
        assertEquals("00:00:00 / 00:01:10",
            progressNode.fetchSemanticsNode().config[SemanticsProperties.StateDescription])
        progressNode.assertIsFocused()

        progressNode.performKeyInput { pressKey(Key.DirectionLeft) }
        progressNode.performKeyInput { pressKey(Key.DirectionRight) }
        assertEquals(listOf(-10_000L, 10_000L), seekDeltas)
        progressNode.assertIsFocused()

        // One playback tick changes only the time/progress leaves and keeps focus and semantics live.
        rule.runOnIdle { position.longValue = 1_000L }
        rule.waitForIdle()

        assertEquals("The parent player composition must not subscribe to the one-second tick.",
            initialShellCompositions, shellCompositions.get())
        rule.onNodeWithText("00:00:01 / 00:01:10").assertExists()
        assertEquals("00:00:01 / 00:01:10",
            progressNode.fetchSemanticsNode().config[SemanticsProperties.StateDescription])
        progressNode.assertIsFocused()
        progressNode.performKeyInput { pressKey(Key.DirectionLeft) }
        progressNode.performKeyInput { pressKey(Key.DirectionRight) }
        assertEquals(listOf(-10_000L, 10_000L, -10_000L, 10_000L), seekDeltas)
        progressNode.assertIsFocused()

        rule.runOnIdle { position.longValue = 2_000L }
        rule.waitForIdle()
        assertEquals(initialShellCompositions, shellCompositions.get())
        rule.onNodeWithText("00:00:02 / 00:01:10").assertExists()
        assertEquals("00:00:02 / 00:01:10",
            progressNode.fetchSemanticsNode().config[SemanticsProperties.StateDescription])
        progressNode.assertIsFocused()
        progressNode.performKeyInput { pressKey(Key.DirectionLeft) }
        progressNode.performKeyInput { pressKey(Key.DirectionRight) }
        assertEquals(listOf(-10_000L, 10_000L, -10_000L, 10_000L, -10_000L, 10_000L), seekDeltas)
        progressNode.assertIsFocused()
    }
}
