package dev.cinematv

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TvHomeExitWindowTest {
    @get:Rule val rule = createAndroidComposeRule<TvTestActivity>()

    @Test
    fun exitPromptIsVisibleOnlyDuringTheSecondBackWindow() {
        val model = ViewModelProvider(rule.activity)[CinemaViewModel::class.java]
        rule.mainClock.autoAdvance = false
        try {
            rule.runOnIdle {
                model.updateReducedMotion(true)
                model.navigate(Page.HOME)
            }
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            Espresso.pressBack()
            // The armed state is visible and its LaunchedEffect timer starts on this
            // committed frame. Measure the 2.2 s window from here, not from key dispatch.
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            val prompt = rule.onNodeWithTag("home-exit-confirmation")
            prompt.assertIsDisplayed()

            rule.mainClock.advanceTimeBy(2_199, ignoreFrameDuration = true)
            rule.waitForIdle()
            prompt.assertIsDisplayed()
            rule.mainClock.advanceTimeBy(2, ignoreFrameDuration = true)
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            prompt.assertDoesNotExist()
            assertFalse(rule.activity.isFinishing)
        } finally {
            rule.mainClock.autoAdvance = true
        }
    }
}
