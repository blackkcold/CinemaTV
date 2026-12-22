package dev.cinematv.ui.tv.pages

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.cinematv.ui.typography.CinemaTvText as Text
import dev.cinematv.CinemaViewModel
import dev.cinematv.ConnectionAction
import dev.cinematv.ConnectionCopy
import dev.cinematv.ui.tv.components.GlassAction
import dev.cinematv.ui.shared.*
import dev.cinematv.ui.tv.components.CatalogPagingControls
import dev.cinematv.ui.tv.components.TvChip
import dev.cinematv.ui.tv.components.TvDialogFrame
import dev.cinematv.ui.tv.components.TvEmptyState
import dev.cinematv.ui.tv.components.TvErrorState
import dev.cinematv.ui.tv.components.TvLoadingState
import dev.cinematv.ui.tv.components.TvPageHeader
import dev.cinematv.ui.tv.components.FocusMediaCard
import dev.cinematv.ui.tv.design.*
import dev.cinematv.ui.tv.focus.*

@Composable
fun ExploreScreen(model: CinemaViewModel) {
    val items = remember(model.browseMovies, model.browseSeries) {
        (model.browseMovies + model.browseSeries).distinctBy { it.presentationKey }
    }
    val itemKeys = remember(items) { items.map { it.presentationKey } }
    val layout = LocalTvLayout.current
    val route = model.focusRoute
    val effects = LocalTvEffects.current
    val saved = remember { model.focusCoordinator.restore(model.focusRoute, "coverflow") }
    // Appending movies inserts before series. Retain the selected work's key,
    // not its old numeric position, while the paging panel has focus.
    var activeKey by remember { mutableStateOf(saved) }
    val active = itemKeys.indexOf(activeKey).coerceAtLeast(0)
    val activeItem = items.getOrNull(active)
    val list = rememberTvListState(model, "coverflow")
    val cardWidth = (layout.height * .29f).coerceIn(130.dp, 220.dp)
    val inset = (layout.width - cardWidth) / 2
    val entry = LocalContentFocus.current
    val nav = LocalNavigationFocus.current
    val navigationOwner = LocalNavigationFocusOwner.current
    val navigationDown = LocalTvNavigationDown.current
    val tabSwitch = LocalTvTabFocusSwitch.current
    val relayOwner = remember { Any() }
    var requestedEntry by remember { mutableStateOf<TvNavigationEntryLease?>(null) }
    val connectionState = model.connectionState
    val retryableEntry = connectionState is dev.cinematv.ConnectionState.Unreachable ||
        connectionState is dev.cinematv.ConnectionState.Incompatible
    val entryAction = ConnectionCopy.action(connectionState, model.sourceCapabilities)
    DisposableEffect(navigationDown, model.tvFocusTabSwitch, relayOwner) {
        if (model.tvFocusTabSwitch) navigationDown.setHandler(relayOwner) {
            val owner = navigationOwner
            if (owner?.hasFocus == true) {
                requestedEntry = TvNavigationEntryLease(owner.acquisition, tabSwitch?.generation)
                true
            } else false
        }
        onDispose { navigationDown.clearHandler(relayOwner) }
    }
    LaunchedEffect(requestedEntry, items.isEmpty(), model.busy, retryableEntry, entryAction) {
        val lease = requestedEntry ?: return@LaunchedEffect
        fun current() = model.focusRoute == route && navigationOwner?.hasFocus == true &&
            lease.isCurrent(navigationOwner.acquisition, tabSwitch?.generation)
        if (!current()) { requestedEntry = null; return@LaunchedEffect }
        val ready = items.isNotEmpty() || (!model.busy && (retryableEntry || entryAction != ConnectionAction.WAIT))
        if (ready) {
            withFrameNanos { }
            awaitFocus(entry) { current() }
            requestedEntry = null
        }
    }
    val registry = LocalTvFocusRegistry.current
    RegisterLazyFocusRegion(model, "coverflow", list, itemKeys)
    val pagingOpener = rememberFocusTarget(model, "catalog-panel", "open")
    var pagingOpen by remember { mutableStateOf(false) }
    var pagingWasOpened by remember { mutableStateOf(false) }
    var pendingFocusKey by remember { mutableStateOf<String?>(null) }
    RestorePageFocus(model)
    val coverflowBookmark = remember(model.focusRoute) { model.focusCoordinator.last(model.focusRoute) }
    var initialCoverflowFocusDone by remember(model.focusRoute) { mutableStateOf(false) }
    LaunchedEffect(model.focusRoute, items.isEmpty()) {
        if (!initialCoverflowFocusDone && items.isNotEmpty() &&
            (coverflowBookmark == null || coverflowBookmark.region != "coverflow")) {
            val acquisition = navigationOwner?.contentAcquisition
            withFrameNanos { }; withFrameNanos { }
            if (model.focusRoute != route || (model.tvFocusTabSwitch && (navigationOwner?.hasFocus == true ||
                navigationOwner?.contentAcquisition != acquisition))) return@LaunchedEffect
            runCatching { entry.requestFocus() }
            initialCoverflowFocusDone = true
        }
    }
    LaunchedEffect(pagingOpen) {
        if (!pagingOpen && pagingWasOpened) {
            awaitFocus(pagingOpener) { !pagingOpen && model.focusRoute == route }
        }
    }
    LaunchedEffect(itemKeys, model.focusRoute) {
        if (activeKey !in itemKeys) activeKey = itemKeys.firstOrNull().orEmpty()
        if (pendingFocusKey !in itemKeys) pendingFocusKey = null
    }
    LaunchedEffect(pendingFocusKey, itemKeys, model.focusRoute) {
        val targetKey = pendingFocusKey ?: return@LaunchedEffect
        val targetIndex = itemKeys.indexOf(targetKey)
        if (targetIndex < 0) {
            pendingFocusKey = null
            return@LaunchedEffect
        }
        if (effects.reducedMotion) list.scrollToItem(targetIndex) else list.animateScrollToItem(targetIndex)
        repeat(10) {
            withFrameNanos { }
            if (pendingFocusKey != targetKey || model.focusRoute != route) return@LaunchedEffect
            if (registry.request(route, "coverflow", targetKey)) {
                pendingFocusKey = null
                return@LaunchedEffect
            }
        }
        if (pendingFocusKey == targetKey) pendingFocusKey = null
    }
    Column(Modifier.fillMaxSize().padding(top = layout.contentTop).testTag("tv-page-explore"), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.fillMaxWidth().padding(horizontal = layout.gutter, vertical = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text(activeItem?.title ?: "发现作品", color = TvColors.Text, fontSize = 30.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("explore-title"))
            Text(activeItem?.metadataLine()?.ifBlank { "左右探索 · 按确认键进入详情" }
                ?: "左右探索 · 按确认键进入详情", color = TvColors.Secondary, fontSize = 14.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (items.isEmpty()) {
            val state = model.connectionState
            val capabilities = model.sourceCapabilities
            val action = ConnectionCopy.action(state, capabilities)
            val retryable = state is dev.cinematv.ConnectionState.Unreachable ||
                state is dev.cinematv.ConnectionState.Incompatible
            when {
                model.busy -> TvLoadingState(
                    "正在载入发现…",
                    Modifier.padding(horizontal = layout.gutter, vertical = 28.dp),
                )
                retryable -> TvErrorState(
                    title = "发现暂时无法载入",
                    detail = ConnectionCopy.summary(state, capabilities),
                    onRetry = { model.refreshCatalog() },
                    modifier = Modifier.padding(horizontal = layout.gutter, vertical = 28.dp),
                    retryModifier = Modifier.focusRequester(entry),
                )
                else -> TvEmptyState(
                    title = when (action) {
                        ConnectionAction.SEARCH -> "还没有可探索的作品"
                        ConnectionAction.OPEN_LIVE -> "直播订阅已就绪"
                        ConnectionAction.EDIT_SOURCES -> "先添加点播源"
                        ConnectionAction.EDIT_CONNECTION -> "检查影视服务连接"
                        ConnectionAction.WAIT -> "正在连接影视服务"
                    },
                    detail = ConnectionCopy.summary(state, capabilities),
                    modifier = Modifier.padding(horizontal = layout.gutter, vertical = 28.dp),
                    action = if (action == ConnectionAction.WAIT) null else {
                        {
                            TvChip(action.label(), modifier = Modifier.focusRequester(entry)
                                .testTag("explore-empty-primary")) {
                                model.followConnectionAction(action)
                            }
                        }
                    },
                )
            }
        } else LazyRow(state = list, modifier = Modifier.testTag("discovery-coverflow").fillMaxWidth().weight(1f).focusRestorer(),
            verticalAlignment = Alignment.CenterVertically,
            contentPadding = PaddingValues(horizontal = inset, vertical = 25.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            itemsIndexed(items, key = { _, item -> item.presentationKey }) { index, item ->
                val center = index == active
                val tilt by animateFloatAsState(if (effects.reducedMotion) 0f else when { index < active -> 12f; index > active -> -12f; else -> 0f }, tween(effects.focusMillis), label = "coverflow-tilt")
                val scale by animateFloatAsState(if (center) 1f else .90f, tween(effects.focusMillis), label = "coverflow-scale")
                val target = rememberFocusTarget(model, "coverflow", item.presentationKey)
                FocusMediaCard(item, onFocus = {
                    activeKey = item.presentationKey
                    if (pendingFocusKey != item.presentationKey) pendingFocusKey = null
                    model.onMediaFocus(item, "coverflow", index)
                }, onClick = { pendingFocusKey = null; model.open(item) }, portrait = true, showCaption = false,
                    modifier = Modifier.width(cardWidth).focusRequester(target)
                        .then(if (index == active) Modifier.focusRequester(entry) else Modifier)
                        .focusProperties { up = nav; down = pagingOpener }
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) false else {
                                if (event.key == Key.DirectionLeft || event.key == Key.DirectionRight) {
                                    val nextKey = nextCoverflowFocusTarget(itemKeys, item.presentationKey,
                                        pendingFocusKey, if (event.key == Key.DirectionRight) 1 else -1)
                                    if (nextKey != null) {
                                        registry.request(route, "coverflow", nextKey)
                                        // Keep a center request even if the target was already
                                        // attached; adjacent cards otherwise retain an off-center
                                        // position after immediate focus transfer.
                                        pendingFocusKey = nextKey
                                    }
                                    true
                                } else {
                                    // A queued lazy target must not take focus after the user
                                    // chose OK, Up, Down, Back, or another non-horizontal action.
                                    pendingFocusKey = null
                                    false
                                }
                            }
                        }
                        .graphicsLayer { scaleX = scale; scaleY = scale; rotationY = tilt; alpha = if (center) 1f else .67f; cameraDistance = 16f * density },
                    selected = item.presentationKey == model.selected?.presentationKey)
            }
        }
        // Reuse the caption band rather than reduce the coverflow's vertical budget.
        // A short LazyRow would clip the offscreen-rendered, translucent side cards.
        Box(Modifier.fillMaxWidth().padding(horizontal = layout.gutter).padding(bottom = 20.dp)) {
            Text("按确认键查看详情", color = TvColors.Secondary, fontSize = 13.sp,
                modifier = Modifier.align(Alignment.TopCenter).padding(bottom = 18.dp))
            GlassAction("目录与加载", Modifier.testTag("catalog-panel-open").align(Alignment.TopEnd)
                .focusRequester(pagingOpener).focusProperties { up = entry }.width(140.dp).height(36.dp),
                onFocus = { model.focusCoordinator.remember(model.focusRoute, "catalog-panel", "open") }) {
                pagingWasOpened = true; pagingOpen = true
            }
        }
    }
    if (pagingOpen) {
        val close = remember { FocusRequester() }
        TvDialogFrame(onDismissRequest = { pagingOpen = false }, maxWidth = 600.dp) {
            Text("目录状态与加载", color = TvColors.Text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            GlassAction("关闭", Modifier.testTag("catalog-panel-close").focusRequester(close).width(125.dp).height(36.dp)) {
                pagingOpen = false
            }
            CatalogPagingControls(model, false)
            CatalogPagingControls(model, true)
            LaunchedEffect(Unit) { awaitFocus(close) }
        }
    }
}
