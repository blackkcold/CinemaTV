package dev.cinematv.ui.tv.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cinematv.ui.Ink
import dev.cinematv.ui.Ivory
import dev.cinematv.ui.icons.CinemaIcon
import dev.cinematv.ui.icons.CinemaSymbol
import dev.cinematv.ui.tv.design.*
import dev.cinematv.ui.tv.focus.trackTvContentFocus
import dev.cinematv.ui.typography.CinemaTvText as Text
import dev.nativekit.tv.LocalTvActionFocused
import dev.nativekit.tv.TvGlassChoice
import dev.nativekit.tv.TvGlassAction
import dev.nativekit.tv.TvActionLabelPadding
import dev.nativekit.tv.TvActionIconPadding
import dev.nativekit.core.KitSize

/** Decorative arrows; the enclosing action supplies the accessible label. */
@Composable
fun SourceSwitchIcon(onLightSurface: Boolean) {
    Canvas(Modifier.size(20.dp)) {
        val color = if (onLightSurface) Ink else Ivory
        fun p(x: Float, y: Float) = Offset(size.width * x, size.height * y)
        fun line(a: Offset, b: Offset) = drawLine(color, a, b, 1.5.dp.toPx(), cap = StrokeCap.Round)
        line(p(.15f,.34f), p(.83f,.34f))
        line(p(.65f,.16f), p(.83f,.34f))
        line(p(.83f,.34f), p(.65f,.52f))
        line(p(.17f,.66f), p(.85f,.66f))
        line(p(.17f,.66f), p(.35f,.48f))
        line(p(.17f,.66f), p(.35f,.84f))
    }
}

@Composable
fun GlassAction(
    label: String, modifier: Modifier = Modifier, selected: Boolean = false,
    prominent: Boolean = false, onFocus: () -> Unit = {}, icon: CinemaSymbol? = null,
    iconSelected: Boolean = selected, enabled: Boolean = true,
    role: TvGlassRole = TvGlassRole.ACTION, detailStyle: Boolean = false,
    groupCell: Boolean = false, destructive: Boolean = false, capsule: Boolean = false,
    protectLabel: Boolean = false,
    leading: (@Composable (Boolean) -> Unit)? = null, onClick: () -> Unit,
) {
    val effects = LocalTvEffects.current
    val dialogStyle = LocalTvDialogStyle.current
    val face = if (destructive) Color(0xFFFFA69A) else Ivory
    val actualRole = if (dialogStyle) TvGlassRole.DIALOG else role
    val actionContent: @Composable RowScope.() -> Unit = {
        Row(if (label.isEmpty()) TvActionIconPadding else TvActionLabelPadding,
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val lightFace = LocalTvActionFocused.current
            if (icon != null) CinemaIcon(icon, Modifier.size(20.dp), selected = iconSelected, onLightSurface = lightFace)
            if (leading != null) leading(lightFace)
            if (label.isNotEmpty()) Text(
                if (icon != null) label.removePrefix("← ").removePrefix("▶ ").removePrefix("＋ ") else label,
                modifier = Modifier.weight(1f, fill = false).semantics { text = AnnotatedString(label) },
                fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (lightFace) Ink else Ivory,
                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis
            )
        }
    }
    val radius = when {
        dialogStyle -> KitSize.SecondaryRadius
        detailStyle && (prominent || capsule) -> KitSize.CapsuleRadius
        detailStyle -> KitSize.SecondaryRadius
        else -> 26.dp
    }
    if (groupCell) {
        TvGlassChoice(modifier = modifier.trackTvContentFocus(), selected = selected, enabled = enabled,
            reducedMotion = effects.reducedMotion, protectLabel = protectLabel,
            focusScale = LocalTvVisual.current.actionFocusScale,
            rim = Ink, core = face,
            onFocus = onFocus, content = actionContent, onClick = onClick)
    } else {
        TvGlassAction(
            modifier = modifier.trackTvContentFocus(), selected = selected, prominent = prominent,
            enabled = enabled, reducedMotion = effects.reducedMotion,
            focusScale = LocalTvVisual.current.actionFocusScale, minHeight = TvHeight.button,
            rim = Ink, core = face, onFocus = onFocus, onClick = onClick,
            cornerRadius = radius,
            focusFace = if (detailStyle || dialogStyle) face else null,
            material = { materialModifier, motion, layer ->
                Box(materialModifier.cinemaGlassMaterial(radius = radius,
                    focus = motion.focus, press = motion.press, selected = selected, prominent = prominent,
                    level = glassLevelFor(actualRole), role = actualRole, layerBlock = layer))
            }, content = actionContent,
        )
    }
}
