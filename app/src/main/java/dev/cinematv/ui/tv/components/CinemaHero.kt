package dev.cinematv.ui.tv.components

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cinematv.ui.typography.CinemaTvText as Text
import dev.cinematv.CinemaViewModel
import dev.cinematv.ConnectionCopy
import dev.cinematv.ConnectionAction
import dev.cinematv.ConnectionState
import dev.cinematv.Page
import dev.cinematv.data.MediaItem
import dev.cinematv.ui.shared.metadataLine
import dev.cinematv.ui.shared.followConnectionAction
import dev.cinematv.ui.shared.label
import dev.cinematv.ui.tv.design.*
import dev.cinematv.ui.tv.focus.*

@Composable
fun CinemaHero(item: MediaItem?, model: CinemaViewModel, eyebrow: String = "", compact: Boolean = false, belowFocus: FocusRequester? = null, reserveNavigation: Boolean = false, primaryTarget: FocusRequester? = null, onPrimaryPlaced: ((FocusRequester) -> Unit)? = null) {
    val layout = LocalTvLayout.current
    val entry = LocalContentFocus.current
    val navigation = LocalNavigationFocus.current
    val target = primaryTarget ?: rememberFocusTarget(model, "hero", "primary")
    // The hero used to offer "连接服务器" whenever there was no featured item, even when the
    // server was connected. The next action now follows the single connection state.
    val state = model.connectionState
    val capabilities = model.sourceCapabilities
    val action = ConnectionCopy.action(state, capabilities)
    val unconfigured = item == null && state == ConnectionState.Unconfigured
    val heroLabel = if (item != null) "观看详情" else action.label()
    val heroSubtitle = if (unconfigured) {
        "连接后，就能在这里找片、选集和继续观看。"
    } else {
        item?.metadataLine().orEmpty().ifBlank { ConnectionCopy.summary(state, capabilities) }
    }
    val height = (if (compact) layout.height * .46f else layout.heroHeight) - if (reserveNavigation) layout.contentTop else 0.dp
    Box(Modifier.fillMaxWidth().height(height.coerceAtLeast(228.dp))) {
        Column(Modifier.align(Alignment.BottomStart).padding(start = layout.gutter, bottom = 18.dp)
            .fillMaxWidth(if (compact) .78f else .65f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (eyebrow.isNotBlank()) Text(eyebrow, color = TvColors.Accent, fontSize = 12.sp, letterSpacing = 2.sp, fontWeight = FontWeight.SemiBold)
            Text(item?.title ?: if (unconfigured) "连接影视服务" else "每个好故事\n都值得被看见", color = TvColors.Text,
                fontSize = if (compact) 34.sp else 42.sp, lineHeight = if (compact) 40.sp else 48.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(heroSubtitle,
                color = TvColors.Text.copy(alpha = .75f), fontSize = 14.sp, lineHeight = 18.sp, maxLines = 1)
            if (!compact && item == null && !unconfigured) Text("让故事占据大屏，让观影回归简单。",
                color = TvColors.Text.copy(alpha = .78f), fontSize = 15.sp, lineHeight = 22.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth(.85f))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 4.dp)) {
                GlassAction(heroLabel,
                    Modifier.focusRequester(entry).focusRequester(target).focusProperties { up = navigation; down = belowFocus ?: FocusRequester.Default }
                        .then(if (onPrimaryPlaced == null) Modifier else Modifier.onGloballyPositioned {
                            if (it.isAttached) onPrimaryPlaced(target)
                        })
                        .width(164.dp).height(45.dp).testTag("home-hero-primary-action"), prominent = true,
                    enabled = item != null || action != ConnectionAction.WAIT,
                    onFocus = { model.focusCoordinator.remember(model.focusRoute, "hero", "primary") }) {
                    if (item != null) model.open(item) else model.followConnectionAction(action)
                }
                if (!unconfigured) {
                    GlassAction(
                        if (capabilities.canSearchVod) "搜索影片" else "暂无点播源",
                        Modifier.focusProperties { down = belowFocus ?: FocusRequester.Default }
                            .width(128.dp).height(45.dp),
                        enabled = capabilities.canSearchVod
                    ) { model.navigate(Page.SEARCH) }
                }
            }
        }
    }
}
