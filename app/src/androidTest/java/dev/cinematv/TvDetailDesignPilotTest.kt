package dev.cinematv

import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.view.Choreographer
import android.view.FrameMetrics
import android.view.KeyEvent
import android.view.ViewTreeObserver
import android.view.Window
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.cinematv.data.MediaItem
import dev.cinematv.data.TvSource
import dev.cinematv.perf.NativeGlassProbe
import dev.cinematv.ui.LocalOpticalGlass
import dev.cinematv.ui.tv.TvRootApp
import dev.cinematv.ui.tv.components.LocalGlassDrawDiagnostics
import dev.cinematv.ui.tv.components.LocalGlassDrawScope
import dev.cinematv.ui.tv.components.LocalProductionGlassObserver
import dev.cinematv.ui.tv.components.ScopedGlassDraws
import dev.cinematv.ui.tv.design.GlassQuality
import dev.cinematv.ui.typography.CinemaNotoProvider
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/** Offline, production-root detail pilot. No media is played or fetched from public hosts. */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalComposeUiApi::class, ExperimentalTestApi::class)
class TvDetailDesignPilotTest {
    private val compose = createAndroidComposeRule<TvTestActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(TvTestLibraryIsolationRule()).around(compose)
    private val activity get() = compose.activity
    private val model get() = activity.model
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val args get() = InstrumentationRegistry.getArguments()
    private val output get() = File(activity.getExternalFilesDir(null), "detail-pilot").apply { mkdirs() }
    private lateinit var fixture: DetailPilotFixture
    private var savedSettings: Map<String, Any?>? = null
    private val settingKeys = setOf("server", "glass_quality", "optical_glass", "reduced_motion",
        "insecure_http_credential_origins", "insecure_http_credentials_origin")
    private val decoded = AtomicReference<String?>()
    private var observation = AtomicReference<dev.cinematv.ui.tv.components.ProductionGlassObservation?>()
    private val policyHistory = Collections.synchronizedList(mutableListOf<String>())
    private val quality get() = when (args.getString("quality")) {
        "FULL" -> GlassQuality.ENHANCED
        "BLUR" -> GlassQuality.BACKDROP
        else -> error("Pass quality FULL or BLUR")
    }

    @Before fun setup() {
        assumeTrue("Explicit isolated detail-pilot run required", !args.getString("sourceSha").isNullOrBlank())
        require(args.getString("sourceSha")!!.matches(Regex("[0-9a-f]{40}")))
        require(args.getString("runId")!!.matches(Regex("[A-Za-z0-9_-]{1,80}")))
        require(quality in listOf(GlassQuality.ENHANCED, GlassQuality.BACKDROP))
        val settings = activity.getSharedPreferences("cinema_settings", 0)
        savedSettings = settingKeys.associateWith { settings.all[it] }
        fixture = DetailPilotFixture(
            instrumentation.context.assets.open("detail-pilot-coast.png").use { it.readBytes() },
            instrumentation.context.assets.open("playback-fixture.mp4").use { it.readBytes() }
        )
        runBlocking { model.repo.library.initialize() }
        compose.runOnUiThread { NativeGlassProbe.reset() }
        NativeGlassProbe.enabled = true
        compose.runOnUiThread {
            model.repo.configureServer(fixture.base)
            model.updateReducedMotion(false)
            model.updateGlassQuality(quality)
            activity.setContent {
                CinemaNotoProvider {
                    CompositionLocalProvider(
                        LocalOpticalGlass provides model.opticalGlassEnabled,
                        LocalGlassDrawDiagnostics provides NativeGlassProbe.diagnostics,
                        LocalGlassDrawScope provides model.page.name,
                        LocalProductionGlassObserver provides {
                            observation.set(it)
                            val state = "${it.actualMode.name}:${it.failed}:${it.decision.animationsEnabled}"
                            if (policyHistory.lastOrNull() != state) policyHistory.add(state)
                            NativeGlassProbe.onObservation(it)
                        },
                    ) { TvRootApp(model) { decoded.set(it) } }
                }
            }
        }
    }

    @After fun cleanup() {
        NativeGlassProbe.enabled = false
        if (::fixture.isInitialized) fixture.close()
        savedSettings?.let { saved ->
            val editor = activity.getSharedPreferences("cinema_settings", 0).edit()
            saved.forEach { (key, value) ->
                when (value) {
                    null -> editor.remove(key)
                    is Boolean -> editor.putBoolean(key, value)
                    is String -> editor.putString(key, value)
                    is Int -> editor.putInt(key, value)
                    is Long -> editor.putLong(key, value)
                    is Float -> editor.putFloat(key, value)
                    is Set<*> -> @Suppress("UNCHECKED_CAST") editor.putStringSet(key, value as Set<String>)
                    else -> error("Unexpected setting type")
                }
            }
            check(editor.commit())
        }
    }

    private fun item(count: Int, id: String = "series-$count") = MediaItem(
        id = id, title = "深海来信 · $count 集", poster = "${fixture.base}/art.png",
        backdrop = "${fixture.base}/art.png", year = "2025", category = "剧情",
        description = "一封漂来的信，让守塔人重新听见了海的声音。海雾散去，迟到的信改变了海岛的夏天。",
        source = TvSource("pilot", "测试片库", "${fixture.base}/provider"),
        episodes = (0 until count).map { "${fixture.base}/stream?episode=$it" },
        episodeNames = (0 until count).map { "第 ${it + 1} 集" },
        episodeIds = (0 until count).map { "ep-$it" }, isTv = true, playlistKnown = true,
    )

    private fun open(item: MediaItem, expected: Int) {
        compose.runOnUiThread { model.open(item) }
        compose.waitUntil(20_000) { model.page == Page.DETAIL && !model.detailLoading &&
            model.selected?.episodes?.size == expected }
        compose.waitUntil(15_000) { decoded.get() == item.backdrop }
        compose.waitForIdle()
    }

    private fun key(code: Int) {
        if (code == KeyEvent.KEYCODE_BACK) {
            // Player owns the physical Back downTime across both events.
            val down = android.os.SystemClock.uptimeMillis()
            instrumentation.sendKeySync(KeyEvent(down, down, KeyEvent.ACTION_DOWN, code, 0))
            instrumentation.sendKeySync(KeyEvent(down, down, KeyEvent.ACTION_UP, code, 0))
        } else instrumentation.sendKeyDownUpSync(code)
        compose.waitForIdle()
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        val dialog = name.endsWith("-dialog")
        val expected = if (quality == GlassQuality.ENHANCED) "FULL" else "BLUR"
        if (!dialog) compose.waitUntil(15_000) {
            observation.get()?.let { it.actualMode.name == expected && !it.failed } == true
        }
        // Compose idleness precedes Surface buffer presentation. This delay is screenshot-only.
        Thread.sleep(650)
        compose.waitForIdle()
        val draws = compose.runOnUiThread { NativeGlassProbe.diagnostics.scopedSnapshot("DETAIL") }
        val policy = checkNotNull(observation.get())
        assertFalse(policy.failed)
        if (!dialog) {
            assertTrue(draws.sourcePresentDraws > 0)
            // Startup and separate dialog windows can temporarily use Basic.
            assertTrue("Screenshot tier $expected: $draws", if (expected == "FULL") draws.fullDraws > 0
                else draws.blurDraws > 0)
        }
        File(output, "${args.getString("runId")}-screens.jsonl").appendText(JSONObject()
            .put("name", name).put("requested", args.getString("quality"))
            .put("rootPolicyMode", policy.actualMode.name).put("window", if (dialog) "dialog" else "detail")
            .put("dialogContract", if (dialog) "BASIC" else JSONObject.NULL).put("failed", policy.failed)
            .put("fullDraws", draws.fullDraws).put("blurDraws", draws.blurDraws)
            .put("basicDraws", draws.basicDraws).put("sourcePresentDraws", draws.sourcePresentDraws)
            .toString() + "\n")
        val bitmap = instrumentation.uiAutomation.takeScreenshot() ?: error("Window screenshot unavailable")
        try {
            File(output, "${args.getString("runId")}-$name.png").outputStream().use {
                check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally { bitmap.recycle() }
    }

    // Layout bounds detect viewport/ancestor clipping. Screenshots still require visual review
    // for stroke clipping inside a composable.
    private fun checkBounds(label: String, node: SemanticsNodeInteraction) {
        if (args.getString("checkBounds") != "true") return
        val semantics = node.fetchSemanticsNode()
        val clipped = semantics.boundsInRoot
        val origin = semantics.positionInRoot
        val width = semantics.size.width
        val height = semantics.size.height
        val report = JSONObject().put("label", label).put("x", origin.x.toDouble())
            .put("y", origin.y.toDouble()).put("width", width).put("height", height)
            .put("visibleWidth", clipped.width.toDouble()).put("visibleHeight", clipped.height.toDouble())
        File(output, "${args.getString("runId")}-bounds.jsonl").appendText(report.toString() + "\n")
        assertTrue("$label is clipped: $clipped versus $origin $width x $height",
            kotlin.math.abs(clipped.width - width) <= 1f && kotlin.math.abs(clipped.height - height) <= 1f)
    }

    @Test fun detailStatesAndDialogs() {
        val twelve = item(12)
        val thirtySix = item(36)
        runBlocking {
            model.repo.saveProgress(twelve, 125_000, 2, 1_800_000)
            model.repo.toggleFavorite(twelve)
        }
        open(twelve, 12)
        compose.onNodeWithTag("detail-play").assertIsFocused()
        shot("resume-favorite")
        checkBounds("back-at-primary", compose.onNodeWithTag("detail-back"))
        checkBounds("primary", compose.onNodeWithTag("detail-play"))
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag("detail-episode-first").assertIsFocused()
        shot("episode-first")
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithTag("detail-episode:1").assertIsFocused()
        shot("episode-second")
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.onNodeWithTag("detail-episode-first").assertIsFocused()
        key(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag("detail-play").assertIsFocused()
        key(KeyEvent.KEYCODE_DPAD_RIGHT) // restart
        key(KeyEvent.KEYCODE_DPAD_RIGHT) // source
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.onNodeWithTag("detail-source-search").assertIsDisplayed()
        shot("source-dialog")
        key(KeyEvent.KEYCODE_BACK)
        key(KeyEvent.KEYCODE_DPAD_RIGHT) // favorite
        compose.onNodeWithText("已收藏 ✓").assertIsFocused()
        checkBounds("favorite", compose.onNodeWithText("已收藏 ✓"))
        shot("favorite-focused")
        key(KeyEvent.KEYCODE_DPAD_RIGHT) // more
        compose.onNodeWithTag("detail-more").assertIsFocused()
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.onNodeWithText("返回详情").assertIsDisplayed()
        shot("more-dialog")
        key(KeyEvent.KEYCODE_BACK)
        compose.onNodeWithTag("detail-more").assertIsFocused()

        open(thirtySix, 36)
        compose.onNodeWithTag("detail-play").assertIsFocused()
        shot("no-progress-primary")
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag("detail-episode-first").assertIsFocused()
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithTag("detail-episode:1").assertIsFocused()
        shot("no-progress-episode-second")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(10_000) { model.page == Page.PLAYER && model.playingEpisode == 1 }
        // The player has a Back ladder for controls and exit.
        repeat(4) { if (model.page == Page.PLAYER) key(KeyEvent.KEYCODE_BACK) }
        compose.waitUntil(10_000) { model.page == Page.DETAIL }
        compose.onNodeWithTag("detail-episode:1").assertIsFocused()
        shot("returned-episode-second")
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.onNodeWithTag("detail-episode-first").assertIsFocused()
        val grouped = compose.onAllNodesWithTag("detail-episode-group:0").fetchSemanticsNodes().isNotEmpty()
        if (grouped) {
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            compose.onNodeWithTag("detail-episode-group:0").assertIsFocused()
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            compose.onNodeWithTag("detail-episode-jump-last").assertIsFocused()
            key(KeyEvent.KEYCODE_DPAD_CENTER)
        } else {
            repeat(8) { key(KeyEvent.KEYCODE_DPAD_DOWN) }
            compose.onNodeWithTag("detail-episode:32").assertIsFocused().assertIsDisplayed()
            shot("scroll-last-row")
            repeat(3) { key(KeyEvent.KEYCODE_DPAD_RIGHT) }
        }
        compose.onNodeWithTag("detail-episode:35").assertIsFocused().assertIsDisplayed()
        checkBounds("last-episode", compose.onNodeWithTag("detail-episode:35"))
        shot("last-episode-focused")

        val empty = item(0, "empty")
        open(empty, 0)
        compose.onNodeWithText("当前片源没有可播放地址").assertIsDisplayed()
        shot("empty")
        val pending = item(0, "loading")
        val gate = fixture.hold("loading")
        compose.runOnUiThread { model.open(pending) }
        compose.waitUntil(10_000) { model.detailLoading }
        shot("loading")
        gate.countDown()
        compose.waitUntil(15_000) { !model.detailLoading }
        fixture.fail = true
        compose.runOnUiThread { model.open(item(0, "failure")) }
        compose.waitUntil(15_000) { !model.detailLoading && model.detailError.isNotBlank() }
        compose.onNodeWithTag("detail-error").assertIsDisplayed()
        shot("error")
    }

    private data class Step(val tag: String, val key: Int, val axis: String) {
        @Volatile var dispatch = 0L
        @Volatile var draw = 0L
        @Volatile var end = 0L
        @Volatile var handled = false
    }

    private fun focused(node: SemanticsNode, tag: String): Boolean {
        val c = node.config
        if (c.contains(SemanticsProperties.TestTag) && c[SemanticsProperties.TestTag] == tag &&
            c.contains(SemanticsProperties.Focused) && c[SemanticsProperties.Focused]) return true
        return node.children.any { focused(it, tag) }
    }

    private fun sha256(path: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        File(path).inputStream().use { stream ->
            val buffer = ByteArray(65536)
            while (true) { val n = stream.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }

    @Test fun inputToFocusedDrawAndFrameDeadlines() {
        val appHash = sha256(activity.applicationInfo.sourceDir)
        val testHash = sha256(instrumentation.context.applicationInfo.sourceDir)
        require(appHash == args.getString("apkSha256") && testHash == args.getString("testApkSha256"))
        val count = (args.getString("cycles")?.toIntOrNull() ?: 3).coerceIn(1, 10)
        val sampleCount = args.getString("episodes")?.toIntOrNull() ?: 36
        require(sampleCount in listOf(12, 36))
        val allowNoNewDraw = args.getString("allowNoNewMaterialDraw") == "true"
        require(!allowNoNewDraw || sampleCount == 12)
        open(item(sampleCount), sampleCount)
        compose.onNodeWithTag("detail-play").assertIsFocused()
        val expectedTier = if (quality == GlassQuality.ENHANCED) "FULL" else "BLUR"
        fun detailDraws() = compose.runOnUiThread { NativeGlassProbe.diagnostics.scopedSnapshot("DETAIL") }
        compose.waitUntil(15_000) {
            val d = detailDraws()
            if (expectedTier == "FULL") d.fullDraws > 0 else d.blurDraws > 0
        }
        fun assertDetailTier(stable: Boolean, initial: ScopedGlassDraws? = null) {
            val d = detailDraws()
            val noNewDraw = d.fullDraws == 0 && d.blurDraws == 0 && d.basicDraws == 0 && d.sourcePresentDraws == 0
            if (stable && allowNoNewDraw && noNewDraw) {
                val first = checkNotNull(initial)
                assertTrue("Initial DETAIL must draw the requested material with a source: $first",
                    first.sourcePresentDraws > 0 && if (expectedTier == "FULL")
                        first.fullDraws > 0 && first.blurDraws == 0 else first.blurDraws > 0 && first.fullDraws == 0)
            } else {
                assertTrue("DETAIL must use the requested tier: $d", if (expectedTier == "FULL")
                    d.fullDraws > 0 && d.blurDraws == 0
                    else d.blurDraws > 0 && d.fullDraws == 0)
                assertTrue("DETAIL must have a backdrop", d.sourcePresentDraws > 0)
            }
            if (stable) assertEquals("No Basic draws in the stable window: $d", 0, d.basicDraws)
            val policy = checkNotNull(observation.get())
            assertFalse(policy.failed)
            assertEquals(expectedTier, policy.actualMode.name)
            assertTrue("Normal motion must be active", policy.decision.animationsEnabled)
            assertTrue("No downgrade during the window", policyHistory.all { it == "$expectedTier:false:true" })
        }
        // Discard any initial waiting-for-window policy before the measured window.
        compose.runOnUiThread {
            policyHistory.clear()
            val p = checkNotNull(observation.get())
            policyHistory.add("${p.actualMode.name}:${p.failed}:${p.decision.animationsEnabled}")
        }
        assertDetailTier(false)
        val initialDetailDraws = detailDraws()
        compose.runOnUiThread { NativeGlassProbe.diagnostics.clearScope("DETAIL") }
        assertFalse(model.reducedMotion)
        val owner = compose.onRoot().fetchSemanticsNode().root?.semanticsOwner
            ?: error("No Compose semantics owner")
        val grouped = compose.onAllNodesWithTag("detail-episode-group:0").fetchSemanticsNodes().isNotEmpty()
        val columns = if (grouped) 8 else 4
        val current = AtomicReference<Step?>()
        val observing = AtomicBoolean(true)
        val steps = mutableListOf<Step>()
        val frames = Collections.synchronizedList(mutableListOf<JSONObject>())
        val thread = HandlerThread("detail-pilot-frames").apply { start() }
        val handler = Handler(thread.looper)
        val frameListener = Window.OnFrameMetricsAvailableListener { _, m, dropped ->
            frames += JSONObject().put("vsyncNs", m.getMetric(FrameMetrics.VSYNC_TIMESTAMP))
                .put("totalNs", m.getMetric(FrameMetrics.TOTAL_DURATION))
                .put("deadlineNs", if (Build.VERSION.SDK_INT >= 31) m.getMetric(FrameMetrics.DEADLINE) else -1L)
                .put("droppedCallbacks", dropped)
        }
        val drawListener = ViewTreeObserver.OnDrawListener {
            val step = current.get()
            if (observing.get() && step != null && step.dispatch > 0 && step.draw == 0L &&
                focused(owner.rootSemanticsNode, step.tag)) step.draw = System.nanoTime()
        }
        lateinit var original: Window.Callback
        compose.runOnUiThread {
            val window = activity.window
            window.addOnFrameMetricsAvailableListener(frameListener, handler)
            window.decorView.viewTreeObserver.addOnDrawListener(drawListener)
            original = window.callback
            window.callback = object : Window.Callback by original {
                override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                    val step = current.get()
                    if (observing.get() && event.action == KeyEvent.ACTION_DOWN &&
                        event.repeatCount == 0 && step != null && event.keyCode == step.key && step.dispatch == 0L)
                        step.dispatch = System.nanoTime()
                    val handled = original.dispatchKeyEvent(event)
                    if (step != null && event.action == KeyEvent.ACTION_DOWN) step.handled = handled
                    return handled
                }
            }
        }
        fun press(code: Int, tag: String, axis: String) {
            val step = Step(tag, code, axis)
            steps += step
            current.set(step)
            instrumentation.sendKeyDownUpSync(code)
            compose.waitUntil(8_000) { step.draw > 0 }
            compose.onNodeWithTag(tag).assertIsFocused().assertIsDisplayed()
            val fence = CountDownLatch(1)
            compose.runOnUiThread {
                Choreographer.getInstance().postFrameCallback {
                    Choreographer.getInstance().postFrameCallback { fence.countDown() }
                }
            }
            check(fence.await(5, TimeUnit.SECONDS))
            step.end = System.nanoTime()
            current.set(null)
        }
        try {
            press(KeyEvent.KEYCODE_DPAD_DOWN, "detail-episode-first", "entry")
            repeat(count) {
                for (index in 1..3) press(KeyEvent.KEYCODE_DPAD_RIGHT, "detail-episode:$index", "horizontal")
                for (index in 2 downTo 0) press(KeyEvent.KEYCODE_DPAD_LEFT,
                    if (index == 0) "detail-episode-first" else "detail-episode:$index", "horizontal")
                // Grouped navigation keeps 24 episodes in each grid. Use the first
                // group for this axis probe; end-to-end long tasks are measured separately.
                val gridCount = if (grouped) minOf(sampleCount, 24) else sampleCount
                val lastRow = (gridCount - 1) / columns
                for (row in 1..lastRow) press(KeyEvent.KEYCODE_DPAD_DOWN, "detail-episode:${row * columns}", "vertical")
                for (row in lastRow - 1 downTo 0) press(KeyEvent.KEYCODE_DPAD_UP,
                    if (row == 0) "detail-episode-first" else "detail-episode:${row * columns}", "vertical")
            }
            assertDetailTier(true, initialDetailDraws)
        } finally {
            observing.set(false)
            compose.runOnUiThread {
                activity.window.callback = original
                activity.window.decorView.viewTreeObserver.removeOnDrawListener(drawListener)
                activity.window.removeOnFrameMetricsAvailableListener(frameListener)
            }
            val drained = CountDownLatch(1)
            handler.post { drained.countDown() }
            drained.await(5, TimeUnit.SECONDS)
            thread.quitSafely()
            val actual = observation.get()
            val detail = detailDraws()
            val result = JSONObject().put("schema", 1).put("sourceSha", args.getString("sourceSha"))
                .put("apkSha256", appHash).put("testApkSha256", testHash)
                .put("runId", args.getString("runId")).put("requested", args.getString("quality"))
                .put("actualDrawnTier", NativeGlassProbe.drawnTier())
                .put("policyMode", actual?.actualMode?.name).put("policyFailed", actual?.failed)
                .put("policyHistory", JSONArray(policyHistory.toList()))
                .put("allowNoNewMaterialDraw", allowNoNewDraw)
                .put("noNewMaterialDraws", detail.fullDraws == 0 && detail.blurDraws == 0 &&
                    detail.basicDraws == 0 && detail.sourcePresentDraws == 0)
                .put("decodedScene", decoded.get() != null)
                .put("initialDetailDrawCounts", JSONObject().put("full", initialDetailDraws.fullDraws)
                    .put("blur", initialDetailDraws.blurDraws).put("basic", initialDetailDraws.basicDraws)
                    .put("sourcePresent", initialDetailDraws.sourcePresentDraws))
                .put("detailDrawCounts", JSONObject()
                    .put("full", detail.fullDraws).put("blur", detail.blurDraws)
                    .put("basic", detail.basicDraws).put("sourcePresent", detail.sourcePresentDraws))
                .put("device", Build.MODEL).put("sdk", Build.VERSION.SDK_INT)
                .put("abi", Build.SUPPORTED_ABIS.joinToString())
                .put("renderer", args.getString("renderer"))
                .put("refreshHz", activity.windowManager.defaultDisplay.refreshRate.toDouble())
                .put("widthPx", activity.resources.displayMetrics.widthPixels)
                .put("heightPx", activity.resources.displayMetrics.heightPixels)
                .put("episodes", sampleCount).put("cycles", count).put("columns", columns)
                .put("navigation", if (grouped) "grouped" else "flat")
                .put("inputs", JSONArray(steps.map { JSONObject().put("tag", it.tag).put("key", it.key).put("axis", it.axis)
                    .put("dispatchNs", it.dispatch).put("focusDrawNs", it.draw).put("endNs", it.end)
                    .put("handled", it.handled) }))
                .put("frames", JSONArray(frames.toList()))
                .put("scope", "Window dispatch to onDraw with matching focused semantics; not display presentation")
            File(output, "${args.getString("runId")}.json").writeText(result.toString(2))
        }
        assertTrue(steps.all { it.dispatch > 0 && it.draw >= it.dispatch && it.end >= it.draw })
        assertTrue("Every input must be handled", steps.all { it.handled })
        assertTrue("No valid frame deadline samples", frames.any { f ->
            f.getLong("totalNs") > 0 && f.getLong("deadlineNs") > 0 && steps.any { s ->
                f.getLong("vsyncNs") in s.dispatch..s.end
            }
        })
    }
}

/** Loopback-only synthetic API and artwork. No fixture is included in the app APK. */
internal class DetailPilotFixture(private val art: ByteArray, private val media: ByteArray) : AutoCloseable {
    private val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
    val base = "http://127.0.0.1:${server.localPort}"
    private val workers = Executors.newCachedThreadPool()
    private val gates = java.util.concurrent.ConcurrentHashMap<String, CountDownLatch>()
    @Volatile var fail = false
    @Volatile private var running = true
    private val accept = thread(name = "detail-pilot-http", isDaemon = true) {
        while (running) {
            try { val socket = server.accept(); workers.submit {
                socket.use { runCatching {
                    it.soTimeout = 15_000
                    val reader = it.getInputStream().bufferedReader(Charsets.US_ASCII)
                    val path = reader.readLine()?.split(" ")?.getOrNull(1) ?: return@runCatching
                    val headers = mutableMapOf<String, String>()
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                        val separator = line.indexOf(':')
                        if (separator > 0) headers[line.substring(0, separator).lowercase()] =
                            line.substring(separator + 1).trim()
                    }
                    val uri = Uri.parse(path)
                    var status = "200 OK"
                    var type = "application/json; charset=utf-8"
                    val bytes = when (uri.path) {
                        "/art.png" -> { type = "image/png"; art }
                        "/stream" -> { type = "video/mp4"; media }
                        "/api/detail" -> {
                            val id = uri.getQueryParameter("id").orEmpty()
                            gates[id]?.await(20, TimeUnit.SECONDS)
                            if (fail) { status = "503 Service Unavailable"; "{}".toByteArray() }
                            else {
                                val n = when { id == "empty" || id == "loading" -> 0
                                    id == "film-1" -> 1
                                    id == "long-36" -> 36
                                    id.startsWith("series-") -> id.removePrefix("series-").toIntOrNull() ?: 36
                                    else -> 36 }
                                val info = JSONObject().put("title", when {
                                    id == "film-1" -> "深海来信 · 单片"
                                    id == "long-36" -> "深海来信：守塔人在漫长的冬夜收到来自遥远海岸的信"
                                    id.startsWith("series-") -> "深海来信 · $n 集"
                                    else -> "深海来信 · $id"
                                })
                                    .put("isTv", id != "film-1").put("sourceKey", "pilot").put("sourceUrl", "$base/provider")
                                    .put("cover", "$base/art.png").put("typeName", "剧情")
                                    .put("desc", "一封漂来的信，让守塔人重新听见了海的声音。海雾散去，迟到的信改变了海岛的夏天。")
                                    .put("episodeNames", JSONArray((0 until n).map { j ->
                                        if (id == "long-36") "第 ${j + 1} 集：穿越海雾寻找遗失在灯塔里的最后一封来信" else "第 ${j + 1} 集"
                                    }))
                                    .put("episodeIds", JSONArray((0 until n).map { j -> "ep-$j" }))
                                JSONObject().put("videoInfo", info)
                                    .put("episodes", JSONArray((0 until n).map { j -> "$base/stream?episode=$j" }))
                                    .toString().toByteArray()
                            }
                        }
                        else -> "{}".toByteArray()
                    }
                    var body = bytes
                    var rangeHeader = ""
                    if (uri.path == "/stream") {
                        val start = Regex("bytes=(\\d+)-.*").matchEntire(headers["range"].orEmpty())
                            ?.groupValues?.get(1)?.toIntOrNull()
                        if (start != null && start in bytes.indices) {
                            status = "206 Partial Content"
                            body = bytes.copyOfRange(start, bytes.size)
                            rangeHeader = "Content-Range: bytes $start-${bytes.lastIndex}/${bytes.size}\r\n"
                        }
                    }
                    val header = "HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\n${rangeHeader}Connection: close\r\n\r\n"
                    it.getOutputStream().apply { write(header.toByteArray(Charsets.US_ASCII)); write(body); flush() }
                } }
            } } catch (_: Exception) { if (!running) break }
        }
    }
    fun hold(id: String) = CountDownLatch(1).also { gates[id] = it }
    override fun close() {
        running = false
        gates.values.forEach { it.countDown() }
        server.close()
        workers.shutdownNow()
        accept.join(1000)
    }
}
