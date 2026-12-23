package dev.cinematv.ui.tv.design

import androidx.compose.runtime.staticCompositionLocalOf

enum class GlassQuality(val title: String) {
    AUTO("自动"), BASIC("基础"), BACKDROP("普通模糊"), ENHANCED("完整光学")
}

enum class TvPerformancePreference(val title: String) {
    SYSTEM("跟随系统"), SMOOTH("流畅高刷"), COMPATIBLE("兼容优先")
}

/** A window hint is admitted only for a supported refresh at the current resolution. */
fun tvWindowRefreshHint(
    preference: TvPerformancePreference, api: Int, player: Boolean, reducedMotion: Boolean,
    powerSave: Boolean, thermal: GlassThermalState, currentWidth: Int, currentHeight: Int,
    modes: List<Triple<Int, Int, Float>>,
): Float? {
    if (preference != TvPerformancePreference.SMOOTH || api < 34 || player || reducedMotion ||
        powerSave || thermal == GlassThermalState.UNKNOWN || thermal >= GlassThermalState.MODERATE) return null
    return modes.asSequence().filter { (w, h, hz) ->
        w == currentWidth && h == currentHeight && hz.isFinite() && hz > 60.5f
    }.map { it.third }.maxOrNull()
}

data class TvEffects(val reducedMotion: Boolean = false, val glass: GlassQuality = GlassQuality.BASIC) {
    val focusMillis: Int get() = if (reducedMotion) 0 else 180
    val sceneMillis: Int get() = if (reducedMotion) 0 else 380
}

/** Conservative, deterministic policy; enhanced mode is an explicit opt-in. */
fun resolveGlassQuality(requested: GlassQuality, lowRam: Boolean, api: Int, reducedMotion: Boolean): GlassQuality =
    when {
        lowRam || requested == GlassQuality.BASIC -> GlassQuality.BASIC
        requested == GlassQuality.ENHANCED && api >= 33 -> GlassQuality.ENHANCED
        api < 31 -> GlassQuality.BASIC
        else -> GlassQuality.BACKDROP
    }

val LocalTvEffects = staticCompositionLocalOf { TvEffects() }
