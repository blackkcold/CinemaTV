package dev.cinematv

import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.view.FrameMetrics
import android.view.KeyEvent
import android.view.ViewTreeObserver
import android.view.Window
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.cinematv.perf.NativeGlassProbe
import dev.cinematv.ui.LocalOpticalGlass
import dev.cinematv.ui.tv.TvRootApp
import dev.cinematv.ui.tv.components.LocalGlassDrawDiagnostics
import dev.cinematv.ui.tv.components.LocalGlassDrawScope
import dev.cinematv.ui.tv.components.LocalProductionGlassObserver
import dev.cinematv.ui.tv.design.GlassQuality
import dev.cinematv.ui.tv.design.TvPerformancePreference
import dev.cinematv.ui.shared.presentationKey
import dev.cinematv.ui.typography.CinemaNotoProvider
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.io.File
import java.security.MessageDigest

/**
 * Wall-clock input and window-draw observations. No Compose test clock is installed.
 * The focus bookmark is checked at draw time and semantics are inspected outside timing.
 * Window draws and FrameMetrics are not display presentation timestamps.
 */
@RunWith(AndroidJUnit4::class)
class TvLegacyPerformanceTest {
    @get:Rule val isolation = TvTestLibraryIsolationRule()

    @Test fun realRemoteRoundTrips() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val args = InstrumentationRegistry.getArguments()
        val runId = args.getString("legacyRunId").orEmpty()
        assumeTrue("Legacy performance requires explicit isolated-run parameters", runId.isNotEmpty())
        require(runId.matches(Regex("[a-f0-9]{32}")))
        require(args.getString("sourceSha").orEmpty().matches(Regex("[a-f0-9]{40}")))
        fun apkHash(file: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
            File(file).inputStream().use { input ->
                val buffer = ByteArray(65536)
                while (true) {
                    val size = input.read(buffer)
                    if (size < 0) break
                    digest.update(buffer, 0, size)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
        }
        require(apkHash(instrumentation.targetContext.applicationInfo.sourceDir) == args.getString("apkSha256"))
        require(apkHash(instrumentation.context.applicationInfo.sourceDir) == args.getString("testApkSha256"))
        require(Build.VERSION.SDK_INT == args.getString("expectedApi")?.toIntOrNull())
        val fixture = UiFixtureServer(instrumentation.context).apply { homeCatalog = true }
        val thread = HandlerThread("legacy-frame-metrics").apply { start() }
        val handler = Handler(thread.looper)
        val frames = Collections.synchronizedList(mutableListOf<JSONObject>())
        val steps = mutableListOf<JSONObject>()
        var active: JSONObject? = null
        var host: TvTestActivity? = null
        var stage = "setup"
        var pressIndex = 0
        val draw = ViewTreeObserver.OnDrawListener {
            val now = System.nanoTime()
            val step = active
            val model = host?.model
            if (step != null && model != null && step.has("dispatchNs") && !step.has("matchedDrawNs")) {
                val mark = model.focusCoordinator.last(model.focusRoute)
                if (model.page == Page.HOME && mark != null && mark.region == step.optString("region") &&
                    mark.itemKey == step.optString("itemKey")) step.put("matchedDrawNs", now)
            }
        }
        val metric = Window.OnFrameMetricsAvailableListener { _, m, dropped ->
            frames.add(JSONObject().put("vsyncNs", m.getMetric(FrameMetrics.VSYNC_TIMESTAMP))
                .put("totalNs", m.getMetric(FrameMetrics.TOTAL_DURATION))
                .put("deadlineNs", if (Build.VERSION.SDK_INT >= 31) m.getMetric(FrameMetrics.DEADLINE) else -1L)
                .put("droppedCallbacks", dropped))
        }
        fun waitFor(description: String, predicate: () -> Boolean) {
            val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(15)
            while (System.nanoTime() < until) {
                if (predicate()) return
                Thread.sleep(50)
            }
            error("Timed out: $description")
        }
        fun focusedSemantics(view: View, expected: String): Boolean {
            fun getter(o: Any, name: String): Any? =
                o.javaClass.methods.firstOrNull { it.name == name && it.parameterCount == 0 }?.invoke(o)
            fun config(node: Any): Map<String, Any?> =
                (getter(node, "getConfig") as? Iterable<*>)?.mapNotNull { entry ->
                    val pair = entry as? Map.Entry<*, *> ?: return@mapNotNull null
                    val key = pair.key?.let { getter(it, "getName") } as? String ?: return@mapNotNull null
                    key to pair.value
                }?.toMap().orEmpty()
            fun children(node: Any) = (getter(node, "getChildren") as? Iterable<*>)?.filterNotNull().orEmpty()
            fun label(node: Any): Boolean = config(node).values.any { it?.toString()?.contains(expected) == true } ||
                children(node).any { label(it) }
            fun matches(node: Any): Boolean = (config(node)["Focused"] == true && label(node)) ||
                children(node).any { matches(it) }
            fun visit(v: View): Boolean {
                if (v.javaClass.name == "androidx.compose.ui.platform.AndroidComposeView") {
                    val root = getter(v, "getSemanticsOwner")?.let { getter(it, "getRootSemanticsNode") }
                    if (root != null && matches(root)) return true
                }
                return v is ViewGroup && (0 until v.childCount).any { visit(v.getChildAt(it)) }
            }
            return visit(view)
        }
        try {
            NativeGlassProbe.enabled = true
            NativeGlassProbe.reset()
            ActivityScenario.launch(TvTestActivity::class.java).use { scenario ->
                var activity: TvTestActivity? = null
                var previousPreference = TvPerformancePreference.SYSTEM
                var previousQuality = GlassQuality.AUTO
                var previousMotion = false
                try {
                scenario.onActivity { a ->
                    activity = a
                    host = a
                    val model = a.model
                    previousPreference = model.tvPerformancePreference
                    previousQuality = model.glassQuality
                    previousMotion = model.reducedMotion
                    model.updateReducedMotion(false)
                    model.updateGlassQuality(GlassQuality.AUTO)
                    model.updateTvPerformancePreference(TvPerformancePreference.SMOOTH)
                    a.setContent {
                        CinemaNotoProvider {
                            CompositionLocalProvider(
                                LocalOpticalGlass provides model.opticalGlassEnabled,
                                LocalProductionGlassObserver provides { NativeGlassProbe.onObservation(it) },
                                LocalGlassDrawDiagnostics provides NativeGlassProbe.diagnostics,
                                LocalGlassDrawScope provides "root",
                            ) { TvRootApp(model) }
                        }
                    }
                    model.repo.configureMetadata(fixture.base, "offline-fixture-token")
                    model.serverAddress = fixture.base
                    model.connect()
                    model.navigate(Page.HOME)
                }
                val a = checkNotNull(activity)
                fun mainCheck(check: () -> Boolean): Boolean {
                    var result = false
                    instrumentation.runOnMainSync { result = check() }
                    return result
                }
                stage = "fixture"
                waitFor("fixture home") { mainCheck { a.model.authorized && a.model.featured.size == 24 } }
                stage = "initial-hero"
                waitFor("hero focus") { mainCheck {
                    val mark = a.model.focusCoordinator.last(a.model.focusRoute)
                    a.window.decorView.hasWindowFocus() && a.model.page == Page.HOME &&
                        mark != null && mark.region == "hero" && mark.itemKey == "primary" &&
                        focusedSemantics(a.window.decorView, "观看详情")
                } }
                var firstKey = ""
                instrumentation.runOnMainSync { firstKey = a.model.featured.first().presentationKey }
                if (Build.VERSION.SDK_INT < 34) check(mainCheck { a.window.attributes.preferredRefreshRate == 0f })
                val delegate = a.window.callback
                instrumentation.runOnMainSync {
                    a.window.addOnFrameMetricsAvailableListener(metric, handler)
                    a.window.decorView.viewTreeObserver.addOnDrawListener(draw)
                    a.window.callback = object : Window.Callback by delegate {
                        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                            val step = active
                            if (step != null && event.action == KeyEvent.ACTION_DOWN &&
                                event.repeatCount == 0 && event.keyCode == step.optInt("keyCode")) {
                                step.put("dispatchNs", System.nanoTime())
                                val handled = delegate.dispatchKeyEvent(event)
                                step.put("handled", handled)
                                return handled
                            }
                            return delegate.dispatchKeyEvent(event)
                        }
                    }
                }
                try {
                    fun press(key: Int, path: String, region: String, itemKey: String, expected: String) {
                        pressIndex++
                        stage = "dispatch"
                        val step = JSONObject().put("keyCode", key).put("path", path).put("expected", expected)
                            .put("region", region).put("itemKey", itemKey)
                        steps.add(step)
                        instrumentation.runOnMainSync { active = step }
                        instrumentation.sendKeyDownUpSync(key)
                        stage = "matched-draw"
                        waitFor("matched root draw $expected") { mainCheck { step.has("matchedDrawNs") } }
                        stage = "semantics"
                        check(mainCheck { focusedSemantics(a.window.decorView, expected) }) { "Focus semantics mismatch: $expected" }
                        step.put("correctFocus", true)
                        step.put("focusVerifiedNs", System.nanoTime())
                        instrumentation.runOnMainSync {
                            step.put("endNs", System.nanoTime())
                            active = null
                        }
                    }
                    repeat(4) {
                        press(KeyEvent.KEYCODE_DPAD_DOWN, "hero-to-featured", "rail:featured", firstKey, fixture.title(0))
                        press(KeyEvent.KEYCODE_DPAD_UP, "featured-to-hero", "hero", "primary", "观看详情")
                    }
                    stage = "frame-drain"
                    instrumentation.runOnMainSync { a.window.removeOnFrameMetricsAvailableListener(metric) }
                    val drained = CountDownLatch(1)
                    handler.post { drained.countDown() }
                    check(drained.await(5, TimeUnit.SECONDS))
                    stage = "result"
                    val result = JSONObject().put("schema", 1).put("sdk", Build.VERSION.SDK_INT)
                        .put("device", Build.MODEL).put("abi", Build.SUPPORTED_ABIS.joinToString())
                        .put("refreshHz", a.windowManager.defaultDisplay.refreshRate.toDouble())
                        .put("sourceSha", args.getString("sourceSha")).put("apkSha256", args.getString("apkSha256"))
                        .put("testApkSha256", args.getString("testApkSha256")).put("runId", runId)
                        .put("requestedQuality", "AUTO").put("performancePreference", "SMOOTH")
                        .put("actualDrawnTier", NativeGlassProbe.drawnTier() ?: JSONObject.NULL)
                        .put("drawCounts", JSONObject(NativeGlassProbe.drawCounts()))
                        .put("inputs", JSONArray(steps)).put("frames", JSONArray(synchronized(frames) { frames.toList() }))
                        .put("scope", "Real input to window draw matching focus bookmark; semantics verified afterwards. No display presentation measurement.")
                    a.filesDir.resolve("legacy-perf-$runId.json").writeText(result.toString())
                    assertTrue("Missing dispatch or handled input", steps.all {
                        it.has("dispatchNs") && it.optBoolean("handled") && it.optBoolean("correctFocus") && it.has("matchedDrawNs")
                    })
                    assertTrue("No glass draw observed", NativeGlassProbe.drawnTier() != null)
                    if (Build.VERSION.SDK_INT < 31) check(NativeGlassProbe.drawnTier() == "BASIC")
                } finally {
                    instrumentation.runOnMainSync {
                        a.window.callback = delegate
                        a.window.decorView.viewTreeObserver.removeOnDrawListener(draw)
                        runCatching { a.window.removeOnFrameMetricsAvailableListener(metric) }
                    }
                }
                } catch (failure: Throwable) {
                    val context = JSONObject().put("stage", stage).put("pressIndex", pressIndex)
                        .put("exceptionType", failure.javaClass.simpleName)
                        .put("target", active?.optString("path") ?: stage)
                    val stack = failure.stackTrace.filter {
                        it.className.startsWith("dev.cinematv.TvLegacyPerformanceTest") && it.lineNumber > 0
                    }.take(4).map {
                        JSONObject().put("method", it.methodName).put("line", it.lineNumber)
                    }
                    context.put("stack", JSONArray(stack))
                    runCatching {
                        instrumentation.runOnMainSync {
                            val a = host
                            val model = a?.model
                            val mark = model?.focusCoordinator?.last(model.focusRoute)
                            context.put("page", model?.page?.name)
                                .put("windowFocus", a?.window?.decorView?.hasWindowFocus())
                                .put("heroFocused", a != null && focusedSemantics(a.window.decorView, "观看详情"))
                                .put("expectedFocused", a != null && focusedSemantics(a.window.decorView,
                                    active?.optString("expected") ?: "观看详情"))
                                .put("bookmarkMatches", mark != null && mark.region == active?.optString("region") &&
                                    mark.itemKey == active?.optString("itemKey"))
                        }
                        instrumentation.targetContext.filesDir.resolve("legacy-perf-$runId-failure.json")
                            .writeText(context.toString())
                    }
                    throw failure
                } finally {
                    scenario.onActivity { a ->
                        a.model.updateTvPerformancePreference(previousPreference)
                        a.model.updateGlassQuality(previousQuality)
                        a.model.updateReducedMotion(previousMotion)
                    }
                }
            }
        } finally {
            NativeGlassProbe.enabled = false
            thread.quitSafely()
            fixture.close()
        }
    }
}
