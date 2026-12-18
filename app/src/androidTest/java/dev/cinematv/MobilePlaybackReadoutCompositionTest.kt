package dev.cinematv

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.cinematv.ui.mobile.MobilePlaybackElapsed
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MobilePlaybackReadoutCompositionTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun oneSecondTickUpdatesReadoutWithoutRecomposingShell() {
        val position = mutableLongStateOf(0L)
        val shellCompositions = AtomicInteger()
        rule.setContent {
            SideEffect { shellCompositions.incrementAndGet() }
            Column(Modifier.width(700.dp)) {
                androidx.compose.material3.Text("player shell", Modifier.testTag("mobile-player-shell"))
                MobilePlaybackElapsed(position)
            }
        }
        rule.waitForIdle()
        val initialShellCompositions = shellCompositions.get()
        assertTrue(initialShellCompositions > 0)
        rule.onNodeWithTag("mobile-player-shell").assertExists()
        rule.onNodeWithText("播放进度：0 秒").assertExists()

        rule.runOnIdle { position.longValue = 1_000L }
        rule.waitForIdle()
        assertEquals(initialShellCompositions, shellCompositions.get())
        rule.onNodeWithText("播放进度：1 秒").assertExists()
    }
}
