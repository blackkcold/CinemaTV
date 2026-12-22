package dev.nativekit.tv

import dev.nativekit.core.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale as scaleCanvas
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
// Stable layout modifiers: focus/press only change the existing graphics layers.
val TvActionLabelPadding = Modifier.glassActionContentPadding(horizontal = 16.dp)
val TvActionIconPadding = Modifier.glassActionContentPadding(horizontal = 8.dp)

/** Measure content once; fixed-size controls give up padding before clipping their text. */
private fun Modifier.glassActionContentPadding(horizontal: Dp) = layout { measurable, constraints ->
    // Keep at least 8dp on each side under bounded width. The remaining preferred
    // padding is added after measurement, so 80dp icon+text and 48dp labels still fit.
    val minimumInset = 8.dp.roundToPx()
    val content = measurable.measure(
        constraints.copy(minWidth = 0, minHeight = 0).offset(horizontal = -minimumInset * 2)
    )
    val width = constraints.constrainWidth(content.width + horizontal.roundToPx() * 2)
    // Do not subtract vertical padding before measuring: existing 35/36dp-high
    // callers must retain their natural line/icon height rather than crop it.
    val height = constraints.constrainHeight(content.height + 8.dp.roundToPx() * 2)
    layout(width, height) { content.placeRelative((width - content.width) / 2, (height - content.height) / 2) }
}


val LocalTvActionFocused = staticCompositionLocalOf { false }

data class TvActionMotion(val focus: Float, val press: Float, val scale: Float)

@Composable
fun TvGlassAction(
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    prominent: Boolean = false,
    enabled: Boolean = true,
    reducedMotion: Boolean = false,
    focusScale: Float = LocalKitMotion.current.focusScale,
    minHeight: Dp = KitSize.Action,
    cornerRadius: Dp = if (prominent) KitSize.CapsuleRadius else KitSize.SecondaryRadius,
    shape: androidx.compose.ui.graphics.Shape? = null,
    focusFace: Color? = null,
    rim: Color = LocalKitPalette.current.background,
    core: Color = LocalKitPalette.current.focus,
    onFocus: () -> Unit = {},
    material: @Composable (Modifier, TvActionMotion, GraphicsLayerScope.() -> Unit) -> Unit,
    content: @Composable RowScope.() -> Unit,
    onClick: () -> Unit,
) {
    val motion = LocalKitMotion.current
    var focused by remember { mutableStateOf(false) }
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val focus by animateFloatAsState(if (focused) 1f else 0f,
        if (reducedMotion) snap() else spring(motion.focusDamping, motion.focusStiffness), label = "action-focus")
    val press by animateFloatAsState(if (pressed) 1f else 0f,
        if (reducedMotion) snap() else spring(motion.pressDamping, motion.pressStiffness), label = "action-press")
    val scale = motion.scale(focus, press, reducedMotion, focusScale)
    Box(
        modifier = modifier.heightIn(min = minHeight)
            .graphicsLayer { alpha = if (enabled) 1f else .4f }
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocus() }
            .focusProperties { canFocus = enabled }
            .semantics { this.selected = selected; if (!enabled) disabled() }
            .clickable(enabled = enabled, interactionSource = interactions, indication = null,
                role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        material(Modifier.matchParentSize(), TvActionMotion(focus, press, scale)) {
            scaleX = scale; scaleY = scale
        }
        if (focused && enabled && focusFace != null) {
            Box(Modifier.matchParentSize().padding(3.dp).graphicsLayer { scaleX = scale; scaleY = scale }
                .background(focusFace, shape ?: RoundedCornerShape((cornerRadius - 3.dp).coerceAtLeast(0.dp))))
        }
        CompositionLocalProvider(LocalTvActionFocused provides (focused && enabled && focusFace != null)) {
            Row(Modifier.graphicsLayer { scaleX = scale; scaleY = scale },
                verticalAlignment = Alignment.CenterVertically, content = content)
        }
        Box(Modifier.matchParentSize().drawWithCache {
            val inset = 1.dp.toPx()
            val outlineSize = Size((size.width - 2 * inset).coerceAtLeast(0f),
                (size.height - 2 * inset).coerceAtLeast(0f))
            val radius = (minOf(cornerRadius.toPx(), size.width / 2, size.height / 2) - inset).coerceAtLeast(0f)
            val outline = shape?.createOutline(size, layoutDirection, this)?.toPath()
            onDrawBehind {
                if (focused) {
                    scaleCanvas(scale) {
                        if (outline == null) {
                            drawRoundRect(rim, Offset(inset, inset), outlineSize, CornerRadius(radius), style = Stroke(4.dp.toPx()))
                            drawRoundRect(core, Offset(inset, inset), outlineSize, CornerRadius(radius), style = Stroke(2.dp.toPx()))
                        } else {
                            drawPath(outline, rim, style = Stroke(4.dp.toPx()))
                            drawPath(outline, core, style = Stroke(2.dp.toPx()))
                        }
                    }
                }
            }
        })
        if (selected) {
            Box(Modifier.matchParentSize()) {
                Box(Modifier.align(Alignment.BottomCenter).offset(y = (-1).dp)
                    .size(width = 16.dp, height = 4.dp)
                    .testTag("glass-action-selection-indicator")
                    .background(rim, RoundedCornerShape(50))
                    .padding(1.dp)
                    .background(core, RoundedCornerShape(50)))
            }
        }
    }
}
