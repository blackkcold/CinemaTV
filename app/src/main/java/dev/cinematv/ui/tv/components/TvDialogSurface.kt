package dev.cinematv.ui.tv.components

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.cinematv.ui.tv.design.GlassRenderMode
import dev.nativekit.tv.TvDialogPanel
import dev.nativekit.core.KitSize

val LocalTvDialogStyle = staticCompositionLocalOf { false }

/** Dialog windows never inherit the page's recording scene. */
@Composable
fun TvDialogSurface(
    modifier: Modifier = Modifier, radius: Dp = KitSize.DialogRadius, content: @Composable BoxScope.() -> Unit,
) {
    CompositionLocalProvider(LocalProductionGlassScene provides null, LocalTvDialogStyle provides true) {
        CinemaGlassSurface(modifier, radius, GlassRenderMode.BASIC) {
            TvDialogPanel(Modifier.matchParentSize(), radius)
            content()
        }
    }
}

/** Preserve the phone surface and only opt the TV branch into the shared panel. */
@Composable
fun NativeDialogSurface(
    tv: Boolean, modifier: Modifier, radius: Dp = KitSize.DialogRadius, content: @Composable BoxScope.() -> Unit,
) {
    if (tv) TvDialogSurface(modifier, radius, content)
    else CinemaGlassSurface(modifier, radius, GlassRenderMode.BASIC, content)
}
