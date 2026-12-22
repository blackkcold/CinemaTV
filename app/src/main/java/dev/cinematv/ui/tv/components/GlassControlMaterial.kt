package dev.cinematv.ui.tv.components

import dev.nativekit.render.backdropGlass
import dev.nativekit.render.GlassFace
import dev.nativekit.render.navigationGlass
import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.*
import com.kyant.backdrop.Backdrop
import dev.cinematv.ui.tv.design.*

/** Approved f49a5bf material. A real live scene is mandatory; video/dialogs stay safe. */
@Composable
fun Modifier.cinemaGlassMaterial(
    radius: Dp = 26.dp,
    focus: Float = 0f,
    press: Float = 0f,
    selected: Boolean = false,
    prominent: Boolean = false,
    dense: Boolean = false,
    backdropOverride: Backdrop? = null,
    level: GlassRenderMode = GlassRenderMode.FULL,
    role: TvGlassRole = TvGlassRole.PANEL,
    layerBlock: (GraphicsLayerScope.() -> Unit)? = null,
): Modifier {
    val effects = LocalTvEffects.current
    val visual = LocalTvVisual.current
    val source = currentProductionGlassScene()
    val failure = LocalProductionGlassFailure.current
    val diagnostics = LocalGlassDrawDiagnostics.current
    val diagnosticScope = LocalGlassDrawScope.current
    val emphasis = maxOf(focus, if (selected) .4f else 0f)
    // The surface level may only lower the platform/user decision. Basic never
    // creates a scene node; Blur cannot become Full through an optimistic cap.
    val platformMode = when (effects.glass) {
        GlassQuality.AUTO -> if (Build.VERSION.SDK_INT >= 31) GlassRenderMode.BLUR else GlassRenderMode.BASIC
        GlassQuality.BASIC -> GlassRenderMode.BASIC
        GlassQuality.BACKDROP -> GlassRenderMode.BLUR
        GlassQuality.ENHANCED -> GlassRenderMode.FULL
    }
    // Two independent caps, each only able to lower the platform decision: the semantic
    // role of this surface, then the visual theme's ceiling. Cinema's ceiling is FULL, so
    // this composes to exactly the previous result.
    val renderLevel = effectiveGlassLevel(effectiveGlassLevel(platformMode, level), visual.maxGlass)
    val live = source != null && failure?.failed != true && renderLevel != GlassRenderMode.BASIC
    val full = live && renderLevel == GlassRenderMode.FULL && Build.VERSION.SDK_INT >= 33
    // The opaque theme face: one fill plus a 1dp boundary, no offscreen pass, no effect node.
    // It replaces the glass face entirely rather than stacking on top of it.
    val opaqueFace = visual.panelFill.alpha > 0f
    val safeBrushes = remember { SafeGlassBrushes() }
    val safe: DrawScope.() -> Unit = {
        if (opaqueFace) drawOpaqueFace(radius, visual, emphasis, press, prominent)
        else drawSafeGlass(radius, emphasis, press, prominent, safeBrushes)
    }
    if (!live) return then(if (layerBlock == null) Modifier else Modifier.graphicsLayer(layerBlock))
        .drawWithContent {
            safe(); drawContent()
            diagnostics?.record(GlassRenderMode.BASIC, diagnosticScope, sourcePresent = source != null)
        }
    // Observe outside the entire optical/highlight/shadow chain: an outer pass can
    // still fail after the core backdrop has drawn and repaint Basic for this frame.
    return drawWithContent {
        drawContent()
        diagnostics?.record(
            if (failure?.failed == true) GlassRenderMode.BASIC else if (full) GlassRenderMode.FULL else GlassRenderMode.BLUR,
            diagnosticScope, sourcePresent = source != null,
        )
    }.backdropGlass(
        backdrop = backdropOverride ?: source!!.backdrop, failure = failure, radius = radius,
        emphasis = emphasis, press = press, full = full, dense = dense,
        navigation = role == TvGlassRole.NAVIGATION,
        face = GlassFace(NavigationGlassFace.WHITE, NavigationGlassFace.BLUE,
            NavigationGlassFace.DENSE_DARK, NavigationGlassFace.VEIL,
            NavigationGlassFace.blue, NavigationGlassFace.dense, NavigationGlassFace.veilColor),
        layerBlock = layerBlock, safe = safe,
    )
}

/** Constant-cost opaque depth. This is intentionally not advertised as backdrop blur. */
internal class SafeGlassBrushes {
    // ShaderBrush caches its shader for the last draw size. Keep it local to
    // the surface so different sized controls do not evict each other's shader.
    private var normal: Brush? = null
    private var strong: Brush? = null
    private var pressed: Brush? = null
    fun top(pressedState: Boolean, strongState: Boolean): Brush = when {
        pressedState -> pressed ?: Brush.verticalGradient(listOf(Color(0xFF2E3C46), Color(0xFF1B242B))).also { pressed = it }
        strongState -> strong ?: Brush.verticalGradient(listOf(Color(0xFF4B5A65), Color(0xFF1B242B))).also { strong = it }
        else -> normal ?: Brush.verticalGradient(listOf(Color(0xFF2A343D), Color(0xFF1B242B))).also { normal = it }
    }
    private var borderFocus = Float.NaN
    private var borderBrush: Brush? = null
    fun border(focus: Float): Brush {
        if (borderFocus != focus) {
            borderFocus = focus
            borderBrush = Brush.linearGradient(listOf(Color.White.copy(.24f + focus * .22f),
                Color.White.copy(.07f), Color.White.copy(.17f)))
        }
        return borderBrush!!
    }
}

internal fun DrawScope.drawSafeGlass(radius: Dp, focus: Float, press: Float, prominent: Boolean,
    brushes: SafeGlassBrushes) {
    val r = minOf(radius.toPx(), size.height / 2, size.width / 2)
    val strong = focus > .1f || prominent
    val top = brushes.top(press > .5f, strong)
    drawRoundRect(top, cornerRadius = CornerRadius(r))
    val inset = .5.dp.toPx()
    drawRoundRect(brushes.border(focus), topLeft = Offset(inset, inset),
        size = Size((size.width - 2 * inset).coerceAtLeast(0f), (size.height - 2 * inset).coerceAtLeast(0f)),
        cornerRadius = CornerRadius((r - inset).coerceAtLeast(0f)), style = Stroke((.65f + .2f * focus).dp.toPx()))
}

/**
 * The Poster theme's face: one opaque fill and a 1dp hairline, nothing else.
 *
 * No offscreen buffer, no blur, no lens, no shadow. Focus and press are expressed by
 * brightening the fill and the hairline, so the control still reads as focused at 3 m without
 * acquiring the depth language the theme deliberately dropped.
 */
internal fun DrawScope.drawOpaqueFace(radius: Dp, visual: TvVisual, focus: Float, press: Float, prominent: Boolean) {
    val r = minOf(radius.toPx(), size.height / 2, size.width / 2)
    val lifted = maxOf(focus, if (prominent) .35f else 0f)
    val fill = lerp(visual.panelFill, Color(0xFF1C1C21), lifted * .85f + press * .15f)
    drawRoundRect(fill, cornerRadius = CornerRadius(r))
    val inset = .5.dp.toPx()
    val border = visual.panelBorder.copy(
        alpha = (visual.panelBorder.alpha + lifted * .55f + press * .15f).coerceIn(0f, 1f),
    )
    drawRoundRect(border, topLeft = Offset(inset, inset),
        size = Size((size.width - 2 * inset).coerceAtLeast(0f), (size.height - 2 * inset).coerceAtLeast(0f)),
        cornerRadius = CornerRadius((r - inset).coerceAtLeast(0f)), style = Stroke(1.dp.toPx()))
}

/** Compatibility surface for render tests and non-interactive material specimens. */
@Composable
fun GlassControlMaterial(focused: Boolean, pressed: Boolean, selected: Boolean,
    prominent: Boolean, modifier: Modifier = Modifier) {
    val reduced = LocalTvEffects.current.reducedMotion
    val focus by animateFloatAsState(if (focused) 1f else 0f,
        if (reduced) snap() else spring(.65f, 320f), label = "material-focus")
    val press by animateFloatAsState(if (pressed) 1f else 0f,
        if (reduced) snap() else spring(.55f, 380f), label = "material-press")
    Box(modifier.cinemaGlassMaterial(focus = focus, press = press, selected = selected, prominent = prominent))
}

/** A separate, glass-only navigation recording feeds this lens; labels are never input. */
@Composable
internal fun Modifier.cinemaNavigationLens(backdrop: Backdrop?, layerBlock: GraphicsLayerScope.() -> Unit): Modifier {
    val failure = LocalProductionGlassFailure.current
    val visual = LocalTvVisual.current
    // The navigation lens is the richest optic in the app; a theme that caps the backend
    // below FULL must keep its opaque face instead of acquiring a lens it did not ask for.
    val full = currentProductionGlassScene() != null && backdrop != null &&
        LocalTvEffects.current.glass == GlassQuality.ENHANCED &&
        Build.VERSION.SDK_INT >= 33 && failure?.failed != true &&
        visual.maxGlass == GlassRenderMode.FULL
    val safe: DrawScope.() -> Unit = {
        if (visual.navigationFill.alpha > 0f) {
            // Poster navigation: an opaque bar with a hairline. Labels stay legible over any
            // hero because the bar itself is the contrast guarantee, not the artwork.
            val h = size.height / 2
            drawRoundRect(visual.navigationFill, cornerRadius = CornerRadius(h))
            drawRoundRect(visual.panelBorder, cornerRadius = CornerRadius(h), style = Stroke(1.dp.toPx()))
        } else {
            drawRoundRect(Color.White.copy(.12f), cornerRadius = CornerRadius(size.height / 2))
            drawRoundRect(Color.White.copy(.25f), cornerRadius = CornerRadius(size.height / 2), style = Stroke(.65.dp.toPx()))
        }
    }
    if (!full) return graphicsLayer(layerBlock).drawWithContent { safe(); drawContent() }
    val safeBrushes = remember { SafeGlassBrushes() }
    val failureSafe: DrawScope.() -> Unit = { drawSafeGlass(50.dp, .4f, 0f, true, safeBrushes) }
    return navigationGlass(backdrop!!, failure, layerBlock, failureSafe)
}
