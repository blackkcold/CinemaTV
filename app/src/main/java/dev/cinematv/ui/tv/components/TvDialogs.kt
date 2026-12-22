package dev.cinematv.ui.tv.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.cinematv.ui.tv.design.TvColors
import dev.cinematv.ui.tv.design.TvGlassRole
import dev.cinematv.ui.tv.design.TvSpace
import dev.cinematv.ui.tv.design.TvText
import dev.cinematv.ui.tv.design.TvType
import dev.cinematv.ui.tv.focus.awaitFocus
import dev.nativekit.tv.ContinuousCornerShape

@Composable
fun TvDialogHeading(title: String, description: String? = null, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(TvSpace.sm)) {
        Box(Modifier.size(28.dp, 2.dp).background(TvColors.Accent, ContinuousCornerShape(2.dp)))
        TvText(title, style = TvType.h2, color = TvColors.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (description != null) TvText(description, style = TvType.body, color = TvColors.Secondary)
    }
}

/**
 * A dialog never samples the page scene. Compose's dialog window is another owner,
 * and the contract keeps it Basic; one Back reaches [onDismissRequest] exactly once.
 */
@Composable
fun TvDialogFrame(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    maxWidth: Dp = 600.dp,
    compact: Boolean = false,
    content: @Composable () -> Unit,
) {
    Dialog(onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        TvDialogSurface(modifier.padding(TvSpace.xxl).widthIn(max = maxWidth).fillMaxWidth()) {
            Column(Modifier.padding(if (compact) 16.dp else TvSpace.xl),
                verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else TvSpace.md),
                horizontalAlignment = Alignment.Start) {
                content()
            }
        }
    }
}

/** Confirmations default to Cancel, so a stray OK never performs the destructive action. */
@Composable
fun TvConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    cancelLabel: String = "取消",
    destructive: Boolean = false,
) {
    val cancelFocus = remember { FocusRequester() }
    TvDialogFrame(onDismissRequest = onDismiss, modifier = modifier) {
        // The dialog is its own window and composes after the page, so a request made by the
        // caller can run before the button exists. Ask from inside this content and retry
        // across frames; the old one-shot request was swallowed by runCatching, which left a
        // slow device focused on the page behind instead of the safe action.
        LaunchedEffect(cancelFocus) {
            awaitFocus(cancelFocus)
        }
        TvDialogHeading(title, message)
        TvActionRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TvSpace.sm, Alignment.End)) {
            // DIALOG role, not the ACTION default: a dialog is its own window with no scene to
            // sample, so its buttons must declare the role whose ceiling is Basic. Previously
            // they requested FULL and relied on the missing scene to fall back implicitly.
            GlassAction(cancelLabel, Modifier.focusRequester(cancelFocus), role = TvGlassRole.DIALOG, onClick = onDismiss)
            GlassAction(confirmLabel, Modifier, prominent = true, role = TvGlassRole.DIALOG,
                destructive = destructive, onClick = onConfirm)
        }
    }
}
