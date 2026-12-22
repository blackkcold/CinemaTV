package dev.nativekit.mobile

import dev.nativekit.core.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

@Composable
fun MobileGlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    secondary: Boolean = false,
    reducedMotion: Boolean = false,
    contentColor: Color = LocalKitPalette.current.text,
    material: @Composable (Modifier, Float, Float, Boolean, androidx.compose.ui.graphics.GraphicsLayerScope.() -> Unit) -> Unit =
        { modifier, _, _, _, layer ->
            val palette = LocalKitPalette.current
            Box(modifier.graphicsLayer(layer).background(palette.surface, RoundedCornerShape(26.dp)))
        },
    content: @Composable RowScope.() -> Unit
) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val pressed by interactions.collectIsPressedAsState()
    val motion = LocalKitMotion.current
    val reduced = reducedMotion
    val focus by animateFloatAsState(if (focused && enabled) 1f else 0f,
        if (reduced) snap() else spring(motion.focusDamping, motion.focusStiffness), label = "mobile-glass-focus")
    val press by animateFloatAsState(if (pressed && enabled) 1f else 0f,
        if (reduced) snap() else spring(motion.pressDamping, motion.pressStiffness), label = "mobile-glass-press")
    val scale = motion.scale(focus, press, reduced)
    Box(modifier, contentAlignment = Alignment.Center, propagateMinConstraints = true) {
        // Never scale the common ancestor: the recording coordinates must stay unchanged.
        material(Modifier.matchParentSize().alpha(if (enabled) 1f else .45f), focus, press, !secondary) {
            scaleX = scale; scaleY = scale
        }
        Button(onClick = onClick, enabled = enabled,
            modifier = Modifier.defaultMinSize(minHeight = KitSize.Action),
            interactionSource = interactions, shape = RoundedCornerShape(26.dp),
            elevation = null, contentPadding = contentPadding,
            colors = ButtonDefaults.buttonColors(
                containerColor = Color.Transparent, contentColor = contentColor,
                disabledContainerColor = Color.Transparent,
                disabledContentColor = contentColor.copy(alpha = .38f)
            )) {
            // Only the visual foreground scales. Material3's role/click target remains
            // an untransformed 48dp minimum even while a finger holds its outer edge.
            Row(Modifier.graphicsLayer { scaleX = scale; scaleY = scale },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                content = content)
        }
    }
}
