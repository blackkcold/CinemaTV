package dev.cinematv

import androidx.activity.ComponentActivity
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.cinematv.ui.tv.focus.awaitFocus
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DialogFocusRetryTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun retriesUntilTargetIsAttachedAndDoesNotThrowWhenMissing() {
        val target = FocusRequester()
        val missing = FocusRequester()
        val results = mutableStateMapOf<String, Boolean>()
        var attached by mutableStateOf(false)
        compose.setContent {
            if (attached) {
                Box(Modifier.size(48.dp).focusRequester(target).focusable().testTag("retry-target"))
            }
            LaunchedEffect(Unit) {
                launch {
                    withFrameNanos { }
                    withFrameNanos { }
                    attached = true
                }
                results["delayed"] = awaitFocus(target, maxFrames = 8)
                results["missing"] = awaitFocus(missing, maxFrames = 2)
            }
        }
        compose.waitUntil(10_000) { results["delayed"] != null && results["missing"] != null }
        assertEquals(true, results["delayed"])
        assertEquals(false, results["missing"])
        compose.onNodeWithTag("retry-target").assertIsFocused()
    }
}
