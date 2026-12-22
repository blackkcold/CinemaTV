package dev.nativekit.tv

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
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
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.nativekit.core.*

/** A lightweight cell over a shared optical panel. Animation is read only in draw/layer phases. */
@Composable
fun TvGlassChoice(
    modifier: Modifier = Modifier, selected: Boolean = false, enabled: Boolean = true,
    reducedMotion: Boolean = false, protectLabel: Boolean = false,
    shape: Shape = ContinuousCornerShape(16.dp),
    minHeight: Dp = KitSize.Choice, focusScale: Float = LocalKitMotion.current.focusScale,
    rim: Color = LocalKitPalette.current.background,
    core: Color = LocalKitPalette.current.focus,
    onFocus: () -> Unit = {}, content: @Composable RowScope.() -> Unit,
    onClick: () -> Unit,
) {
    val motion = LocalKitMotion.current
    var focused by remember { mutableStateOf(false) }
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val focus = animateFloatAsState(if (focused) 1f else 0f,
        if (reducedMotion) snap() else spring(motion.focusDamping, motion.focusStiffness), label = "choice-focus")
    val press = animateFloatAsState(if (pressed) 1f else 0f,
        if (reducedMotion) snap() else spring(motion.pressDamping, motion.pressStiffness), label = "choice-press")
    val scale = { motion.scale(focus.value, press.value, reducedMotion, focusScale) }
    Box(modifier.heightIn(min = minHeight)
        .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocus() }
        .focusProperties { canFocus = enabled }
        .semantics { this.selected = selected; if (!enabled) disabled() }
        .clickable(enabled = enabled, interactionSource = interactions, indication = null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center) {
        Box(Modifier.matchParentSize().graphicsLayer { alpha = if (enabled) 1f else .4f
            scaleX = scale(); scaleY = scale()
        }.background(core.copy(alpha = if (selected) .15f else .055f), shape)
            .then(if (protectLabel) Modifier.drawWithCache {
                val outline = shape.createOutline(size, layoutDirection, this).toPath()
                val shade = rim.copy(alpha = .38f)
                val brush = Brush.radialGradient(
                    0f to shade, .55f to shade, 1f to rim.copy(alpha = 0f),
                    center = Offset.Zero, radius = 1f
                )
                onDrawBehind {
                    if (!focused) clipPath(outline) {
                        withTransform({
                            translate(size.width / 2, size.height / 2)
                            scale(size.width * .49f, size.height * .49f, pivot = Offset.Zero)
                        }) { drawCircle(brush, radius = 1f, center = Offset.Zero) }
                    }
                }
            } else Modifier))
        if (focused && enabled) {
            Box(Modifier.matchParentSize().padding(3.dp).graphicsLayer { scaleX = scale(); scaleY = scale() }
                .background(core, shape))
        }
        CompositionLocalProvider(LocalTvActionFocused provides (focused && enabled)) {
            Row(Modifier.graphicsLayer { scaleX = scale(); scaleY = scale() },
                verticalAlignment = Alignment.CenterVertically, content = content)
        }
        Box(Modifier.matchParentSize().drawWithCache {
            val outline = shape.createOutline(size, layoutDirection, this).toPath()
            onDrawBehind {
                scale(scale()) {
                    if (focused && enabled) {
                        drawPath(outline, rim, style = Stroke(4.dp.toPx()))
                        drawPath(outline, core, style = Stroke(2.dp.toPx()))
                    } else {
                        drawPath(outline, core.copy(alpha = .28f), style = Stroke(1.dp.toPx()))
                    }
                }
            }
        })
        if (selected) Box(Modifier.matchParentSize()) {
            Box(Modifier.align(Alignment.BottomCenter).offset(y = (-1).dp).size(16.dp, 4.dp)
                .testTag("glass-action-selection-indicator").background(rim, RoundedCornerShape(50))
                .padding(1.dp).background(core, RoundedCornerShape(50)))
        }
    }
}
