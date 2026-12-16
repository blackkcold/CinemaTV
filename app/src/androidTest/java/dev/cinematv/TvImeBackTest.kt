package dev.cinematv

import android.view.KeyEvent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.input.key.Key
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** First Back leaves the editor/IME; the second Back follows the route rule. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class TvImeBackTest {
    @get:Rule val rule = createAndroidComposeRule<TvTestActivity>()

    @Test fun twoSystemBacksLeaveSearchAfterEditing() {
        rule.runOnIdle { rule.activity.model.navigate(Page.SEARCH) }
        rule.waitForIdle()
        val editor = rule.onNodeWithTag("search-field-shell")
        rule.waitUntil(10_000) {
            rule.activity.hasWindowFocus() &&
                rule.onAllNodesWithTag("search-field-shell").fetchSemanticsNodes().isNotEmpty()
        }
        editor.assertIsDisplayed()
        editor.requestFocus()
        rule.waitUntil(10_000) { runCatching { editor.assertIsFocused(); true }.getOrDefault(false) }
        editor.performKeyInput { pressKey(Key.DirectionCenter) }
        val view = rule.activity.window.decorView
        fun imeVisible() = ViewCompat.getRootWindowInsets(view)
            ?.isVisible(WindowInsetsCompat.Type.ime()) == true
        fun awaitIme(expected: Boolean, stage: String) {
            runCatching { rule.waitUntil(10_000) { imeVisible() == expected } }.onFailure { timeout ->
                val editorFocused = runCatching { editor.assertIsFocused(); true }.getOrDefault(false)
                val windowState = rule.runOnUiThread {
                    val insets = ViewCompat.getRootWindowInsets(view)
                    "windowFocus=${view.hasWindowFocus()}, imeVisible=${insets?.isVisible(WindowInsetsCompat.Type.ime())}, insets=$insets"
                }
                throw AssertionError("IME visibility timed out at $stage; editorFocused=$editorFocused; $windowState", timeout)
            }
        }
        awaitIme(expected = true, stage = "after editor Center")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        awaitIme(expected = false, stage = "after first system Back")
        // Let the IME window finish dismissing before the next system Back.
        Thread.sleep(500)
        rule.waitForIdle()
        assertEquals("First Back must not leave SEARCH", Page.SEARCH, rule.activity.model.page)
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        rule.waitForIdle()
        assertEquals("Second Back must return HOME", Page.HOME, rule.activity.model.page)
    }
}
