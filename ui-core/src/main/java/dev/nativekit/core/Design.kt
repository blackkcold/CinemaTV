package dev.nativekit.core

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape

data class KitPalette(
    val background: Color = Color(0xff0b141b),
    val surface: Color = Color(0xff233640),
    val choice: Color = Color(0xff354b56),
    val text: Color = Color(0xfff5f7f8),
    val muted: Color = Color(0xffb6c4cc),
    val focus: Color = Color(0xfffafafa),
    val onFocus: Color = Color(0xff101a21),
    val border: Color = Color(0xff748992),
    val pressed: Color = Color(0xff38505c),
)
val LocalKitPalette = androidx.compose.runtime.staticCompositionLocalOf { KitPalette() }
@Composable
fun KitTheme(palette: KitPalette = KitPalette(), motion: KitMotion = KitMotion(), content: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(LocalKitPalette provides palette, LocalKitMotion provides motion, content = content)
}
object KitSize {
    val Action = 48.dp
    val Choice = 40.dp
    val PanelRadius = 24.dp
    val SecondaryRadius = 16.dp
    val DialogRadius = 26.dp
    // RoundedCornerShape and the optical renderer clamp this to half the short side.
    val CapsuleRadius = Action / 2
    val Gap = 8.dp
}

/** Rounded geometry shared by optical actions and lightweight choices. */
object KitShapes {
    val Secondary = RoundedCornerShape(KitSize.SecondaryRadius)
    val Capsule = RoundedCornerShape(KitSize.CapsuleRadius)
    fun rounded(radius: androidx.compose.ui.unit.Dp) = when (radius) {
        KitSize.SecondaryRadius -> Secondary
        KitSize.CapsuleRadius -> Capsule
        else -> RoundedCornerShape(radius)
    }
}

/** Shared motion tokens can be overridden with the host's brand theme. */
data class KitMotion(
    val focusDamping: Float = .65f, val focusStiffness: Float = 320f,
    val pressDamping: Float = .55f, val pressStiffness: Float = 380f,
    val pressScale: Float = .035f, val focusScale: Float = 1.045f,
)
val LocalKitMotion = androidx.compose.runtime.staticCompositionLocalOf { KitMotion() }
fun KitMotion.scale(focus: Float, press: Float, reduced: Boolean, focusTarget: Float = focusScale): Float =
    if (reduced) 1f else 1f + (focusTarget - 1f) * focus - pressScale * press
