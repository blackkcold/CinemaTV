package dev.nativekit.render

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.*
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.nativekit.core.KitShapes
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.BackdropFailureState
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.*
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.highlight.HighlightStyle
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow

/** Optical face values are supplied by the host's visual theme. */
data class GlassFace(
    val white: Float = .045f, val blueAlpha: Float = .02f,
    val denseAlpha: Float = .10f, val veil: Float = .34f,
    val blue: Color = Color(0xFF6E9DBB), val dense: Color = Color(0xFF06111D),
    val veilColor: Color = Color(0xFF05070A),
)

/** Render only a host-owned still backdrop; admission and fallback policy belong to the host. */
fun Modifier.backdropGlass(
    backdrop: Backdrop, failure: BackdropFailureState?, radius: Dp,
    emphasis: Float, press: Float, full: Boolean, dense: Boolean,
    navigation: Boolean, face: GlassFace = GlassFace(),
    layerBlock: (GraphicsLayerScope.() -> Unit)? = null,
    safe: DrawScope.() -> Unit,
): Modifier = this.drawBackdrop(
        backdrop = backdrop,
        shape = { KitShapes.rounded(radius) },
        effects = {
            vibrancy()
            blur((if (!full) 9f else if (dense) 6f else 1.6f).dp.toPx())
            if (full) lens((18f + 5f * emphasis + 3f * press).dp.toPx(),
                (26f + 9f * emphasis + 10f * press).dp.toPx(),
                depthEffect = true, chromaticAberration = true)
        },
        highlight = {
            if (full) Highlight(width = (.65f + .20f * emphasis).dp, blurRadius = .8.dp, alpha = .72f,
                style = HighlightStyle.Default(color = Color.White.copy(.46f + .12f * emphasis),
                    angle = 45f + press * 32f, falloff = 1.5f))
            else Highlight(width = (.72f + .18f * emphasis).dp, blurRadius = .7.dp, alpha = .72f,
                style = HighlightStyle.Plain(color = Color.White.copy(.36f + .14f * emphasis), blendMode = BlendMode.SrcOver))
        },
        shadow = { Shadow(radius = 20.dp, offset = DpOffset(0.dp, 8.dp), color = Color.Black.copy(.14f)) },
        innerShadow = { InnerShadow(radius = if (full) 8.dp else 3.dp,
            offset = DpOffset(0.dp, if (full) 3.dp else 1.dp), color = Color(0xFF021425).copy(if (full) .22f else .07f)) },
        layerBlock = layerBlock,
        failureState = failure,
        onDrawBehind = safe,
        onDrawFallback = safe,
        onDrawSurface = {

            val faceWhite = if (navigation) face.white else .13f
            val faceEmphasis = if (navigation) .02f else .04f
            drawRect(Brush.verticalGradient(listOf(Color.White.copy(faceWhite + emphasis * faceEmphasis),
                Color(0xFFB9DDF5).copy(if (navigation) .015f else .035f),
                Color.White.copy(if (navigation) .01f else .025f))))
            if (!full) drawRect((if (navigation) face.blue else Color(0xFF6E9DBB))
                .copy(if (navigation) face.blueAlpha else .10f))
            if (dense) drawRect((if (navigation) face.dense else Color(0xFF06111D))
                .copy(face.denseAlpha))
            // Last, so the pill stays legible over a bright hero instead of the artwork dimming.
            if (navigation) drawRect(face.veilColor.copy(face.veil))
            if (press > 0f) drawRect(Color.White.copy(.07f * press))
        },
    )

/** Navigation samples a separate host-owned recording containing glass only. */
fun Modifier.navigationGlass(
    backdrop: Backdrop, failure: BackdropFailureState?,
    layerBlock: GraphicsLayerScope.() -> Unit, safe: DrawScope.() -> Unit,
): Modifier {
    return this.drawBackdrop(
        backdrop = backdrop, shape = { RoundedCornerShape(50) },
        effects = { lens(15.dp.toPx(), 22.dp.toPx(), chromaticAberration = true) },
        highlight = { Highlight(width = .7.dp, blurRadius = .75.dp, alpha = .75f,
            style = HighlightStyle.Default(color = Color.White.copy(.52f), falloff = 1.4f)) },
        shadow = { Shadow(radius = 10.dp, color = Color.Black.copy(.12f)) },
        innerShadow = { InnerShadow(radius = 7.dp, offset = DpOffset(0.dp, 2.dp), color = Color.Black.copy(.13f)) },
        failureState = failure, onDrawBehind = safe, onDrawFallback = safe, layerBlock = layerBlock,
        onDrawSurface = { drawRect(Color.White.copy(.07f)) },
    )
}
