package dev.cinematv.ui.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.cinematv.ui.Ivory
import dev.cinematv.ui.tv.components.cinemaGlassMaterial
import dev.cinematv.ui.tv.design.LocalTvEffects

@Composable
internal fun MobileGlassButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding, secondary: Boolean = false,
    content: @Composable RowScope.() -> Unit
) = dev.nativekit.mobile.MobileGlassButton(
    onClick = onClick, modifier = modifier, enabled = enabled, contentPadding = contentPadding,
    secondary = secondary, reducedMotion = LocalTvEffects.current.reducedMotion, contentColor = Ivory,
    material = { materialModifier, focus, press, prominent, layer ->
        Box(materialModifier.cinemaGlassMaterial(radius = 26.dp, focus = focus, press = press,
            prominent = prominent, layerBlock = layer))
    }, content = content
)

@Composable
internal fun MobileGlassOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit
) = MobileGlassButton(onClick, modifier, enabled, contentPadding, secondary = true, content = content)
