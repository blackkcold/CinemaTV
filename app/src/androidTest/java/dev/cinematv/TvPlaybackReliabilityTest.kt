package dev.cinematv

import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.cinematv.data.MediaDomainMapper
import dev.cinematv.data.MediaItem
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Offline, loopback-only playback/return coverage with a synthetic, delayed stream. */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class, androidx.media3.common.util.UnstableApi::class)
class TvPlaybackReliabilityTest {
    @get:Rule val rule = createAndroidComposeRule<TvTestActivity>()
    private lateinit var server: UiFixtureServer
    private lateinit var item: MediaItem
    private val model get() = rule.activity.model
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val outputDirectory get() = File(
        InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")
            ?: rule.activity.getExternalFilesDir(null)!!.absolutePath,
        "playback-reliability"
    ).apply { mkdirs() }

    @Before fun connectAndSeedOneUnfinishedSyntheticItem() {
        rule.waitUntil(10_000) { rule.activity.hasWindowFocus() }
        server = UiFixtureServer(instrumentation.context).apply {
            homeCatalog = true
            streamDelayMs = 180L
        }
        rule.runOnIdle {
            model.updateReducedMotion(false)
            model.repo.configureMetadata(server.base, "offline-fixture-token")
            model.serverAddress = server.base
            model.connect()
            model.navigate(Page.HOME)
        }
        rule.waitUntil(20_000) { model.authorized && model.featured.size == 24 }

        val source = model.repo.sources().first { it.key == "fixture" && it.enabled }
        val suffix = java.util.UUID.randomUUID().toString()
        item = MediaItem(
            id = "resume-loop-$suffix",
            title = "Offline resume loop $suffix",
            source = source,
            episodes = listOf("${server.base}/stream.mp4?episode=0&attempt=0"),
            episodeIds = listOf("stable-synthetic-episode-$suffix"),
            playlistKnown = true,
        )
        server.registerDetail(item)
        runBlocking {
            model.repo.library.initialize()
            model.repo.library.cacheItem(item)
            model.repo.library.saveProgress(item, 5_000L, 0, 30_000L)
        }
        rule.waitUntil(10_000) {
            model.continueWatching().any { it.id == item.id && it.positionMs == 5_000L } &&
                model.canResumeContinueWatching(item)
        }
        rule.runOnIdle { model.navigate(Page.HOME) }
        rule.waitUntil(10_000) { model.page == Page.HOME }
        rule.waitForIdle()
    }

    @After fun closeFixture() {
        if (::server.isInitialized) server.close()
        rule.activity.getSharedPreferences("cinema_settings", 0).edit().clear().commit()
    }

    @Test fun twentyPlaybackAndReturnCyclesKeepTheExactContinuationIdentity() {
        val stableEntryId = MediaDomainMapper.entryId(item)
        val stableEpisodeId = MediaDomainMapper.episodeId(item, 0)
        val samples = mutableListOf<RoundSample>()

        // First visit follows Home → Continue Watching → Details → the selected episode → Play.
        focusHomeContinuationCardFromHero()
        dpad(Key.DirectionDown)
        rule.onNodeWithTag("continue-details-${continueWatchingIndex()}").assertIsFocused()
        dpad(Key.DirectionCenter)
        rule.waitUntil(15_000) {
            model.page == Page.DETAIL && model.selected?.id == item.id &&
                model.selected?.episodeIds?.singleOrNull() == item.episodeIds.single()
        }
        rule.onNodeWithTag("detail-play").assertIsFocused()
        rule.onNodeWithText("▶ 继续播放").assertExists()
        dpad(Key.DirectionDown)
        rule.onNodeWithTag("detail-episode-first").assertIsFocused().assertIsSelected()
        dpad(Key.DirectionUp)
        rule.onNodeWithTag("detail-play").assertIsFocused()

        repeat(20) { round ->
            val playRequestedAtMs: Long
            if (round > 0) {
                // Change only the synthetic URL so each round exercises the delayed loopback
                // request despite Media3's shared VOD cache. Source and episode identities stay
                // byte-for-byte stable and the explicit episode ID remains authoritative.
                item = item.copy(episodes = listOf(
                    "${server.base}/stream.mp4?episode=0&attempt=$round"
                ))
                server.registerDetail(item)
                runBlocking { model.repo.library.cacheItem(item) }
                rule.waitUntil(10_000) {
                    model.continueWatching().any { current ->
                        current.id == item.id && current.episodes.singleOrNull() == item.episodes.single()
                    } && model.canResumeContinueWatching(item)
                }
                assertHomeContinuationCardFocused()
                assertTrue("Continuation round $round must stay on Home before activation",
                    model.page == Page.HOME)
                playRequestedAtMs = SystemClock.elapsedRealtime()
                dpad(Key.DirectionCenter)
            } else {
                playRequestedAtMs = SystemClock.elapsedRealtime()
                dpad(Key.DirectionCenter)
            }

            rule.waitUntil(15_000) {
                model.page == Page.PLAYER && model.selected?.id == item.id && model.playingEpisode == 0
            }
            val metrics = FirstFrameAndRebufferMetrics(round, playRequestedAtMs)
            attachMetrics(metrics)

            // Wait for each unique delayed loopback request and observe Media3 through either
            // its first rendered frame or the bounded per-round sample window.
            rule.waitUntil(8_000) {
                server.requests.any { it.contains("/stream.mp4?episode=0&attempt=$round") }
            }
            val frameDeadline = SystemClock.elapsedRealtime() + 2_000L
            while (SystemClock.elapsedRealtime() < frameDeadline &&
                !metrics.hasFirstFrameEvidence() && model.failoverMessage.isBlank()) {
                SystemClock.sleep(25L)
            }
            if (metrics.hasFirstFrameEvidence()) SystemClock.sleep(220L)
            instrumentation.runOnMainSync { metrics.finish() }
            samples += metrics.snapshot()

            returnPlayerToDetail()
            assertEquals("Round $round must return to the same detail", Page.DETAIL, model.page)
            val returned = model.selected ?: error("Round $round lost its selected item")
            assertEquals("Round $round changed source listing", stableEntryId, MediaDomainMapper.entryId(returned))
            assertEquals("Round $round changed episode identity", stableEpisodeId,
                MediaDomainMapper.episodeId(returned, model.playingEpisode))
            val checkpoint = model.repo.library.snapshot.historyProgress(returned)
            assertNotNull("Round $round must retain a reviewable progress checkpoint", checkpoint)
            assertEquals("Round $round must keep progress under the selected source", stableEntryId,
                checkpoint!!.sourceMappingId)
            assertEquals("Round $round must keep progress on the same episode", stableEpisodeId,
                checkpoint.episodeId)

            // The first cycle returns from its selected-episode detail visit. Later cycles return
            // from one-tap Continue Watching; both must land back on the same Home rail card.
            sendBack()
            rule.waitUntil(10_000) { model.page == Page.HOME }
            assertHomeContinuationCardFocused()
        }

        val requestAttempts = server.requests.mapNotNull { request ->
            Regex("/stream\\.mp4\\?episode=0&attempt=(\\d+)").find(request)?.groupValues?.get(1)?.toIntOrNull()
        }.toSet()
        assertEquals("Every round must use a distinct delayed loopback request", (0..19).toSet(), requestAttempts)
        writeMetrics(samples, requestAttempts.size)
    }

    @Test fun twentySelectedEpisodeDetailPlaybackCyclesReturnToTheHomeCard() {
        val stableEntryId = MediaDomainMapper.entryId(item)
        val stableEpisodeId = MediaDomainMapper.episodeId(item, 0)
        val completedRounds = mutableListOf<JSONObject>()

        repeat(20) { round ->
            item = item.copy(episodes = listOf(
                "${server.base}/stream.mp4?episode=0&detailAttempt=$round"
            ))
            server.registerDetail(item)
            runBlocking { model.repo.library.cacheItem(item) }
            rule.waitUntil(10_000) {
                model.continueWatching().any { current ->
                    current.id == item.id && current.episodes.singleOrNull() == item.episodes.single()
                }
            }

            if (round == 0) focusHomeContinuationCardFromHero()
            else assertHomeContinuationCardFocused()
            dpad(Key.DirectionDown)
            rule.onNodeWithTag("continue-details-${continueWatchingIndex()}").assertIsFocused()
            dpad(Key.DirectionCenter)
            rule.waitUntil(15_000) {
                model.page == Page.DETAIL && model.selected?.id == item.id &&
                    model.selected?.episodes?.singleOrNull() == item.episodes.single()
            }
            rule.onNodeWithTag("detail-play").assertIsFocused()
            dpad(Key.DirectionDown)
            rule.onNodeWithTag("detail-episode-first").assertIsFocused()
            dpad(Key.DirectionCenter)
            rule.waitUntil(15_000) {
                model.page == Page.PLAYER && model.selected?.id == item.id && model.playingEpisode == 0
            }
            rule.waitUntil(8_000) {
                server.requests.any { it.contains("/stream.mp4?episode=0&detailAttempt=$round") }
            }

            returnPlayerToDetail()
            val returned = model.selected ?: error("Full-route round $round lost its detail")
            assertEquals("Full-route round $round changed source", stableEntryId,
                MediaDomainMapper.entryId(returned))
            assertEquals("Full-route round $round changed episode", stableEpisodeId,
                MediaDomainMapper.episodeId(returned, model.playingEpisode))
            val checkpoint = model.repo.library.snapshot.historyProgress(returned)
            assertNotNull("Full-route round $round lost the saved checkpoint", checkpoint)
            assertEquals(stableEntryId, checkpoint!!.sourceMappingId)
            assertEquals(stableEpisodeId, checkpoint.episodeId)

            sendBack()
            rule.waitUntil(10_000) { model.page == Page.HOME }
            assertHomeContinuationCardFocused()
            completedRounds += JSONObject()
                .put("round", round)
                .put("detailOpened", true)
                .put("episodeSelectedByDpad", true)
                .put("playerReturnedToDetail", true)
                .put("returnedHomeCardFocused", true)
        }

        val requests = server.requests.mapNotNull { request ->
            Regex("/stream\\.mp4\\?episode=0&detailAttempt=(\\d+)")
                .find(request)?.groupValues?.get(1)?.toIntOrNull()
        }.toSet()
        assertEquals("Every full route round must request its delayed synthetic episode",
            (0..19).toSet(), requests)
        File(outputDirectory, "20-full-detail-player-return-cycles.json").writeText(
            JSONObject().put("sample", "offline-loopback-synthetic")
                .put("rounds", completedRounds.size)
                .put("distinctDelayedRequests", requests.size)
                .put("rawRounds", org.json.JSONArray(completedRounds))
                .toString(2)
        )
    }

    @Test fun lateDetailResponseCannotReplaceDirectContinuationAfterReturningToDetail() {
        val suffix = java.util.UUID.randomUUID().toString()
        val delayedA = item.copy(
            id = "late-detail-$suffix",
            title = "Delayed detail A",
            episodes = listOf("${server.base}/stream.mp4?late-detail=$suffix"),
            episodeIds = listOf("late-detail-episode-$suffix"),
            positionMs = 0L,
        )
        server.registerDetail(delayedA)
        val releaseAResponse = server.holdDetailResponseFor(delayedA.id)

        // Open A and leave while its loopback detail response is held at the server.
        rule.runOnIdle { model.open(delayedA) }
        rule.waitUntil(5_000) {
            model.page == Page.DETAIL && model.detailLoading && delayedA.id in server.detailRequests
        }
        rule.runOnIdle { model.back() }
        rule.waitUntil(5_000) { model.page == Page.HOME }

        // Use the Home rail's real OK path for B, then return from the new player session.
        focusHomeContinuationCardFromHero()
        dpad(Key.DirectionCenter)
        rule.waitUntil(10_000) {
            model.page == Page.PLAYER && model.selected?.id == item.id && model.playingEpisode == 0
        }
        rule.runOnIdle { model.back() }
        rule.waitUntil(5_000) { model.page == Page.DETAIL && model.selected?.id == item.id }
        val route = "DETAIL:${MediaDomainMapper.entryId(item)}"
        rule.waitUntil(5_000) {
            model.focusCoordinator.last(route)?.let { it.region == "actions" && it.itemKey == "play" } == true
        }
        rule.onNodeWithTag("detail-play").assertIsFocused()

        // Release A only after B's detail and default focus are restored. A stale completion must
        // not replace B, its episode identity, or its saved checkpoint.
        releaseAResponse.countDown()
        rule.waitUntil(5_000) { delayedA.id in server.detailResponses }
        SystemClock.sleep(200L)
        rule.waitForIdle()
        assertEquals(item.id, model.selected?.id)
        assertEquals(MediaDomainMapper.entryId(item), model.selected?.let(MediaDomainMapper::entryId))
        assertEquals(MediaDomainMapper.episodeId(item, 0), model.selected?.let { MediaDomainMapper.episodeId(it, 0) })
        val checkpoint = model.repo.library.snapshot.historyProgress(item)
        assertNotNull("Returning after an immediate resume must keep the old checkpoint", checkpoint)
        assertEquals(5_000L, checkpoint!!.positionMs)
        rule.onNodeWithTag("detail-play").assertIsFocused()
    }

    private fun continueWatchingIndex(): Int = model.continueWatching().indexOfFirst { it.id == item.id }

    /** Enter by D-pad, then traverse to this unique fixture without assuming it is the first history row. */
    private fun focusHomeContinuationCardFromHero() {
        val items = model.continueWatching()
        val targetIndex = items.indexOfFirst { it.id == item.id }
        assertTrue("Synthetic continuation must remain in the actionable history projection", targetIndex >= 0)
        rule.onNodeWithText("观看详情").assertIsFocused()
        dpad(Key.DirectionDown)
        rule.waitUntil(5_000) {
            model.focusCoordinator.last(Page.HOME.name)?.region == "rail:continue"
        }
        val bookmark = model.focusCoordinator.last(Page.HOME.name)
        val currentIndex = items.indexOfFirst {
            MediaDomainMapper.entryId(it) == bookmark?.itemKey
        }
        assertTrue("D-pad Down must focus an item in the Continue Watching rail", currentIndex >= 0)
        val direction = if (targetIndex >= currentIndex) Key.DirectionRight else Key.DirectionLeft
        repeat(kotlin.math.abs(targetIndex - currentIndex)) {
            dpad(direction)
            rule.waitForIdle()
        }
        assertHomeContinuationCardFocused()
    }

    /** Return paths must restore the exact card; this assertion deliberately sends no repair keys. */
    private fun assertHomeContinuationCardFocused() {
        rule.onNodeWithContentDescription(item.title).assertIsFocused()
    }

    private fun attachMetrics(metrics: FirstFrameAndRebufferMetrics) {
        rule.waitUntil(5_000) {
            var attached = false
            instrumentation.runOnMainSync {
                attached = model.playbackSession != null &&
                    findPlayerView(rule.activity.window.decorView)?.player != null
            }
            attached
        }
        instrumentation.runOnMainSync {
            val session = requireNotNull(model.playbackSession)
            val view = findPlayerView(rule.activity.window.decorView)
                ?: error("Media3 PlayerView was not attached to the TV player route")
            val player = view.player ?: error("Media3 PlayerView has no player")
            metrics.attach(player, session.hasRenderedFirstFrame)
        }
    }

    private fun returnPlayerToDetail() {
        repeat(3) {
            if (model.page != Page.PLAYER) return
            sendBack()
        }
        rule.waitUntil(10_000) { model.page == Page.DETAIL }
    }

    private fun sendBack() {
        val down = SystemClock.uptimeMillis()
        instrumentation.sendKeySync(KeyEvent(down, down, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0))
        instrumentation.sendKeySync(KeyEvent(down, down, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, 0))
        rule.waitForIdle()
    }

    private fun dpad(key: Key) {
        rule.onRoot().performKeyInput { pressKey(key) }
    }

    private fun writeMetrics(samples: List<RoundSample>, observedRounds: Int) {
        val frameTimes = samples.mapNotNull { it.firstRenderedFrameMs }.sorted()
        fun percentile(p: Double): Long? = frameTimes.takeIf { it.isNotEmpty() }?.let { values ->
            values[(kotlin.math.ceil(p * values.size).toInt() - 1).coerceIn(0, values.lastIndex)]
        }
        val result = JSONObject()
            .put("sample", "offline-loopback-synthetic")
            .put("rounds", 20)
            .put("distinctDelayedRequests", observedRounds)
            .put("firstFrameTimingSamples", frameTimes.size)
            .put("firstFrameP50Ms", percentile(.50) ?: JSONObject.NULL)
            .put("firstFrameP95Ms", percentile(.95) ?: JSONObject.NULL)
            .put("postFirstFrameBufferingSamples", samples.count { it.firstFrameWasObserved })
            .put("rawRounds", org.json.JSONArray().apply {
                samples.forEach { sample -> put(JSONObject()
                    .put("round", sample.round)
                    .put("entry", if (sample.round == 0) "detail-play" else "continue-watching")
                    .put("firstFrameStatus", sample.firstFrameStatus)
                    .put("firstRenderedFrameMs", sample.firstRenderedFrameMs ?: JSONObject.NULL)
                    .put("postFirstFrameRebufferCount", sample.rebufferCount ?: JSONObject.NULL)
                    .put("postFirstFrameRebufferDurationMs", sample.rebufferDurationMs ?: JSONObject.NULL))
                }
            })
        File(outputDirectory, "20-round-playback-summary.json").writeText(result.toString(2))
    }

    private fun findPlayerView(view: View): PlayerView? {
        if (view is PlayerView) return view
        if (view !is ViewGroup) return null
        for (index in 0 until view.childCount) findPlayerView(view.getChildAt(index))?.let { return it }
        return null
    }

    private data class RoundSample(
        val round: Int,
        val firstFrameStatus: String,
        val firstRenderedFrameMs: Long?,
        val firstFrameWasObserved: Boolean,
        val rebufferCount: Int?,
        val rebufferDurationMs: Long?,
    )

    private class FirstFrameAndRebufferMetrics(
        private val round: Int,
        private val startedAtMs: Long,
    ) : Player.Listener {
        @Volatile var firstFrameStatus: String = "pending"
            private set
        @Volatile var firstRenderedFrameMs: Long? = null
            private set
        @Volatile var rebufferCount: Int = 0
            private set
        @Volatile var rebufferDurationMs: Long = 0L
            private set
        @Volatile var firstFrameWasObserved: Boolean = false
            private set
        private var player: Player? = null
        private var bufferingStartedAtMs: Long? = null

        fun attach(player: Player, frameWasAlreadyRendered: Boolean) {
            this.player = player
            if (frameWasAlreadyRendered) {
                firstFrameWasObserved = true
                firstFrameStatus = "callback-before-test-listener"
            }
            player.addListener(this)
            if (frameWasAlreadyRendered && player.playbackState == Player.STATE_BUFFERING) {
                beginRebuffer(SystemClock.elapsedRealtime())
            }
        }

        override fun onRenderedFirstFrame() {
            if (!firstFrameWasObserved) {
                firstFrameWasObserved = true
                firstFrameStatus = "observed"
                firstRenderedFrameMs = (SystemClock.elapsedRealtime() - startedAtMs).coerceAtLeast(0L)
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (!firstFrameWasObserved) return
            val now = SystemClock.elapsedRealtime()
            when (playbackState) {
                Player.STATE_BUFFERING -> beginRebuffer(now)
                Player.STATE_READY, Player.STATE_IDLE, Player.STATE_ENDED -> endRebuffer(now)
            }
        }

        fun hasFirstFrameEvidence(): Boolean = firstFrameWasObserved

        fun finish() {
            val now = SystemClock.elapsedRealtime()
            if (bufferingStartedAtMs != null) endRebuffer(now)
            player?.removeListener(this)
            player = null
            if (!firstFrameWasObserved) firstFrameStatus = "missing"
        }

        fun snapshot() = RoundSample(round, firstFrameStatus, firstRenderedFrameMs,
            firstFrameWasObserved,
            rebufferCount.takeIf { firstFrameWasObserved },
            rebufferDurationMs.takeIf { firstFrameWasObserved })

        private fun beginRebuffer(now: Long) {
            if (bufferingStartedAtMs == null) {
                bufferingStartedAtMs = now
                rebufferCount++
            }
        }

        private fun endRebuffer(now: Long) {
            bufferingStartedAtMs?.let { started ->
                rebufferDurationMs += (now - started).coerceAtLeast(0L)
                bufferingStartedAtMs = null
            }
        }
    }
}
