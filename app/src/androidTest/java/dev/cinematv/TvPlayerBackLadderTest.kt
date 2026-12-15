package dev.cinematv

import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.cinematv.data.MediaItem
import dev.cinematv.data.EpisodePlaybackAction
import dev.cinematv.data.TvSource
import dev.cinematv.playback.PlaybackRecoveryStage
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

/**
 * The player's Back ladder is local to the player: its panel, then its controls, then
 * the route it came from. Driven through the real system Back so the preview handler and
 * the activity dispatcher stay in the same order production uses.
 */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class)
class TvPlayerBackLadderTest {
    private val composeRule = createAndroidComposeRule<TvTestActivity>()
    private val isolatedPreferences = object : ExternalResource() {
        override fun before() {
            val settings = InstrumentationRegistry.getInstrumentation().targetContext
                .getSharedPreferences("cinema_settings", 0)
            check(settings.edit().clear().commit())
        }
    }
    @get:Rule val activityRules: RuleChain = RuleChain.outerRule(isolatedPreferences).around(composeRule)
    private val rule get() = composeRule
    private lateinit var server: UiFixtureServer
    private val model get() = rule.activity.model
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    @Before fun connectFixture() {
        rule.waitUntil(10_000) { rule.activity.hasWindowFocus() }
        server = UiFixtureServer(InstrumentationRegistry.getInstrumentation().context).apply { homeCatalog = true }
        rule.runOnIdle {
            // The preflight UI suite deliberately exercises MANUAL mode. Each player fixture
            // starts with an explicit recovery preference instead of inheriting that suite's state.
            model.updateSmartPlaybackPreference(dev.cinematv.playback.SmartPlaybackPreference.AUTO)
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

    @Test fun backClosesThePanelThenHidesTheControlsThenLeavesThePlayer() {
        openPlayer()

        // Playing hides the controls after a pause of inactivity; pause so each Back step
        // is observable instead of racing the auto-hide timer.
        rule.onNodeWithText("暂停").assertIsFocused()
        dpad(Key.DirectionCenter)
        rule.onNodeWithText("播放").assertIsFocused()
        rule.waitForIdle()
        openAudioPanelRemotely()
        rule.onNodeWithText("自动选择").assertExists()

        back()
        rule.onNodeWithText("自动选择").assertDoesNotExist()
        rule.onNodeWithText("更多").assertIsFocused()
        assertEquals("Closing a panel must not leave the player", Page.PLAYER, model.page)

        back()
        rule.onNodeWithText("更多").assertDoesNotExist()
        assertEquals("Hiding the controls must not leave the player", Page.PLAYER, model.page)

        back()
        rule.onNodeWithText("更多").assertExists()
        assertEquals("Bringing the controls back must not leave the player", Page.PLAYER, model.page)

        back()
        rule.waitUntil(5_000) { model.page == Page.DETAIL }
    }

    @Test fun aHeldBackMovesTheLadderExactlyOneStep() {
        openPlayer()
        rule.onNodeWithText("暂停").assertIsFocused()
        dpad(Key.DirectionCenter)
        rule.onNodeWithText("播放").assertIsFocused()
        rule.waitForIdle()
        rule.onNodeWithText("更多").assertExists()

        // One physical press with repeats: the preview handler owns the whole gesture and
        // must not treat each repeat as a new Back.
        val down = SystemClock.uptimeMillis()
        instrumentation.sendKeySync(KeyEvent(down, down, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0))
        instrumentation.sendKeySync(KeyEvent(down, down, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 1))
        instrumentation.sendKeySync(KeyEvent(down, down, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 2))
        instrumentation.sendKeySync(KeyEvent(down, down, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, 0))
        rule.waitForIdle()

        assertEquals("A held Back hides the controls once", Page.PLAYER, model.page)
        rule.onNodeWithText("更多").assertDoesNotExist()
    }

    @Test fun playbackErrorKeepsFocusInRecoveryAndReturnsToSourceSearch() {
        val source = model.repo.sources().first { it.key == "fixture" && it.enabled }
        val token = java.util.UUID.randomUUID().toString()
        val broken = MediaItem(
            id = "broken-playback-$token",
            title = "Broken playback fixture",
            isTv = true,
            source = source,
            episodes = listOf("${server.base}/not-a-media-file/$token"),
            episodeIds = listOf("broken-episode-$token"),
            playlistKnown = true,
        )
        server.registerDetail(broken)
        runBlocking {
            model.repo.library.initialize()
            model.repo.library.cacheItem(broken)
            model.repo.library.saveProgress(broken, 5_000L, 0, 30_000L)
        }
        rule.runOnIdle { model.open(broken) }
        rule.waitUntil(15_000) {
            model.page == Page.DETAIL && model.selected?.id == broken.id &&
                !model.detailLoading && model.selected?.episodes?.singleOrNull() == broken.episodes.single()
        }
        rule.onNodeWithTag("detail-play").assertIsFocused()
        dpad(Key.DirectionCenter)
        rule.waitUntil(20_000) {
            model.page == Page.PLAYER && !model.failoverBusy &&
                model.playbackRecovery.stage == PlaybackRecoveryStage.FAILED &&
                model.failoverMessage.contains("媒体格式无法确认") &&
                model.playbackSession?.url?.contains("not-a-media-file") == true
        }
        val retry = rule.onNodeWithText("重试播放")
        rule.waitUntil(5_000) { runCatching { retry.assertIsFocused(); true }.getOrDefault(false) }
        retry.assertIsFocused()
        rule.onNodeWithText("暂停").assertDoesNotExist()
        rule.onNodeWithText("更多").assertDoesNotExist()
        dpad(Key.DirectionLeft)
        retry.assertIsFocused()
        dpad(Key.DirectionRight)
        retry.assertIsFocused()
        dpad(Key.DirectionDown)
        rule.onNodeWithText("返回详情选片源").assertIsFocused()
        dpad(Key.DirectionUp)
        retry.assertIsFocused()
        dpad(Key.DirectionDown)
        rule.onNodeWithText("返回详情选片源").assertIsFocused()
        dpad(Key.DirectionCenter)

        rule.waitUntil(15_000) {
            model.page == Page.DETAIL && rule.onAllNodesWithTag("detail-source-search")
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("detail-source-search").assertIsFocused()
        rule.onNodeWithText("返回详情").assertExists()
        back()
        rule.waitUntil(5_000) {
            model.page == Page.DETAIL && runCatching { rule.onNodeWithText("换源").assertIsFocused(); true }
                .getOrDefault(false)
        }
        rule.onNodeWithText("换源").assertIsFocused()
        rule.runOnIdle {
            assertEquals("A failed, pre-frame playback attempt must keep the old checkpoint",
                5_000L, model.repo.library.snapshot.progress(broken, 0)?.positionMs)
        }
    }

    @Test fun retryCanReturnToRecoveryChoiceAndOneTimeTrialDoesNotPersistEpisodeMapping() {
        val (broken, alternate) = openFailedPlayerWithAlternate()
        rule.onNodeWithTag("recovery-start-0").assertIsFocused()
        dpad(Key.DirectionDown)
        rule.onNodeWithTag("recovery-resume-0").assertIsFocused()
        dpad(Key.DirectionDown)
        rule.onNodeWithText("重试播放").assertIsFocused()
        dpad(Key.DirectionUp)
        rule.onNodeWithTag("recovery-start-0").assertIsFocused()

        dpad(Key.DirectionCenter)
        rule.waitUntil(15_000) {
            model.page == Page.PLAYER && model.playbackSession?.item?.source?.url == alternate.source?.url &&
                !model.failoverBusy
        }
        rule.runOnIdle {
            assertNull("A one-time trial must not authorize later automatic matching",
                model.repo.confirmedPlaybackEpisodeMapping(broken, 0, alternate, 0))
            assertTrue("The previously saved source checkpoint remains reviewable",
                model.repo.library.snapshot.progress(broken, 0)?.positionMs == 5_000L)
        }
    }

    @Test fun explicitEpisodeAndTimelineConfirmationPersistsOnlyTheChosenMappingAndOffset() {
        val (broken, alternate) = openFailedPlayerWithAlternate()
        rule.onNodeWithTag("recovery-confirm-0").assertExists()
        rule.onNodeWithTag("recovery-resume-0").assertExists()
        rule.onNodeWithTag("recovery-start-0").assertIsFocused()
        dpad(Key.DirectionRight)
        rule.onNodeWithTag("recovery-confirm-0").assertIsFocused()
        dpad(Key.DirectionDown)
        rule.onNodeWithTag("recovery-resume-0").assertIsFocused()
        dpad(Key.DirectionCenter)
        rule.waitUntil(15_000) {
            model.page == Page.PLAYER && model.playbackSession?.item?.source?.url == alternate.source?.url &&
                !model.failoverBusy
        }
        rule.runOnIdle {
            val mapping = model.repo.confirmedPlaybackEpisodeMapping(broken, 0, alternate, 0)
            assertNotNull("Only explicit same-episode confirmation may be remembered", mapping)
            assertTrue(requireNotNull(mapping).sameTimelineConfirmed)
            assertEquals(5_000L, model.playbackPosition)
            assertTrue(requireNotNull(model.playbackSession).resumePositionLocked)
        }
    }

    @Test fun autoSwitchWithConfirmedEpisodeMappingReachesMedia3FirstFrame() {
        val (broken, alternate) = openFailedPlayerWithAlternate(
            seedSavedProgress = false,
            preconfirmEpisodeMapping = true,
        )
        rule.waitUntil(20_000) {
            model.page == Page.PLAYER && !model.failoverBusy &&
                model.playbackSession?.item?.source?.url == alternate.source?.url
        }
        rule.waitUntil(20_000) { model.playbackSession?.hasRenderedFirstFrame == true }
        rule.waitUntil(5_000) { model.repo.libraryStatus(alternate)?.name == "WATCHING" }
        rule.runOnIdle {
            val session = requireNotNull(model.playbackSession)
            assertEquals(alternate.source?.url, session.item?.source?.url)
            assertTrue("The replacement must reach the real Media3 frame callback",
                session.hasRenderedFirstFrame)
            assertNull("The old failed source retains no accidentally written checkpoint",
                model.repo.library.snapshot.progress(broken, 0)?.positionMs)
        }
    }

    @Test fun explicitDetailSourceChoiceLocksAutomaticSourceRecovery() {
        val token = java.util.UUID.randomUUID().toString()
        val primary = model.repo.sources().first { it.key == "fixture" && it.enabled }
        val alternateUrl = "${server.base}/manual-source/$token"
        model.repo.addSource("Synthetic manual source", alternateUrl)
        val alternateSource = model.repo.sources().first { it.url == alternateUrl }
        val identity = mapOf("tmdb" to "manual-$token")
        val actors = listOf("Synthetic manual performer")
        val current = MediaItem(
            id = "manual-primary-$token", title = "Manual source work $token", year = "2026",
            isTv = true, mediaTypeKnown = true, seasonNumber = 1, actors = actors, metadataIds = identity,
            source = primary, episodes = listOf("${server.base}/stream.mp4?manual=$token"),
            episodeNames = listOf("Pilot"), episodeIds = listOf("primary-$token"), playlistKnown = true
        )
        val alternate = current.copy(id = "manual-alternate-$token", source = alternateSource,
            episodes = listOf("${server.base}/stream.mp4?manual-alt=$token"),
            episodeIds = listOf("alternate-$token"))
        server.registerDetail(current)
        server.registerDetail(alternate)
        server.playbackSearchItems = listOf(alternate)

        rule.runOnUiThread { model.open(current) }
        rule.waitUntil(15_000) { model.page == Page.DETAIL && model.selected?.id == current.id && !model.detailLoading }
        rule.runOnUiThread { model.findAlternatives() }
        val alternateVersion = dev.cinematv.data.MediaDomainMapper.versionId(alternate)
        rule.waitUntil(20_000) {
            !model.alternativesLoading && model.alternatives.any {
                dev.cinematv.data.MediaDomainMapper.versionId(it) == alternateVersion
            }
        }
        rule.runOnUiThread { model.selectDetailSource(alternateVersion) }
        rule.waitUntil(15_000) {
            model.page == Page.DETAIL && model.selected?.source?.url == alternateUrl && !model.detailLoading
        }
        rule.runOnUiThread { model.playEpisode(0, EpisodePlaybackAction.RESTART) }
        rule.runOnIdle {
            assertEquals(Page.PLAYER, model.page)
            assertEquals(alternateUrl, model.playbackSession?.item?.source?.url)
            assertTrue("A deliberate detail source choice must lock later automatic failover",
                requireNotNull(model.playbackSession).sourceSelectionLocked)
        }
    }

    @Test fun explicitWorkNavigationSourceChoiceLocksAutomaticSourceRecovery() {
        val token = java.util.UUID.randomUUID().toString()
        val primary = model.repo.sources().first { it.key == "fixture" && it.enabled }
        val alternateUrl = "${server.base}/work-source/$token"
        model.repo.addSource("Synthetic work source", alternateUrl)
        val alternateSource = model.repo.sources().first { it.url == alternateUrl }
        val sharedIdentity = mapOf("tmdb" to "work-source-$token")
        val current = MediaItem("work-primary-$token", "Work source $token", year = "2026",
            isTv = true, mediaTypeKnown = true, seasonNumber = 1, metadataIds = sharedIdentity,
            source = primary, episodes = listOf("${server.base}/stream.mp4?work=$token"), playlistKnown = true)
        val alternate = current.copy(id = "work-alternate-$token", source = alternateSource,
            episodes = listOf("${server.base}/stream.mp4?work-alt=$token"))
        server.registerDetail(current)
        server.registerDetail(alternate)
        runBlocking {
            model.repo.library.initialize()
            model.repo.library.cacheItem(current)
            model.repo.library.cacheItem(alternate)
        }

        rule.runOnUiThread { model.open(current) }
        rule.waitUntil(15_000) { model.page == Page.DETAIL && model.selected?.id == current.id && !model.detailLoading }
        val navigation = requireNotNull(model.workNavigation)
        val alternateEntry = dev.cinematv.data.MediaDomainMapper.entryId(alternate)
        assertTrue(navigation.currentSeason?.sources?.any { it.id == alternateEntry } == true)
        rule.runOnUiThread {
            model.selectWorkSource(navigation.workId, navigation.selectedSeasonId, alternateEntry)
        }
        rule.waitUntil(15_000) {
            model.page == Page.DETAIL && model.selected?.source?.url == alternateUrl && !model.detailLoading
        }
        rule.runOnUiThread { model.playEpisode(0, EpisodePlaybackAction.RESTART) }
        rule.runOnIdle {
            assertEquals(Page.PLAYER, model.page)
            assertEquals(alternateUrl, model.playbackSession?.item?.source?.url)
            assertTrue("Selecting a source row in work navigation must lock automatic failover",
                requireNotNull(model.playbackSession).sourceSelectionLocked)
        }
    }

    private fun openFailedPlayerWithAlternate(
        seedSavedProgress: Boolean = true,
        preconfirmEpisodeMapping: Boolean = false,
    ): Pair<MediaItem, MediaItem> {
        val primary = model.repo.sources().first { it.key == "fixture" && it.enabled }
        val token = java.util.UUID.randomUUID().toString()
        val failedPath = "/unavailable-playback/$token.mp4"
        val broken = MediaItem(id = "recovery-primary-$token", title = "Synthetic recovery work $token",
            year = "2026", isTv = true, mediaTypeKnown = true, seasonNumber = 1,
            actors = listOf("Synthetic recovery performer"), source = primary,
            episodes = listOf("${server.base}$failedPath"), episodeNames = listOf("Pilot"),
            episodeIds = listOf("primary-pilot-$token"), playlistKnown = true)
        val alternateUrl = "${server.base}/alternate-provider/$token"
        model.repo.addSource("Synthetic alternate", alternateUrl)
        val alternateSource = model.repo.sources().first { it.url == alternateUrl }
        val boundedPlaybackSources = model.repo.sources().asSequence()
            .filter { it.enabled && it.url != primary.url }
            .distinctBy { it.url }
            .take(2)
            .map { it.url }
            .toList()
        assertTrue(
            "Synthetic backup must be among the first two enabled sources after excluding the active source. " +
                "Selected sources were $boundedPlaybackSources",
            alternateUrl in boundedPlaybackSources
        )
        val alternate = broken.copy(id = "recovery-alternate-$token", source = alternateSource,
            episodes = listOf("${server.base}/stream.mp4?recovery=$token"),
            episodeIds = listOf("alternate-pilot-$token"))
        server.registerDetail(broken)
        server.registerDetail(alternate)
        server.playbackSearchItems = listOf(alternate)
        server.unavailableMediaPaths = setOf(failedPath)
        runBlocking {
            model.repo.library.initialize()
            model.repo.library.cacheItem(broken)
            if (seedSavedProgress) model.repo.library.saveProgress(broken, 5_000L, 0, 60_000L)
        }
        if (preconfirmEpisodeMapping) rule.runOnIdle {
            assertTrue("The test confirms this exact synthetic episode pair before auto recovery",
                model.repo.confirmPlaybackEpisodeMapping(broken, 0, alternate, 0,
                    sameTimelineConfirmed = false))
            model.updateSmartPlaybackPreference(dev.cinematv.playback.SmartPlaybackPreference.AUTO)
        }
        rule.runOnUiThread {
            model.updatePlaybackPreflightEnabled(false)
            model.open(broken)
        }
        rule.waitUntil(15_000) {
            model.page == Page.DETAIL && model.selected?.id == broken.id &&
                model.selected?.episodes?.singleOrNull() == broken.episodes.single() && !model.detailLoading
        }
        rule.onNodeWithTag("detail-play").assertIsFocused()
        dpad(Key.DirectionCenter)
        if (preconfirmEpisodeMapping) {
            rule.waitUntil(30_000) {
                model.page == Page.PLAYER && model.playbackSession?.item?.source?.url == alternate.source?.url &&
                    !model.failoverBusy
            }
        } else {
            rule.waitUntil(30_000) {
                model.page == Page.PLAYER && !model.failoverBusy &&
                    model.playbackRecovery.stage == PlaybackRecoveryStage.AWAITING_CHOICE &&
                    model.playbackRecovery.candidates.any { it.versionId == dev.cinematv.data.MediaDomainMapper.versionId(alternate) }
            }
        }
        return broken to alternate
    }

    private fun openPlayer() {
        rule.runOnIdle { model.open(model.featured.first()) }
        rule.waitUntil(15_000) { model.page == Page.DETAIL && !model.busy }
        rule.onNodeWithText("▶ 立即播放").assertIsFocused()
        dpad(Key.DirectionCenter)
        rule.waitUntil(20_000) { model.page == Page.PLAYER && (model.selected?.durationMs ?: 0) > 0 }
        rule.waitForIdle()
    }

    private fun openAudioPanelRemotely() {
        repeat(3) { dpad(Key.DirectionRight) }
        rule.onNodeWithText("更多").assertIsFocused()
        dpad(Key.DirectionCenter)
        repeat(3) { dpad(Key.DirectionDown) }
        rule.onNodeWithText("音轨").assertIsFocused()
        dpad(Key.DirectionCenter)
    }

    private fun dpad(key: Key) {
        rule.onRoot().performKeyInput { pressKey(key) }
    }

    private fun back() {
        // sendKeyDownUpSync builds the up event with its own downTime, which the player's
        // RemoteBackPress ownership check must reject. A physical press shares one downTime.
        val down = SystemClock.uptimeMillis()
        instrumentation.sendKeySync(KeyEvent(down, down, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0))
        instrumentation.sendKeySync(KeyEvent(down, down, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, 0))
        rule.waitForIdle()
    }
}
