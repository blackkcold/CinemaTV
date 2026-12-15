package dev.cinematv

import android.content.res.Configuration
import android.graphics.BitmapFactory
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import androidx.test.platform.app.InstrumentationRegistry

/** Runs on a phone emulator; true Android TV QA is a separate device matrix. */
@RunWith(AndroidJUnit4::class)
class MobileNavigationSmokeTest {
    private val composeRule = createAndroidComposeRule<MainActivity>()
    private val isolatedPreferences = object : ExternalResource() {
        override fun before() {
            val settings = InstrumentationRegistry.getInstrumentation().targetContext
                .getSharedPreferences("cinema_settings", 0)
            check(settings.edit().clear().commit())
        }
    }
    @get:Rule val activityRules: RuleChain = RuleChain.outerRule(isolatedPreferences).around(composeRule)
    private val rule get() = composeRule

    @Test fun launcherAndCenteredTvBannerArePackaged() {
        assertNotNull(rule.activity.packageManager.getLaunchIntentForPackage(rule.activity.packageName))
        val bitmap = BitmapFactory.decodeResource(rule.activity.resources, R.drawable.tv_banner)
        assertNotNull(bitmap)
        assertEquals(320, bitmap.width)
        assertEquals(180, bitmap.height)
    }

    @Test fun portraitPhoneOpensAndNavigatesViaTouch() {
        assertEquals(Configuration.ORIENTATION_PORTRAIT,
            rule.activity.resources.configuration.orientation)
        rule.onNodeWithContentDescription("打开搜索").performClick()
        rule.onNodeWithText("搜索影视").assertExists()
        rule.onNodeWithContentDescription("打开设置").performClick()
        rule.onNodeWithText("CinemaTV 设置").assertExists()
        rule.onNodeWithText("LibreTV 服务器").assertExists()
        rule.onNodeWithTag("mobile-settings-connection-summary").assertDoesNotExist()
        rule.onNodeWithTag("mobile-settings-group:playback").performClick()
        rule.onNodeWithText("播放与换源").assertExists()
        rule.onNodeWithText("自动尝试其他来源").assertExists()
        rule.onNodeWithTag("mobile-smart-playback-current-choice")
            .assertTextContains("当前选择：自动尝试其他来源")
        rule.onNodeWithText("如果当前来源无法播放，应用会先确认其他来源是否对应同一作品和集数，再自动尝试；播放开始后，只会自动使用你已确认过的对应来源。")
            .assertDoesNotExist()
    }

    @Test fun sourceSubscriptionsOpenAndReturnToSettingsByButtonOrBack() {
        rule.onNodeWithContentDescription("打开设置").performClick()
        rule.onNodeWithTag("mobile-settings-group:sources").performClick()
        rule.onNodeWithTag("mobile-settings-target:source_list_subscriptions").performClick()
        rule.onNodeWithTag("source-subscriptions-open").performScrollTo().performClick()
        rule.onNodeWithTag("source-subscriptions-dialog").assertIsDisplayed()
        rule.onNodeWithTag("source-subscriptions-close").performClick()
        rule.onNodeWithTag("source-subscriptions-dialog").assertDoesNotExist()
        rule.onNodeWithTag("source-subscriptions-open").performScrollTo().performClick()
        rule.onNodeWithTag("source-subscriptions-dialog").assertIsDisplayed()
        Espresso.pressBack()
        rule.onNodeWithTag("source-subscriptions-dialog").assertDoesNotExist()
        rule.onNodeWithText("CinemaTV 设置").assertExists()
    }

    @Test fun settingsFromSearchReturnsToSearch() {
        rule.onNodeWithContentDescription("打开搜索").performClick()
        rule.onNodeWithText("搜索影视").assertExists()
        rule.onNodeWithContentDescription("打开设置").performClick()
        rule.onNodeWithTag("mobile-settings-group:connection").assertExists()
        rule.onNodeWithText("← 返回").performClick()
        rule.onNodeWithText("搜索影视").assertExists()
    }

    @Test fun emptyLivePageOpensItsM3uSetupAndReturnsToLive() {
        rule.onNodeWithContentDescription("打开直播").performClick()
        rule.onNodeWithText("直播电视").assertIsDisplayed()
        rule.onNodeWithTag("mobile-live-add-subscription").performClick()
        rule.onNodeWithText("M3U 订阅 URL").assertExists()
        rule.onNodeWithText("← 返回").performClick()
        rule.onNodeWithText("直播电视").assertIsDisplayed()
        rule.onNodeWithTag("mobile-live-add-subscription").assertExists()
    }
}
