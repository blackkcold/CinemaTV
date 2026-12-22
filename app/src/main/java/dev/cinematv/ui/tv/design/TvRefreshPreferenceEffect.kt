package dev.cinematv.ui.tv.design

import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.cinematv.ui.tv.components.LocalGlassEnvironment

/** API 34 window refresh hints use Android's seamless-only behavior. */
@Composable
fun TvRefreshPreferenceEffect(preference: TvPerformancePreference, player: Boolean) {
    val activity = LocalActivity.current
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val environment = LocalGlassEnvironment.current ?: return
    DisposableEffect(activity, view, lifecycle, preference, player, environment) {
        val window = activity?.window
        var applied: Float? = null
        var previous = 0f
        fun restore() {
            val value = applied ?: return
            applied = null
            if (window != null) runCatching {
                val attrs = window.attributes
                if (attrs.preferredRefreshRate == value) {
                    attrs.preferredRefreshRate = previous
                    window.attributes = attrs
                }
            }
        }
        fun applyHint() {
            if (window == null || Build.VERSION.SDK_INT < 34 || applied != null ||
                preference != TvPerformancePreference.SMOOTH || player || environment.userReducedMotion ||
                !environment.systemAnimationsEnabled || environment.lowMemory || environment.powerSave ||
                environment.thermal == GlassThermalState.UNKNOWN ||
                environment.thermal >= GlassThermalState.MODERATE) return
            // Vendor display APIs may fail. A failed probe leaves the window untouched.
            runCatching {
                val display = view.display ?: return@runCatching
                val current = display.mode
                val modes = display.supportedModes.map { Triple(it.physicalWidth, it.physicalHeight, it.refreshRate) }
                val hint = tvWindowRefreshHint(preference, Build.VERSION.SDK_INT, player, false,
                    environment.powerSave, environment.thermal, current.physicalWidth, current.physicalHeight, modes)
                    ?: return@runCatching
                val attrs = window.attributes
                if (attrs.preferredDisplayModeId != 0 || attrs.preferredRefreshRate == hint) return@runCatching
                previous = attrs.preferredRefreshRate
                attrs.preferredRefreshRate = hint
                window.attributes = attrs
                applied = hint
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> applyHint()
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> restore()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); restore() }
    }
}
