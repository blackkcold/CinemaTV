package dev.cinematv

import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Choreographer
import android.view.FrameMetrics
import android.view.KeyEvent
import android.view.ViewTreeObserver
import android.view.Window
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.cinematv.data.*
import dev.cinematv.perf.NativeGlassProbe
import dev.cinematv.ui.LocalOpticalGlass
import dev.cinematv.ui.tv.TvRootApp
import dev.cinematv.ui.tv.components.*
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
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Real production TV root, with a disposable database and loopback-only fixtures. */
@RunWith(AndroidJUnit4::class)
class TvDetailDesignV2Test {
    private val compose = createAndroidComposeRule<TvTestActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(TvTestLibraryIsolationRule()).around(compose)
    private val activity get() = compose.activity
    private val model get() = activity.model
    private val inst get() = InstrumentationRegistry.getInstrumentation()
    private val args get() = InstrumentationRegistry.getArguments()
    private val output get() = File(activity.getExternalFilesDir(null), "detail-pilot-v2").apply { mkdirs() }
    private lateinit var fixture: DetailPilotFixture
    private var saved: Map<String, Any?>? = null
    private val keys = setOf("server", "glass_quality", "optical_glass", "reduced_motion",
        "insecure_http_credential_origins", "insecure_http_credentials_origin")
    private val decoded = AtomicReference<String?>()
    private val observation = AtomicReference<ProductionGlassObservation?>()
    private val history = Collections.synchronizedList(mutableListOf<String>())
    private val events = JSONArray()
    private val screens = JSONArray()
    private val runId get() = args.getString("runId")!!
    private val quality get() = when (args.getString("quality")) {
        "FULL" -> GlassQuality.ENHANCED
        "BLUR" -> GlassQuality.BACKDROP
        else -> error("Pass quality FULL or BLUR")
    }
    private fun hash(path: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        File(path).inputStream().use { input ->
            val buf = ByteArray(65536)
            while (true) { val n = input.read(buf); if (n < 0) break; digest.update(buf, 0, n) }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }
    @Before fun setup() {
        assumeTrue("Explicit isolated run required", !args.getString("sourceSha").isNullOrBlank())
        require(args.getString("sourceSha")!!.matches(Regex("[0-9a-f]{40}")))
        require(runId.matches(Regex("[A-Za-z0-9_-]{1,80}")))
        require(hash(activity.applicationInfo.sourceDir) == args.getString("apkSha256"))
        require(hash(inst.context.applicationInfo.sourceDir) == args.getString("testApkSha256"))
        val prefs = activity.getSharedPreferences("cinema_settings", 0)
        saved = keys.associateWith { prefs.all[it] }
        fixture = DetailPilotFixture(inst.context.assets.open("detail-pilot-coast.png").use { it.readBytes() },
            inst.context.assets.open("playback-fixture.mp4").use { it.readBytes() })
        runBlocking { model.repo.library.initialize() }
        compose.runOnUiThread {
            NativeGlassProbe.reset()
            NativeGlassProbe.enabled = true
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
                            if (history.lastOrNull() != state) history.add(state)
                            NativeGlassProbe.onObservation(it)
                        }
                    ) { TvRootApp(model) { decoded.set(it) } }
                }
            }
        }
    }
    @After fun cleanup() {
        if (saved == null) return
        val prefs = activity.getSharedPreferences("cinema_settings", 0).edit()
        saved!!.forEach { (k,v) -> when (v) {
            null -> prefs.remove(k)
            is Boolean -> prefs.putBoolean(k,v)
            is String -> prefs.putString(k,v)
            is Int -> prefs.putInt(k,v)
            is Long -> prefs.putLong(k,v)
            is Float -> prefs.putFloat(k,v)
            is Set<*> -> @Suppress("UNCHECKED_CAST") prefs.putStringSet(k,v as Set<String>)
            else -> error("Unexpected preference type")
        } }
        check(prefs.commit())
        NativeGlassProbe.enabled = false
        if (::fixture.isInitialized) fixture.close()
        File(output, "$runId-trace.json").writeText(JSONObject()
            .put("sourceSha", args.getString("sourceSha")).put("apkSha256", args.getString("apkSha256"))
            .put("testApkSha256", args.getString("testApkSha256")).put("runId", runId)
            .put("scenario", args.getString("scenario")).put("requested", args.getString("quality"))
            .put("device", Build.MODEL).put("sdk", Build.VERSION.SDK_INT)
            .put("renderer", args.getString("renderer"))
            .put("refreshHz", activity.windowManager.defaultDisplay.refreshRate.toDouble())
            .put("widthPx", activity.resources.displayMetrics.widthPixels)
            .put("heightPx", activity.resources.displayMetrics.heightPixels)
            .put("policyHistory", JSONArray(history.toList())).put("events", events)
            .put("screens", screens).toString(2))
    }
    private fun item(n: Int, id: String = "series-$n"): MediaItem {
        val title = when (id) {
            "film-1" -> "深海来信 · 单片"
            "long-36" -> "深海来信：守塔人在漫长的冬夜收到来自遥远海岸的信"
            else -> if (id.startsWith("series-")) "深海来信 · $n 集" else "深海来信 · $id"
        }
        return MediaItem(id = id, title = title, poster = "${fixture.base}/art.png",
            backdrop = "${fixture.base}/art.png", year = "2025", category = "剧情",
            description = "一封漂来的信，让守塔人重新听见了海的声音。海雾散去，迟到的信改变了海岛的夏天。",
            source = TvSource("pilot", "测试片库", "${fixture.base}/provider"),
            episodes = (0 until n).map { "${fixture.base}/stream?episode=$it" },
            episodeNames = (0 until n).map { if (id == "long-36")
                "第 ${it+1} 集：穿越海雾寻找遗失在灯塔里的最后一封来信" else "第 ${it+1} 集" },
            episodeIds = (0 until n).map { "ep-$it" }, isTv = id != "film-1", playlistKnown = true)
    }
    private fun open(item: MediaItem, count: Int) {
        compose.runOnUiThread { model.open(item) }
        compose.waitUntil(20_000) { model.page == Page.DETAIL && !model.detailLoading && model.selected?.episodes?.size == count }
        compose.waitUntil(15_000) { decoded.get() == item.backdrop }
        compose.waitForIdle()
    }
    private fun key(code: Int) {
        if (code == KeyEvent.KEYCODE_BACK) {
            val t = SystemClock.uptimeMillis()
            inst.sendKeySync(KeyEvent(t,t,KeyEvent.ACTION_DOWN,code,0))
            inst.sendKeySync(KeyEvent(t,t,KeyEvent.ACTION_UP,code,0))
        } else inst.sendKeyDownUpSync(code)
        compose.waitForIdle()
        events.put(JSONObject().put("key",code).put("page", model.page.name)
            .put("playingEpisode", model.playingEpisode).put("timeNs",System.nanoTime()))
    }
    private fun tag(tag: String) = compose.onNodeWithTag(tag)
    private fun focus(tag: String) { tag(tag).assertIsFocused().assertIsDisplayed() }
    private fun awaitMessageClear() {
        compose.waitUntil(15000) {
            compose.mainClock.advanceTimeBy(100)
            model.message.isBlank()
        }
    }
    private fun shot(name: String, allowMessage: Boolean = false) {
        compose.waitForIdle()
        val dialog = compose.onAllNodes(isDialog()).fetchSemanticsNodes().isNotEmpty()
        val tier = if (quality == GlassQuality.ENHANCED) "FULL" else "BLUR"
        if (!dialog) compose.waitUntil(15000) {
            val d = compose.runOnUiThread { NativeGlassProbe.diagnostics.scopedSnapshot(model.page.name) }
            observation.get()?.actualMode?.name == tier && ! (observation.get()?.failed ?: true) &&
                if (tier == "FULL") d.fullDraws > 0 else d.blurDraws > 0
        }
        // A prior synthetic server may have closed while the test Activity was starting.
        // Allow the real transient banner to expire before capturing the native display.
        if (!allowMessage) awaitMessageClear()
        Thread.sleep(650) // Surface presentation is only awaited for screenshots.
        compose.waitForIdle()
        assertTrue("Unexpected transient message state", if (allowMessage) model.message.isNotBlank() else model.message.isBlank())
        val p = observation.get()
        val d = compose.runOnUiThread { NativeGlassProbe.diagnostics.scopedSnapshot(model.page.name) }
        PilotV2Evidence.capturePng(File(output, "$runId-$name.png"))
        screens.put(JSONObject().put("name", name).put("page",model.page.name)
            .put("rootMode",p?.actualMode?.name).put("failed",p?.failed).put("dialog",dialog)
            .put("rootMessageBlank",model.message.isBlank())
            .put("fullDraws",d.fullDraws).put("blurDraws",d.blurDraws)
            .put("basicDraws",d.basicDraws).put("sourcePresent",d.sourcePresentDraws))
    }
    private fun playAndReturn(index: Int, expectedTag: String) {
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(15_000) { model.page == Page.PLAYER && model.playingEpisode == index }
        repeat(5) { if (model.page == Page.PLAYER) key(KeyEvent.KEYCODE_BACK) }
        compose.waitUntil(10_000) { model.page == Page.DETAIL }
        focus(expectedTag)
    }
    @Test fun detailIntent() {
        val n = args.getString("episodes")?.toIntOrNull() ?: 101
        when (args.getString("scenario")) {
            "film" -> {
                open(item(1,"film-1"),1); focus("detail-play"); shot("film")
                playAndReturn(0,"detail-play")
            }
            "short" -> {
                open(item(12),12); focus("detail-play"); key(KeyEvent.KEYCODE_DPAD_DOWN)
                focus("detail-episode-first"); key(KeyEvent.KEYCODE_DPAD_RIGHT)
                focus("detail-episode:1"); shot("short-second")
                playAndReturn(1,"detail-episode:1")
            }
            "long-title" -> {
                open(item(36,"long-36"),36); key(KeyEvent.KEYCODE_DPAD_DOWN)
                focus("detail-episode-first"); shot("long-title")
                tag("detail-episode-preview").assertIsDisplayed()
                    .assertTextContains("穿越海雾寻找遗失在灯塔里的最后一封来信", substring = true)
            }
            "first-screens" -> {
                for (count in listOf(24, 36, 101)) {
                    open(item(count),count); focus("detail-play"); shot("primary-$count")
                    key(KeyEvent.KEYCODE_DPAD_DOWN); focus("detail-episode-first")
                    shot("first-$count")
                    key(KeyEvent.KEYCODE_DPAD_UP); focus("detail-play")
                }
            }
            "last-screens" -> {
                val grouped = args.getString("navigation") == "grouped"
                for (count in listOf(36, 101)) {
                    open(item(count),count); focus("detail-play")
                    key(KeyEvent.KEYCODE_DPAD_DOWN); focus("detail-episode-first")
                    if (grouped) {
                        key(KeyEvent.KEYCODE_DPAD_LEFT); focus("detail-episode-group:0")
                        key(KeyEvent.KEYCODE_DPAD_LEFT); focus("detail-episode-jump-last")
                        key(KeyEvent.KEYCODE_DPAD_CENTER)
                    } else {
                        repeat((count-1)/4) { key(KeyEvent.KEYCODE_DPAD_DOWN) }
                        repeat((count-1)%4) { key(KeyEvent.KEYCODE_DPAD_RIGHT) }
                    }
                    val last = "detail-episode:${count-1}"
                    focus(last); assertEquals(Page.DETAIL,model.page); shot("last-$count")
                    playAndReturn(count-1,last); shot("restored-last-$count")
                }
            }
            "shapes" -> {
                open(item(101),101); focus("detail-play")
                fun pressedShot(name: String, moveFocus: () -> Unit) {
                    val down = SystemClock.uptimeMillis()
                    inst.sendKeySync(KeyEvent(down, down, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0))
                    try {
                        shot(name)
                        // Move focus before releasing so no action can be activated.
                        moveFocus()
                    } finally {
                        inst.sendKeySync(KeyEvent(down, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP,
                            KeyEvent.KEYCODE_DPAD_CENTER, 0, 0, -1, 0, KeyEvent.FLAG_CANCELED))
                    }
                    compose.waitForIdle()
                    assertEquals(Page.DETAIL, model.page)
                }
                shot("shape-primary")
                pressedShot("shape-primary-pressed") {
                    key(KeyEvent.KEYCODE_DPAD_RIGHT); compose.onNodeWithText("换源").assertIsFocused()
                }
                compose.onNodeWithText("换源").assertIsFocused(); shot("shape-source")
                pressedShot("shape-source-pressed") {
                    key(KeyEvent.KEYCODE_DPAD_LEFT); focus("detail-play")
                }
                key(KeyEvent.KEYCODE_DPAD_DOWN); focus("detail-episode-first"); shot("shape-first-episode")
                pressedShot("shape-first-episode-pressed") {
                    key(KeyEvent.KEYCODE_DPAD_LEFT); focus("detail-episode-group:0")
                }
                shot("shape-first-group")
                for (index in 1..4) {
                    key(KeyEvent.KEYCODE_DPAD_RIGHT); focus("detail-episode-group:$index")
                }
                shot("shape-edge-group")
            }
            "groups" -> {
                open(item(n),n); key(KeyEvent.KEYCODE_DPAD_DOWN); focus("detail-episode-first")
                key(KeyEvent.KEYCODE_DPAD_LEFT); focus("detail-episode-group:0")
                key(KeyEvent.KEYCODE_DPAD_RIGHT); focus("detail-episode-group:1")
                assertEquals(Page.DETAIL, model.page); shot("group-focused")
                key(KeyEvent.KEYCODE_DPAD_CENTER); focus("detail-episode:24")
                key(KeyEvent.KEYCODE_DPAD_LEFT); focus("detail-episode-group:1")
                key(KeyEvent.KEYCODE_DPAD_RIGHT); focus("detail-episode-group:2")
                key(KeyEvent.KEYCODE_DPAD_DOWN); focus("detail-episode:48")
                key(KeyEvent.KEYCODE_DPAD_UP); focus("detail-episode:40")
                key(KeyEvent.KEYCODE_DPAD_DOWN); focus("detail-episode:48")
                assertEquals(Page.DETAIL,model.page)
            }
            "tail-boundary" -> {
                open(item(101),101); key(KeyEvent.KEYCODE_DPAD_DOWN)
                key(KeyEvent.KEYCODE_DPAD_LEFT); focus("detail-episode-group:0")
                key(KeyEvent.KEYCODE_DPAD_LEFT); focus("detail-episode-jump-last")
                key(KeyEvent.KEYCODE_DPAD_CENTER); focus("detail-episode:100")
                assertEquals(Page.DETAIL, model.page); shot("tail-101")
                key(KeyEvent.KEYCODE_DPAD_UP); focus("detail-episode:92")
                key(KeyEvent.KEYCODE_DPAD_DOWN); focus("detail-episode:100")
                for (index in 99 downTo 96) {
                    key(KeyEvent.KEYCODE_DPAD_LEFT); focus("detail-episode:$index")
                }
                key(KeyEvent.KEYCODE_DPAD_LEFT); focus("detail-episode-group:4")
                key(KeyEvent.KEYCODE_DPAD_LEFT); focus("detail-episode-group:3")
                assertEquals(Page.DETAIL,model.page)
                key(KeyEvent.KEYCODE_DPAD_CENTER); focus("detail-episode:72")
            }
            "last" -> {
                open(item(n),n); key(KeyEvent.KEYCODE_DPAD_DOWN); focus("detail-episode-first")
                key(KeyEvent.KEYCODE_DPAD_LEFT); focus("detail-episode-group:0")
                key(KeyEvent.KEYCODE_DPAD_LEFT); focus("detail-episode-jump-last")
                key(KeyEvent.KEYCODE_DPAD_CENTER); focus("detail-episode:${n-1}")
                assertEquals(Page.DETAIL,model.page); shot("last")
                playAndReturn(n-1,"detail-episode:${n-1}"); shot("restored-last")
            }
            "current" -> {
                val media = item(n)
                runBlocking { model.repo.saveProgress(media,125000, 30,1800000) }
                open(media,n); focus("detail-play")
                key(KeyEvent.KEYCODE_DPAD_DOWN); focus("detail-episode-first")
                key(KeyEvent.KEYCODE_DPAD_LEFT); focus("detail-episode-group:0")
                key(KeyEvent.KEYCODE_DPAD_LEFT); focus("detail-episode-jump-last")
                key(KeyEvent.KEYCODE_DPAD_LEFT); focus("detail-episode-jump-current")
                key(KeyEvent.KEYCODE_DPAD_CENTER); focus("detail-episode:30")
                assertEquals(Page.DETAIL, model.page); shot("current")
            }
            "resume-favorite" -> {
                val media = item(12)
                runBlocking { model.repo.saveProgress(media,125000,2,1800000); model.repo.toggleFavorite(media) }
                open(media,12); focus("detail-play"); shot("resume-favorite")
                key(KeyEvent.KEYCODE_DPAD_RIGHT); key(KeyEvent.KEYCODE_DPAD_RIGHT); key(KeyEvent.KEYCODE_DPAD_RIGHT)
                compose.onNodeWithText("已收藏 ✓").assertIsFocused()
                key(KeyEvent.KEYCODE_DPAD_CENTER)
                compose.waitUntil(5000) { !model.repo.isFavorite(media) }
                key(KeyEvent.KEYCODE_DPAD_CENTER)
                compose.waitUntil(5000) { model.repo.isFavorite(media) }
                assertEquals(125000L, model.repo.library.snapshot.progress(media,2)?.positionMs)
            }
            "watched" -> {
                val media = item(36)
                runBlocking {
                    model.repo.saveProgress(media, 1_790_000, 0, 1_800_000)
                    model.repo.saveProgress(media, 125_000, 2, 1_800_000)
                }
                open(media,36)
                assertTrue(model.episodeProgress(0)?.completed == true)
                key(KeyEvent.KEYCODE_DPAD_DOWN); focus("detail-episode-first")
                compose.onNodeWithText("已看完").assertIsDisplayed(); shot("watched")
                key(KeyEvent.KEYCODE_DPAD_RIGHT); focus("detail-episode:1")
                compose.onNodeWithText("已看完").assertDoesNotExist(); shot("unwatched")
                key(KeyEvent.KEYCODE_DPAD_RIGHT); focus("detail-episode:2")
                assertEquals("当前集 · 2分", tag("detail-episode:2").fetchSemanticsNode().config[SemanticsProperties.StateDescription])
                shot("current-progress")
            }
            "notice" -> {
                open(item(101),101); focus("detail-play")
                val message = "当前片源检测完成，服务器已返回媒体响应。请核对网络和片源状态后继续播放，必要时可在更多操作中重新检测。"
                compose.runOnUiThread { model.showTransientMessage(message) }
                val banner = tag("detail-transient-notice")
                banner.assertIsDisplayed()
                fun separate(target: String) {
                    val b = banner.getUnclippedBoundsInRoot()
                    val t = tag(target).getUnclippedBoundsInRoot()
                    assertTrue("Notice overlaps $target: $b / $t",
                        b.right <= t.left || b.left >= t.right || b.bottom <= t.top || b.top >= t.bottom)
                }
                separate("detail-back"); separate("detail-title"); separate("detail-play")
                shot("notice-primary", allowMessage = true)
                key(KeyEvent.KEYCODE_DPAD_DOWN); focus("detail-episode-first")
                banner.assertIsDisplayed(); separate("detail-episode-first")
                awaitMessageClear()
                key(KeyEvent.KEYCODE_DPAD_LEFT); focus("detail-episode-group:0")
                key(KeyEvent.KEYCODE_DPAD_LEFT); focus("detail-episode-jump-last")
                key(KeyEvent.KEYCODE_DPAD_CENTER); focus("detail-episode:100")
                compose.runOnUiThread { model.showTransientMessage(message) }
                banner.assertIsDisplayed(); separate("detail-episode:100")
                shot("notice-scrolled", allowMessage = true)
                shot("notice-cleared")
            }
            "loading-retry" -> {
                val gate = fixture.hold("loading")
                compose.runOnUiThread { model.open(item(0,"loading")) }
                compose.waitUntil(10000) { model.detailLoading }
                focus("detail-play"); shot("loading")
                key(KeyEvent.KEYCODE_DPAD_CENTER)
                compose.waitUntil(5000) { !model.detailLoading }
                gate.countDown()
                fixture.fail = true
                compose.runOnUiThread { model.open(item(0,"failure")) }
                compose.waitUntil(15000) { !model.detailLoading && model.detailError.isNotBlank() }
                tag("detail-error").assertIsDisplayed(); shot("error")
                fixture.fail = false
                key(KeyEvent.KEYCODE_DPAD_CENTER)
                compose.waitUntil(15000) { !model.detailLoading && model.detailError.isBlank() && model.selected?.episodes?.size == 36 }
                focus("detail-play"); shot("recovered")
            }
            "empty" -> {
                open(item(0,"empty"),0)
                compose.onNodeWithText("当前片源没有可播放地址").assertIsDisplayed()
                shot("empty")
            }
            "detail-dialogs" -> {
                open(item(12),12); focus("detail-play")
                key(KeyEvent.KEYCODE_DPAD_RIGHT) // source (no resume)
                key(KeyEvent.KEYCODE_DPAD_CENTER)
                focus("detail-source-search"); shot("source-dialog")
                key(KeyEvent.KEYCODE_BACK); compose.waitUntil(5000) { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
                compose.onNodeWithText("换源").assertIsFocused()
                key(KeyEvent.KEYCODE_DPAD_RIGHT); key(KeyEvent.KEYCODE_DPAD_RIGHT)
                focus("detail-more"); key(KeyEvent.KEYCODE_DPAD_CENTER)
                compose.onNodeWithText("返回详情").assertIsFocused(); shot("more-dialog")
                repeat(12) {
                    if (!runCatching { compose.onNodeWithText("片库状态").assertIsFocused(); true }.getOrDefault(false))
                        key(KeyEvent.KEYCODE_DPAD_DOWN)
                }
                compose.onNodeWithText("片库状态").assertIsFocused()
                key(KeyEvent.KEYCODE_DPAD_CENTER)
                compose.onNodeWithText("取消").assertIsFocused(); shot("library-status-dialog")
                key(KeyEvent.KEYCODE_BACK); focus("detail-more")
            }
            "reduced-motion" -> {
                compose.runOnUiThread { model.updateReducedMotion(true) }
                open(item(12),12); focus("detail-play")
                compose.waitUntil(10000) { observation.get()?.decision?.animationsEnabled == false }
                key(KeyEvent.KEYCODE_DPAD_DOWN); focus("detail-episode-first")
                key(KeyEvent.KEYCODE_DPAD_UP); focus("detail-play"); shot("reduced")
            }
            else -> error("Unknown scenario")
        }
    }

    private data class Step(val key: Int, val tag: String, val axis: String) {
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

    /** Equivalent end-of-series task. Navigation differs intentionally; report steps separately. */
    @Test fun navigateToLastEpisodeTask() {
        val n = args.getString("episodes")!!.toInt()
        require(n in listOf(36, 101))
        val nav = args.getString("navigation")
        require(nav in listOf("v1", "grouped"))
        open(item(n), n)
        focus("detail-play")
        val tier = if (quality == GlassQuality.ENHANCED) "FULL" else "BLUR"
        compose.waitUntil(15000) {
            val d = compose.runOnUiThread { NativeGlassProbe.diagnostics.scopedSnapshot("DETAIL") }
            observation.get()?.actualMode?.name == tier && if (tier == "FULL") d.fullDraws > 0 else d.blurDraws > 0
        }
        // Screenshot waits are deliberately absent from this measured window.
        compose.runOnUiThread {
            history.clear()
            val p = checkNotNull(observation.get())
            history.add("${p.actualMode.name}:${p.failed}:${p.decision.animationsEnabled}")
            NativeGlassProbe.diagnostics.clearScope("DETAIL")
        }
        val owner = compose.onRoot().fetchSemanticsNode().root?.semanticsOwner ?: error("No semantics owner")
        val current = AtomicReference<Step?>()
        val steps = mutableListOf<Step>()
        val frames = Collections.synchronizedList(mutableListOf<JSONObject>())
        val thread = HandlerThread("detail-v2-frames").apply { start() }
        val handler = Handler(thread.looper)
        val listener = Window.OnFrameMetricsAvailableListener { _, m, dropped ->
            frames += JSONObject().put("vsyncNs", m.getMetric(FrameMetrics.VSYNC_TIMESTAMP))
                .put("totalNs", m.getMetric(FrameMetrics.TOTAL_DURATION))
                .put("deadlineNs", if (Build.VERSION.SDK_INT >= 31) m.getMetric(FrameMetrics.DEADLINE) else -1L)
                .put("droppedCallbacks", dropped)
        }
        val draw = ViewTreeObserver.OnDrawListener {
            current.get()?.let { s ->
                if (s.dispatch > 0 && s.draw == 0L && focused(owner.rootSemanticsNode, s.tag))
                    s.draw = System.nanoTime()
            }
        }
        lateinit var original: Window.Callback
        compose.runOnUiThread {
            val w = activity.window
            w.addOnFrameMetricsAvailableListener(listener, handler)
            w.decorView.viewTreeObserver.addOnDrawListener(draw)
            original = w.callback
            w.callback = object : Window.Callback by original {
                override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                    val s = current.get()
                    if (s != null && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 &&
                        event.keyCode == s.key && s.dispatch == 0L) s.dispatch = System.nanoTime()
                    val handled = original.dispatchKeyEvent(event)
                    if (s != null && event.action == KeyEvent.ACTION_DOWN) s.handled = handled
                    return handled
                }
            }
        }
        fun press(code: Int, target: String, axis: String) {
            val s = Step(code, target, axis)
            steps.add(s); current.set(s)
            inst.sendKeyDownUpSync(code)
            compose.waitUntil(8000) { s.draw > 0 }
            focus(target)
            val fence = CountDownLatch(1)
            compose.runOnUiThread {
                Choreographer.getInstance().postFrameCallback {
                    Choreographer.getInstance().postFrameCallback { fence.countDown() }
                }
            }
            check(fence.await(5, TimeUnit.SECONDS))
            s.end = System.nanoTime(); current.set(null)
        }
        val start = System.nanoTime()
        try {
            press(KeyEvent.KEYCODE_DPAD_DOWN, "detail-episode-first", "entry")
            if (nav == "grouped") {
                press(KeyEvent.KEYCODE_DPAD_LEFT, "detail-episode-group:0", "group-navigation")
                press(KeyEvent.KEYCODE_DPAD_LEFT, "detail-episode-jump-last", "group-navigation")
                press(KeyEvent.KEYCODE_DPAD_CENTER, "detail-episode:${n-1}", "jump")
            } else {
                val row = (n-1)/4
                for (r in 1..row) press(KeyEvent.KEYCODE_DPAD_DOWN, "detail-episode:${r*4}", "vertical")
                for (c in 1..((n-1)%4)) press(KeyEvent.KEYCODE_DPAD_RIGHT, "detail-episode:${row*4+c}", "horizontal")
            }
            assertEquals(Page.DETAIL, model.page)
            val d = compose.runOnUiThread { NativeGlassProbe.diagnostics.scopedSnapshot("DETAIL") }
            assertEquals(0, d.basicDraws)
            assertTrue(d.sourcePresentDraws > 0)
            assertTrue(if (tier == "FULL") d.fullDraws > 0 && d.blurDraws == 0 else d.blurDraws > 0 && d.fullDraws == 0)
            assertTrue(history.all { it == "$tier:false:true" })
        } finally {
            val end = System.nanoTime()
            compose.runOnUiThread {
                activity.window.callback = original
                activity.window.decorView.viewTreeObserver.removeOnDrawListener(draw)
                activity.window.removeOnFrameMetricsAvailableListener(listener)
            }
            val drain = CountDownLatch(1)
            handler.post { drain.countDown() }; drain.await(5, TimeUnit.SECONDS); thread.quitSafely()
            val d = compose.runOnUiThread { NativeGlassProbe.diagnostics.scopedSnapshot("DETAIL") }
            File(output, "$runId-task.json").writeText(JSONObject()
                .put("sourceSha", args.getString("sourceSha")).put("apkSha256", args.getString("apkSha256"))
                .put("testApkSha256", args.getString("testApkSha256")).put("runId", runId)
                .put("navigation", nav).put("episodes", n).put("requested", tier)
                .put("policyHistory", JSONArray(history.toList())).put("fullDraws", d.fullDraws)
                .put("blurDraws", d.blurDraws).put("basicDraws", d.basicDraws)
                .put("sourcePresent", d.sourcePresentDraws).put("startNs", start).put("endNs", end)
                .put("device", Build.MODEL).put("sdk", Build.VERSION.SDK_INT).put("renderer", args.getString("renderer"))
                .put("refreshHz", activity.windowManager.defaultDisplay.refreshRate.toDouble())
                .put("inputs", JSONArray(steps.map { JSONObject().put("key",it.key).put("tag",it.tag)
                    .put("axis",it.axis).put("dispatchNs",it.dispatch).put("focusDrawNs",it.draw)
                    .put("endNs",it.end).put("handled",it.handled) }))
                .put("frames", JSONArray(frames.toList()))
                .put("scope", "Window dispatch to onDraw with matching focused semantics; not physical presentation")
                .toString(2))
        }
        assertTrue(steps.all { it.dispatch > 0 && it.draw >= it.dispatch && it.end >= it.draw })
    }
}
