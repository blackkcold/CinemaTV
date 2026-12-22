package dev.cinematv

import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.view.Choreographer
import android.view.KeyEvent
import android.view.ViewTreeObserver
import android.view.Window
import android.view.FrameMetrics
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.cinematv.perf.NativeGlassProbe
import dev.cinematv.perf.NativePerfProbe
import dev.cinematv.ui.LocalOpticalGlass
import dev.cinematv.ui.tv.TvRootApp
import dev.cinematv.ui.tv.design.GlassQuality
import dev.cinematv.ui.tv.components.LocalGlassDrawDiagnostics
import dev.cinematv.ui.tv.components.LocalGlassDrawScope
import dev.cinematv.ui.tv.components.LocalProductionGlassObserver
import dev.cinematv.ui.typography.CinemaNotoProvider
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Real system D-pad input on the synthetic TV host. Draw timestamps are window observations,
 * not display presentation. See scripts/tv-focus-performance/analyze.py for pairing rules. */
@RunWith(AndroidJUnit4::class)
class TvFocusNavigationPerformanceTest {
    private val compose = createAndroidComposeRule<TvTestActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(TvTestLibraryIsolationRule()).around(compose)

    @OptIn(ExperimentalComposeUiApi::class)
    @Test fun homeRowsAndNavigationTabs() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val args = InstrumentationRegistry.getArguments()
        val sha = args.getString("sourceSha").orEmpty()
        val apkHash = args.getString("apkSha256").orEmpty()
        val renderer = args.getString("renderer").orEmpty()
        val runId = args.getString("runId").orEmpty()
        val quality = GlassQuality.valueOf(args.getString("glassQuality") ?: "AUTO")
        assumeTrue("Dedicated TV focus measurement requires explicit run parameters", sha.isNotBlank())
        val cycles = (args.getString("cycles")?.toIntOrNull() ?: 4).coerceIn(1, 20)
        require(sha.matches(Regex("[0-9a-f]{40}")) && apkHash.matches(Regex("[0-9a-f]{64}")))
        require(renderer.isNotBlank() && runId.matches(Regex("[a-zA-Z0-9_-]{1,80}")))
        val activity = compose.activity
        val previousQuality = activity.model.glassQuality
        val previousOpticalGlass = activity.model.opticalGlassEnabled
        val installed = File(activity.applicationInfo.sourceDir)
        val digest = MessageDigest.getInstance("SHA-256")
        installed.inputStream().use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        check(digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) } == apkHash) {
            "Installed APK does not match the supplied hash"
        }

        val fixture = UiFixtureServer(instrumentation.context).apply { homeCatalog = true }
        val draws = Collections.synchronizedList(mutableListOf<Long>())
        val focusEvents = Collections.synchronizedList(mutableListOf<JSONObject>())
        val frames = Collections.synchronizedList(mutableListOf<JSONObject>())
        val inputs = mutableListOf<JSONObject>()
        val metricThread = HandlerThread("tv-focus-frame-metrics").apply { start() }
        val metricHandler = Handler(metricThread.looper)
        val listener = Window.OnFrameMetricsAvailableListener { _, metric, dropped ->
            frames += JSONObject()
                .put("vsyncNs", metric.getMetric(FrameMetrics.VSYNC_TIMESTAMP))
                .put("totalNs", metric.getMetric(FrameMetrics.TOTAL_DURATION))
                .put("deadlineNs", if (Build.VERSION.SDK_INT >= 31) metric.getMetric(FrameMetrics.DEADLINE) else -1L)
                .put("droppedCallbacks", dropped)
        }
        lateinit var semanticsOwner: SemanticsOwner
        fun matchesFocused(node: SemanticsNode, expected: String, navigation: Boolean): Boolean {
            val config = node.config
            if (config.contains(SemanticsProperties.Focused) && config[SemanticsProperties.Focused]) {
                val labels = buildList {
                    if (config.contains(SemanticsProperties.Text)) addAll(config[SemanticsProperties.Text].map { it.text })
                    if (config.contains(SemanticsProperties.ContentDescription)) addAll(config[SemanticsProperties.ContentDescription])
                }
                var parent: SemanticsNode? = node
                var inNavigation = false
                while (parent != null) {
                    val properties = parent.config
                    if (properties.contains(SemanticsProperties.TestTag) &&
                        properties[SemanticsProperties.TestTag] == "tv-main-navigation") inNavigation = true
                    parent = parent.parent
                }
                if (expected in labels && navigation == inNavigation) return true
            }
            return node.children.any { matchesFocused(it, expected, navigation) }
        }
        var originalCallback: Window.Callback? = null
        var activeInput: JSONObject? = null
        val observing = AtomicBoolean(false)
        val drawListener = ViewTreeObserver.OnDrawListener {
            val drawNs = System.nanoTime()
            draws += drawNs
            val step = activeInput
            if (observing.get() && step != null && step.has("dispatchNs") && !step.has("focusObservedNs")) {
                val expected = step.optString("expected")
                if (matchesFocused(semanticsOwner.rootSemanticsNode, expected, step.optString("path").startsWith("tab-"))) {
                    val observedNs = System.nanoTime()
                    step.put("focusObservedNs", observedNs).put("focusDrawNs", drawNs)
                    focusEvents += JSONObject().put("observedNs", observedNs).put("drawNs", drawNs)
                        .put("text", expected).put("path", step.optString("path"))
                }
            }
        }
        try {
            NativePerfProbe.enabled = true
            NativeGlassProbe.enabled = true
            NativeGlassProbe.reset()
            NativePerfProbe.reset()
            compose.runOnUiThread {
                val model = activity.model
                // Match MainActivity's probe providers while keeping TvTestActivity as the host.
                activity.setContent {
                    CinemaNotoProvider {
                        CompositionLocalProvider(
                            LocalOpticalGlass provides model.opticalGlassEnabled,
                            LocalProductionGlassObserver provides { NativeGlassProbe.onObservation(it) },
                            LocalGlassDrawDiagnostics provides NativeGlassProbe.diagnostics,
                            LocalGlassDrawScope provides "root",
                        ) { TvRootApp(model) }
                    }
                }
                model.updateReducedMotion(false)
                model.updateGlassQuality(quality)
                model.repo.configureMetadata(fixture.base, "offline-fixture-token")
                model.serverAddress = fixture.base
                model.connect()
                model.navigate(Page.HOME)
            }
            compose.waitUntil(20000) {
                activity.model.authorized && activity.model.featured.size == 24 && activity.model.tvShows.size == 24
            }
            compose.onNodeWithText("观看详情").assertIsFocused()
            semanticsOwner = compose.onRoot().fetchSemanticsNode().root?.semanticsOwner
                ?: error("Compose semantics owner unavailable")
            compose.runOnUiThread {
                val window = activity.window
                window.addOnFrameMetricsAvailableListener(listener, metricHandler)
                window.decorView.viewTreeObserver.addOnDrawListener(drawListener)
                originalCallback = window.callback
                val delegate = window.callback
                window.callback = object : Window.Callback by delegate {
                    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount != 0 || !observing.get())
                            return delegate.dispatchKeyEvent(event)
                        val step = activeInput
                        if (step != null && step.optInt("keyCode") == event.keyCode && !step.has("dispatchNs"))
                            step.put("dispatchNs", System.nanoTime())
                        val handled = delegate.dispatchKeyEvent(event)
                        step?.put("handled", handled)
                        return handled
                    }
                }
                NativeGlassProbe.reset()
                observing.set(true)
            }
            fun press(key: Int, label: String, expected: String, description: Boolean = false) {
                val step = JSONObject().put("keyCode", key).put("path", label).put("expected", expected)
                    .put("startNs", System.nanoTime())
                inputs += step
                compose.runOnUiThread { activeInput = step }
                instrumentation.sendKeyDownUpSync(key)
                val correct = runCatching {
                    if (description) compose.onNodeWithContentDescription(expected).assertIsFocused()
                    else compose.onNodeWithText(expected).assertIsFocused()
                }.isSuccess
                step.put("correctFocus", correct)
                // Allow two actual frame callbacks to be observed before the next input. This
                // fence is outside the latency calculation and never supplies a draw timestamp.
                val fence = CountDownLatch(1)
                compose.runOnUiThread {
                    Choreographer.getInstance().postFrameCallback {
                        Choreographer.getInstance().postFrameCallback { fence.countDown() }
                    }
                }
                step.put("frameFenceObserved", fence.await(2, TimeUnit.SECONDS))
                step.put("endNs", System.nanoTime())
            }
            repeat(cycles) {
                press(KeyEvent.KEYCODE_DPAD_DOWN, "home-hero-to-featured", fixture.title(0), true)
                press(KeyEvent.KEYCODE_DPAD_DOWN, "home-featured-to-series", fixture.title(0, true), true)
                press(KeyEvent.KEYCODE_DPAD_UP, "home-series-to-featured", fixture.title(0), true)
                press(KeyEvent.KEYCODE_DPAD_UP, "home-featured-to-hero", "观看详情")
            }
            compose.onNodeWithText("精选").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
            compose.onNodeWithText("精选").assertIsFocused()
            repeat(cycles) {
                press(KeyEvent.KEYCODE_DPAD_RIGHT, "tab-home-to-movies", "电影")
                press(KeyEvent.KEYCODE_DPAD_RIGHT, "tab-movies-to-series", "剧集")
                press(KeyEvent.KEYCODE_DPAD_LEFT, "tab-series-to-movies", "电影")
                press(KeyEvent.KEYCODE_DPAD_LEFT, "tab-movies-to-home", "精选")
            }
            compose.runOnUiThread {
                observing.set(false)
                originalCallback?.let { activity.window.callback = it }
                activity.window.decorView.viewTreeObserver.removeOnDrawListener(drawListener)
                activity.window.removeOnFrameMetricsAvailableListener(listener)
            }
            val drained = CountDownLatch(1)
            metricHandler.post { drained.countDown() }
            check(drained.await(5, TimeUnit.SECONDS))
            val result = JSONObject().put("schema", 2).put("sourceSha", sha).put("apkSha256", apkHash)
                .put("requestedGlassQuality", quality.name)
                .put("renderer", renderer).put("runId", runId).put("cycles", cycles)
                .put("device", Build.MODEL).put("sdk", Build.VERSION.SDK_INT).put("abi", Build.SUPPORTED_ABIS.joinToString())
                .put("refreshHz", activity.windowManager.defaultDisplay.refreshRate.toDouble())
                .put("widthPx", activity.resources.displayMetrics.widthPixels)
                .put("heightPx", activity.resources.displayMetrics.heightPixels)
                .put("actualDrawnTier", NativeGlassProbe.drawnTier() ?: JSONObject.NULL)
                .put("drawCounts", JSONObject(NativeGlassProbe.drawCounts()))
                .put("sourcePresentDraws", NativeGlassProbe.sourcePresentDraws())
                .put("inputs", JSONArray(inputs)).put("windowDrawNs", JSONArray(draws.toList()))
                .put("focusEvents", JSONArray(focusEvents.toList())).put("frames", JSONArray(frames.toList()))
                .put("appliedStates", JSONArray(NativePerfProbe.snapshot().map {
                    JSONObject().put("appliedNs", it.appliedNs).put("page", it.page)
                        .put("focusKey", it.focusKey ?: JSONObject.NULL)
                }))
                .put("scope", "Dispatch to window onDraw with matching Compose focus semantics; not display presentation")
            val outputRoot = if (args.getString("privateOutput") == "true") activity.filesDir
                else activity.getExternalFilesDir(null)
            val output = File(outputRoot, "tv-focus-performance/$runId.json")
            output.parentFile?.mkdirs()
            output.writeText(result.toString(2))
            assertTrue("Incorrect or missing focus; trace saved to ${output.absolutePath}", inputs.all { it.optBoolean("correctFocus") && it.has("dispatchNs") })
            assertTrue("No actual glass tier drawn; trace saved to ${output.absolutePath}", NativeGlassProbe.drawnTier() != null)
        } finally {
            compose.runOnUiThread {
                observing.set(false)
                activity.model.updateGlassQuality(previousQuality)
                activity.model.setOpticalGlass(previousOpticalGlass)
                originalCallback?.let { activity.window.callback = it }
                runCatching { activity.window.decorView.viewTreeObserver.removeOnDrawListener(drawListener) }
                runCatching { activity.window.removeOnFrameMetricsAvailableListener(listener) }
            }
            NativePerfProbe.enabled = false
            NativeGlassProbe.enabled = false
            metricThread.quitSafely()
            fixture.close()
        }
    }
}
