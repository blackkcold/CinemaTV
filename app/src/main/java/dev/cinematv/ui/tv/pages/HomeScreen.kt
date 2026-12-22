package dev.cinematv.ui.tv.pages

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import dev.cinematv.ui.typography.CinemaTvText as Text
import dev.cinematv.ui.tv.design.TvColors
import dev.cinematv.CinemaViewModel
import dev.cinematv.FocusCoordinator
import dev.cinematv.ui.shared.presentationKey
import dev.cinematv.ui.shared.metadataLine
import dev.cinematv.ui.shared.followConnectionAction
import dev.cinematv.ui.shared.label
import dev.cinematv.data.MediaItem
import dev.cinematv.ui.tv.components.TvEmptyState
import dev.cinematv.Page
import dev.cinematv.ConnectionAction
import dev.cinematv.ConnectionCopy
import dev.cinematv.ConnectionState
import dev.cinematv.ui.tv.components.GlassAction
import dev.cinematv.ui.tv.components.*
import dev.cinematv.ui.tv.focus.*
import dev.cinematv.ui.tv.design.LocalTvLayout
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
@OptIn(ExperimentalFoundationApi::class)
fun HomeScreen(
    model: CinemaViewModel,
    onHeroItemChanged: (dev.cinematv.data.MediaItem?) -> Unit = {},
    onHeroFocusChanged: (Boolean) -> Unit = {},
) {
    val continueItems = model.continueWatching()
    val discovery = model.discovery
    val discoveryTitle = "发现 · 搜索「${discovery.query}」"
    val state = rememberTvListState(model, "page")
    val firstRail = remember { FocusRequester() }
    val entry = LocalContentFocus.current
    val layout = LocalTvLayout.current
    val itemBringIntoViewSpec = LocalBringIntoViewSpec.current
    val route = model.focusRoute
    val registry = LocalTvFocusRegistry.current
    val navigationDown = LocalTvNavigationDown.current
    val navigationOwner = LocalNavigationFocusOwner.current
    val initialFocusVisit = remember(model.focusRoute, navigationOwner) { HomeInitialFocusVisit(navigationOwner) }
    val tabSwitch = LocalTvTabFocusSwitch.current
    val navHasFocus = rememberUpdatedState(LocalNavigationHasFocus.current)
    val scope = rememberCoroutineScope()
    val heroHandoff = remember(route) { HomeHeroFocusHandoff() }
    val emptyTarget = rememberFocusTarget(model, HomeRegions.EMPTY, "primary")
    var heroCollapsed by remember(model.focusRoute) { mutableStateOf(false) }
    var focusedHomeRailKey by remember(model) { mutableStateOf<String?>(null) }
    var verticalJob by remember { mutableStateOf<Job?>(null) }
    // Monotonic request identity: a coroutine that already passed its checks still aborts
    // when a newer request (or a data refresh) superseded it.
    var requestToken by remember { mutableStateOf(0L) }
    val hasLocalRails = continueItems.isNotEmpty() || model.featured.isNotEmpty() || model.tvShows.isNotEmpty()
    val hasRail = hasLocalRails || discovery.items.isNotEmpty()
    val homeCardWidth = (layout.width * .194f).coerceIn(178.dp, 188.dp)
    val showsEmptyState = !hasRail && !discovery.loading
    val isFirstConnection = model.connectionState == ConnectionState.Unconfigured
    val connectionAction = ConnectionCopy.action(model.connectionState, model.sourceCapabilities)
    val emptyActionInteractive = showsEmptyState && !isFirstConnection && connectionAction != ConnectionAction.WAIT
    // The hero is a manual, independent shelf: available movies first, then series,
    // then the bounded discovery result for a LibreTV-only install. It never auto-advances.
    val heroItems = remember(model.featured, model.tvShows, discovery.items) {
        when {
            model.featured.isNotEmpty() -> model.featured.take(8)
            model.tvShows.isNotEmpty() -> model.tvShows.take(8)
            discovery.items.isNotEmpty() -> discovery.items.take(8)
            else -> emptyList()
        }
    }
    val homeItemsByKey = remember(continueItems, model.featured, model.tvShows, discovery.items) {
        (continueItems + model.featured + model.tvShows + discovery.items)
            .associateBy { it.presentationKey }
    }
    // Only a discovery shelf has unverified media types, and it says so.
    val heroEyebrow = if (model.featured.isEmpty() && model.tvShows.isEmpty() &&
        discovery.items.isNotEmpty()) "发现 · 类型未确认" else ""
    // Down from the hero lands on the first real row, or the empty action when the page
    // has nothing else; never on a status line or an uncomposed node.
    val heroBelow = when {
        hasRail -> firstRail
        emptyActionInteractive -> emptyTarget
        else -> null
    }
    val rowsCache = remember(model) { HomeRowsCache() }
    val rows = rowsCache.rows(continueItems, model.featured, model.tvShows, discovery.items, emptyActionInteractive)

    /** Read the rows again inside a key handler: composition order is not a contract. */
    fun currentRows(): List<HomeRow> {
        val historyNow = model.continueWatching()
        return rowsCache.rows(
            history = historyNow,
            featured = model.featured,
            series = model.tvShows,
            discovery = model.discovery.items,
            emptyInteractive = historyNow.isEmpty() && model.featured.isEmpty() &&
                model.tvShows.isEmpty() && model.discovery.items.isEmpty() && !model.discovery.loading &&
                model.connectionState != ConnectionState.Unconfigured &&
                ConnectionCopy.action(model.connectionState, model.sourceCapabilities) != ConnectionAction.WAIT,
        )
    }

    fun lastKeys(rowsNow: List<HomeRow>): Map<String, String> = rowsNow.mapNotNull { row ->
        model.focusCoordinator.restore(route, row.region)?.let { row.region to it }
    }.toMap()

    fun sameFocus(a: FocusCoordinator.Bookmark?, b: FocusCoordinator.Bookmark?): Boolean =
        a?.region == b?.region && a?.itemKey == b?.itemKey

    /**
     * Guarded last resort for a navigation-initiated entry: reveal the hero, then focus its
     * action. It re-checks ownership before scrolling and before requesting, so a stale
     * entry never pulls the viewport or steals focus.
     */
    suspend fun recoverHomeEntry(isCurrent: () -> Boolean) {
        if (!isCurrent()) return
        state.scrollToItem(0)
        withFrameNanos { }
        withFrameNanos { }
        if (!isCurrent()) return
        runCatching { entry.requestFocus() }
    }

    /**
     * Prepare the parent column, then ask for the stable key. Nothing is requested before
     * the row is composed, and every step aborts when the user, the route, the navigation
     * epoch or the row set changed in the meantime.
     */
    fun requestRowFocus(rowsNow: List<HomeRow>, target: HomeTarget, source: FocusCoordinator.Bookmark?,
                        fromNavigation: Boolean) {
        val rowIndex = rowsNow.indexOfFirst { it.region == target.region }
        if (rowIndex < 0) return
        verticalJob?.cancel()
        val token = ++requestToken
        val row = rowsNow[rowIndex]
        val navOwner = navigationOwner
        // The navigation epoch that asked for this move. Re-entering the navigation, or any
        // other content taking focus, makes this request stale even while the route stays.
        val navAcquisition = navOwner?.acquisition
        val contentAcquisition = navOwner?.contentAcquisition
        val entryLease = navAcquisition?.let {
            TvNavigationEntryLease(it, if (model.tvFocusTabSwitch) tabSwitch?.generation else null)
        }
        val layout = state.layoutInfo
        val visibleRow = layout.visibleItemsInfo.firstOrNull { it.key == row.key }
        val rowFullyVisible = visibleRow != null && HomeFocusTraversal.fullyVisible(
            visibleRow.offset, visibleRow.size, layout.viewportStartOffset, layout.viewportEndOffset)
        val current = route == model.focusRoute && !(navOwner?.hasFocus ?: navHasFocus.value) &&
            sameFocus(model.focusCoordinator.last(route), source) && target.itemKey in row.itemKeys
        if (HomeFocusTraversal.canRequestVisibleTarget(fromNavigation, source?.region, target.region,
                rowFullyVisible, registry.isFullyVisible(route, target.region, target.itemKey), current) &&
            registry.request(route, target.region, target.itemKey)) {
            verticalJob = null
            return
        }
        var started: Job? = null
        started = scope.launch {
            try {
                fun stillOwnsContent(): Boolean = !(navOwner?.hasFocus ?: navHasFocus.value)
                fun stillOwnsNavigation(): Boolean = navOwner != null && navOwner.available &&
                    navOwner.hasFocus && entryLease?.isCurrent(navOwner.acquisition, tabSwitch?.generation) == true &&
                    navOwner.contentAcquisition == contentAcquisition
                fun requestIsCurrent(): Boolean = token == requestToken && route == model.focusRoute &&
                    if (fromNavigation) stillOwnsNavigation() else
                        stillOwnsContent() && navOwner?.acquisition == navAcquisition &&
                            navOwner?.contentAcquisition == contentAcquisition &&
                            sameFocus(model.focusCoordinator.last(route), source)
                fun requestVisibleTarget(): Boolean {
                    if (!requestIsCurrent() || fromNavigation ||
                        !HomeFocusTraversal.isOrdinaryRail(source?.region) ||
                        !HomeFocusTraversal.isOrdinaryRail(target.region)) return false
                    val info = state.layoutInfo
                    val item = info.visibleItemsInfo.firstOrNull { it.key == row.key } ?: return false
                    val visible = HomeFocusTraversal.fullyVisible(item.offset, item.size,
                        info.viewportStartOffset, info.viewportEndOffset)
                    if (!visible || !registry.isFullyVisible(route, target.region, target.itemKey)) return false
                    val live = currentRows().firstOrNull { it.region == target.region }
                    return HomeFocusTraversal.canRequestVisibleTarget(false, source?.region, target.region,
                        visible, registry.isFullyVisible(route, target.region, target.itemKey),
                        live?.itemKeys?.contains(target.itemKey) == true) &&
                        registry.request(route, target.region, target.itemKey)
                }
                if (!requestIsCurrent()) return@launch
                val info = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == row.key }
                val fullyVisible = info != null &&
                    info.offset >= state.layoutInfo.viewportStartOffset &&
                    info.offset + info.size <= state.layoutInfo.viewportEndOffset
                // Up from a focused rail can target the compact hero summary, which is
                // already mounted and fully visible above that rail. Skip only the initial
                // settle frames for this content-owned, no-scroll path. Navigation entry,
                // offscreen targets, and every other vertical move keep the original wait.
                val visibleHeroExpansion = !fromNavigation &&
                    target.region == HomeRegions.HERO && heroCollapsed && fullyVisible &&
                    requestIsCurrent()
                if (!fullyVisible) state.scrollToItem(rowIndex)
                if (!fullyVisible && requestVisibleTarget()) return@launch
                if (!visibleHeroExpansion) {
                    withFrameNanos { }
                    withFrameNanos { }
                }
                if (requestVisibleTarget()) return@launch
                // The row must be composed now, and must still exist with the same stable
                // key: a row that vanished while we waited gets no stale request.
                val arrived = state.layoutInfo.visibleItemsInfo.any { it.key == row.key }
                val live = currentRows().firstOrNull { it.region == target.region }
                if (!requestIsCurrent() || !arrived || live == null || target.itemKey !in live.itemKeys) {
                    // Missing is not a jump target: keep the user where they are. Only a
                    // navigation entry falls back to the hero, still under the same guard.
                    if (fromNavigation) recoverHomeEntry { requestIsCurrent() }
                    return@launch
                }
                if (target.region == HomeRegions.HERO && heroCollapsed) {
                    // Expand before resolving the stable primary key. Requesting the compact
                    // summary first would focus a node that is immediately removed by expand.
                    var completed = false
                    val attempt: (FocusRequester) -> Unit = { requester ->
                        if (!completed && requestIsCurrent() &&
                            state.layoutInfo.visibleItemsInfo.any { it.key == row.key } &&
                            currentRows().any { it.region == target.region && target.itemKey in it.itemKeys }) {
                            completed = runCatching { requester.requestFocus() }.getOrDefault(false)
                        }
                    }
                    heroHandoff.clear()
                    heroHandoff.pending = attempt
                    heroCollapsed = false
                    try {
                        // Placement attempts focus before the first draw. Retry only after
                        // placement if the platform could not yet accept the request.
                        repeat(6) {
                            if (completed || !requestIsCurrent()) return@launch
                            heroHandoff.placedTarget?.let(attempt)
                            if (completed) return@launch
                            withFrameNanos { }
                        }
                    } finally {
                        if (heroHandoff.pending === attempt) heroHandoff.clear()
                    }
                    if (!requestIsCurrent() || state.layoutInfo.visibleItemsInfo.none { it.key == row.key } ||
                        currentRows().none { it.region == target.region && target.itemKey in it.itemKeys }) {
                        if (fromNavigation && requestIsCurrent()) recoverHomeEntry { requestIsCurrent() }
                        return@launch
                    }
                }
                val result = registry.restore(route,
                    FocusCoordinator.Bookmark(target.region, target.itemKey, target.fallbackIndex),
                    isCurrent = { requestIsCurrent() })
                if (result == FocusRestoreResult.Missing && fromNavigation) {
                    recoverHomeEntry { requestIsCurrent() }
                }
            } finally {
                if (verticalJob === started) verticalJob = null
            }
        }
        verticalJob = started
    }

    /** Returns false at a boundary: the key then keeps its existing owner. */
    fun requestVertical(fromRegion: String, direction: Int): Boolean {
        val rowsNow = currentRows()
        val target = HomeFocusTraversal.verticalTarget(rowsNow, fromRegion, direction, lastKeys(rowsNow))
            ?: return false
        requestRowFocus(rowsNow, target, model.focusCoordinator.last(route), fromNavigation = false)
        return true
    }

    /**
     * Down from the floating navigation: restore the last valid HOME row, else the hero.
     * Returns false when the navigation does not own focus, so the default path stays.
     */
    fun requestHomeEntry(): Boolean {
        val navOwner = navigationOwner
        if (navOwner == null || !navOwner.hasFocus) return false
        val rowsNow = currentRows()
        if (rowsNow.isEmpty()) return false
        val last = model.focusCoordinator.last(route)
        val row = rowsNow.firstOrNull { it.region == last?.region } ?: rowsNow.first()
        val candidate = (if (row.region == last?.region) last?.itemKey else null)
            ?: model.focusCoordinator.restore(route, row.region) ?: row.entryKey
        val itemKey = candidate.takeIf { it in row.itemKeys } ?: row.entryKey
        requestRowFocus(rowsNow,
            HomeTarget(row.key, row.region, itemKey, row.itemKeys.indexOf(itemKey).coerceAtLeast(0)),
            source = null, fromNavigation = true)
        return true
    }

    val relayOwner = remember(model) { Any() }
    val entryRequest = rememberUpdatedState(newValue = { requestHomeEntry() })
    DisposableEffect(navigationDown, relayOwner) {
        navigationDown.setHandler(relayOwner) { entryRequest.value() }
        onDispose { navigationDown.clearHandler(relayOwner) }
    }

    val entryBookmark = remember { model.focusCoordinator.last(model.focusRoute) }
    var prepared by remember { mutableStateOf(false) }
    LaunchedEffect(rows, showsEmptyState) {
        // Data changes only invalidate an unfinished focus request. They must never move the
        // viewport or pull focus back to the entry bookmark while the user is browsing.
        verticalJob?.cancel()
        if (prepared) return@LaunchedEffect
        withFrameNanos { }
        // Entry preparation happens once: reveal the bookmarked row if this visit started
        // on a known row, otherwise leave the hero as the landing target.
        if (rows.isNotEmpty()) {
            val index = resolveLazyFocusTarget(rows.map { it.region }, entryBookmark?.region.orEmpty())?.index ?: 0
            if (state.layoutInfo.visibleItemsInfo.none { it.key == rows[index].key }) state.scrollToItem(index)
        }
        prepared = true
    }
    RestorePageFocus(model, ready = prepared)
    // The hero is the HOME landing target. RestorePageFocus owns bookmarked rows;
    // this only completes the no-bookmark entry after the hero has composed.
    val homeBookmark = remember(model.focusRoute) { model.focusCoordinator.last(model.focusRoute) }
    var initialHeroFocusDone by remember(model.focusRoute) { mutableStateOf(false) }
    LaunchedEffect(prepared, heroItems.isNotEmpty()) {
        if (!initialHeroFocusDone && prepared && heroItems.isNotEmpty() &&
            (homeBookmark == null || homeBookmark.region == HomeRegions.HERO)) {
            val guard = initialFocusVisit.guard(route, model.focusCoordinator.last(route))
            fun current() = guard.canRequest(model.focusRoute, model.focusCoordinator.last(route), model.tvFocusTabSwitch)
            // User input may acquire navigation or another content target during either
            // frame, even when Tab switching is disabled. The initial empty hero can
            // also have held focus before the replacement hero was composed.
            if (current()) {
                withFrameNanos { }
                if (current()) {
                    withFrameNanos { }
                    if (current()) runCatching { entry.requestFocus() }
                }
            }
            initialHeroFocusDone = true
        }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides RailViewportBringIntoViewSpec) {
        LazyColumn(state = state, modifier = Modifier.fillMaxSize().padding(top = layout.contentTop).testTag("tv-page-home"), contentPadding = PaddingValues(bottom = 45.dp)) {
            item(key = "hero") {
                CompositionLocalProvider(LocalBringIntoViewSpec provides itemBringIntoViewSpec) {
                    Box(Modifier.fillMaxWidth().focusGroup()
                        .onFocusChanged {
                            if (it.hasFocus) heroCollapsed = false
                            onHeroFocusChanged(it.hasFocus)
                        }) {
                        // The VM intentionally delays artwork/backdrop changes by 210ms.
                        // A compact label follows the native focus event immediately while
                        // the root artwork keeps that debounce to avoid rapid image churn.
                        val currentHomeItem = focusedHomeRailKey?.let(homeItemsByKey::get)
                            ?: model.focused ?: heroItems.firstOrNull()
                        if (heroCollapsed && currentHomeItem != null) {
                            HomeRailFocusHeader(currentHomeItem, model, layout.gutter)
                        } else {
                            val heroFocusTarget = rememberFocusTarget(model, HomeRegions.HERO, "primary")
                            if (heroItems.isEmpty()) {
                                SideEffect { onHeroItemChanged(null) }
                                CinemaHero(null, model, belowFocus = heroBelow, primaryTarget = heroFocusTarget,
                                    onPrimaryPlaced = heroHandoff::placed)
                            } else {
                                TvHero(heroItems.size, Modifier.height(layout.heroHeight)) { page ->
                                    val heroItem = heroItems[page]
                                    SideEffect { onHeroItemChanged(heroItem) }
                                    CinemaHero(heroItem, model, eyebrow = heroEyebrow, belowFocus = heroBelow,
                                        primaryTarget = heroFocusTarget, onPrimaryPlaced = heroHandoff::placed)
                                }
                            }
                        }
                    }
                }
            }
            if (continueItems.isNotEmpty()) item(key = "continue") {
                CompositionLocalProvider(LocalBringIntoViewSpec provides itemBringIntoViewSpec) {
                    ContentRail("继续观看", continueItems, model, continueWatching = true, entryRequester = firstRail,
                        cardWidth = homeCardWidth,
                        regionKey = HomeRegions.CONTINUE,
                        onRailFocusChanged = {
                            if (it) heroCollapsed = true else focusedHomeRailKey = null
                        },
                        onFocusedItemChanged = { focusedHomeRailKey = it.presentationKey },
                        onVerticalMove = { requestVertical(HomeRegions.CONTINUE, it) })
                }
            }
            if (model.featured.isNotEmpty()) item(key = "movies") {
                CompositionLocalProvider(LocalBringIntoViewSpec provides itemBringIntoViewSpec) {
                    ContentRail("为你精选", model.featured, model, portrait = false,
                        cardWidth = homeCardWidth,
                        entryRequester = firstRail.takeIf { continueItems.isEmpty() },
                        regionKey = HomeRegions.FEATURED,
                        onRailFocusChanged = {
                            if (it) heroCollapsed = true else focusedHomeRailKey = null
                        },
                        onFocusedItemChanged = { focusedHomeRailKey = it.presentationKey },
                        onVerticalMove = { requestVertical(HomeRegions.FEATURED, it) },
                        action = {
                            GlassAction("查看全部", Modifier.height(36.dp)) { model.navigate(Page.MOVIES) }
                        })
                }
            }
            if (model.tvShows.isNotEmpty()) item(key = "series") {
                CompositionLocalProvider(LocalBringIntoViewSpec provides itemBringIntoViewSpec) {
                    ContentRail("值得追的好故事", model.tvShows, model, portrait = false,
                        cardWidth = homeCardWidth,
                        entryRequester = firstRail.takeIf { continueItems.isEmpty() && model.featured.isEmpty() },
                        regionKey = HomeRegions.SERIES,
                        onRailFocusChanged = {
                            if (it) heroCollapsed = true else focusedHomeRailKey = null
                        },
                        onFocusedItemChanged = { focusedHomeRailKey = it.presentationKey },
                        onVerticalMove = { requestVertical(HomeRegions.SERIES, it) })
                }
            }
            if (discovery.items.isNotEmpty()) item(key = "discover") {
                CompositionLocalProvider(LocalBringIntoViewSpec provides itemBringIntoViewSpec) {
                    Column {
                        ContentRail(discoveryTitle, discovery.items, model, portrait = false,
                            cardWidth = homeCardWidth,
                            entryRequester = firstRail.takeIf { !hasLocalRails },
                            regionKey = HomeRegions.DISCOVERY,
                            onRailFocusChanged = {
                                if (it) heroCollapsed = true else focusedHomeRailKey = null
                            },
                            onFocusedItemChanged = { focusedHomeRailKey = it.presentationKey },
                            onVerticalMove = { requestVertical(HomeRegions.DISCOVERY, it) })
                        Row(Modifier.padding(start = layout.gutter, top = 2.dp)) {
                            GlassAction(if (discovery.loading) "正在搜索…" else "换一批",
                                Modifier.width(132.dp).height(40.dp), enabled = !discovery.loading) { model.rotateDiscovery() }
                        }
                    }
                }
            }
            if (showsEmptyState) item(key = "home-empty") {
                CompositionLocalProvider(LocalBringIntoViewSpec provides itemBringIntoViewSpec) {
                    val connection = model.connectionState
                    val capabilities = model.sourceCapabilities
                    val action = ConnectionCopy.action(connection, capabilities)
                    if (connection == ConnectionState.Unconfigured) {
                        TvEmptyState(
                            title = "第一次使用",
                            detail = "在「设置 → 连接服务」填写你的 LibreTV 服务地址，再选择「连接 / 刷新」。",
                            modifier = Modifier.padding(horizontal = layout.gutter, vertical = 24.dp)
                                .testTag("home-unconfigured-guidance"),
                        )
                    } else {
                        val title = when (action) {
                            ConnectionAction.SEARCH -> "还没有可看的推荐"
                            ConnectionAction.OPEN_LIVE -> "直播订阅已就绪"
                            ConnectionAction.EDIT_SOURCES -> "先添加点播源"
                            ConnectionAction.EDIT_CONNECTION -> "检查影视服务连接"
                            ConnectionAction.WAIT -> "正在连接影视服务"
                        }
                        val detail = ConnectionCopy.summary(connection, capabilities) + when (action) {
                            ConnectionAction.SEARCH -> " · 可搜索影片与剧集"
                            ConnectionAction.OPEN_LIVE -> " · 可以先打开直播频道"
                            ConnectionAction.EDIT_SOURCES -> " · 添加后可搜索和浏览"
                            else -> ""
                        }
                        TvEmptyState(
                            title = title,
                            detail = detail,
                            modifier = Modifier.padding(horizontal = layout.gutter, vertical = 24.dp),
                            action = if (action == ConnectionAction.WAIT) null else {
                                {
                                    GlassAction(action.label(),
                                        Modifier.focusRequester(emptyTarget).width(174.dp).height(44.dp)
                                            .testTag("home-empty-primary"),
                                        prominent = true,
                                        onFocus = { model.focusCoordinator.remember(route, HomeRegions.EMPTY, "primary") }) {
                                        model.followConnectionAction(action)
                                    }
                                }
                            }
                        )
                    }
                }
            }
            if (!hasRail && model.busy && !discovery.loading) item(key = "home-loading") {
                CompositionLocalProvider(LocalBringIntoViewSpec provides itemBringIntoViewSpec) {
                    Text("正在准备你的影院…", color = TvColors.Secondary, fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = layout.gutter, vertical = 12.dp))
                }
            }
            if (discovery.items.isEmpty() && discovery.loading) item(key = "discover-loading") {
                CompositionLocalProvider(LocalBringIntoViewSpec provides itemBringIntoViewSpec) {
                    Text("正在为你搜索「${discovery.query}」…", color = TvColors.Secondary, fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = layout.gutter, vertical = 12.dp))
                }
            }
            if (discovery.message.isNotBlank()) item(key = "discover-status") {
                CompositionLocalProvider(LocalBringIntoViewSpec provides itemBringIntoViewSpec) {
                    if (discovery.items.isEmpty()) {
                        TvErrorState("推荐暂时不可用", discovery.message,
                            onRetry = { model.rotateDiscovery() },
                            modifier = Modifier.padding(horizontal = layout.gutter, vertical = 16.dp))
                    } else {
                        TvStatusLine(discovery.message,
                            Modifier.padding(horizontal = layout.gutter, vertical = 8.dp), error = true)
                    }
                }
            }
            if (model.catalogAttribution.isNotBlank()) item(key = "attribution") {
                CompositionLocalProvider(LocalBringIntoViewSpec provides itemBringIntoViewSpec) {
                    Text(model.catalogAttribution, color = TvColors.Secondary, fontSize = 11.sp, modifier = Modifier.padding(horizontal = layout.gutter, vertical = 16.dp))
                }
            }
        }
    }
}

@Composable
private fun HomeRailFocusHeader(
    item: MediaItem,
    model: CinemaViewModel,
    gutter: androidx.compose.ui.unit.Dp,
) {
    var focused by remember(item.presentationKey) { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    val metadata = item.metadataLine().ifBlank { if (item.isTv) "剧集" else "电影" }
    Row(
        Modifier.fillMaxWidth().height(82.dp).padding(horizontal = gutter)
            .background(Brush.horizontalGradient(
                0f to TvColors.Surface.copy(alpha = .92f),
                .38f to TvColors.Surface.copy(alpha = .66f),
                .72f to TvColors.Surface.copy(alpha = .2f),
                1f to Color.Transparent,
            ), shape)
            .then(if (focused) Modifier.border(2.dp, TvColors.Text, shape) else Modifier)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) model.focusCoordinator.remember(
                    model.focusRoute, HomeRegions.HERO, "primary")
            }
            .clickable { model.open(item) }
            .testTag("home-focused-summary")
            .padding(end = 22.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(item.title, color = TvColors.Text, fontSize = 27.sp, lineHeight = 32.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("home-focused-summary-title"))
            Text(metadata, color = TvColors.Secondary, fontSize = 14.sp, lineHeight = 18.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A pending expansion can only use the primary button after its placement callback. */
private class HomeHeroFocusHandoff {
    var pending: ((FocusRequester) -> Unit)? = null
    var placedTarget: FocusRequester? = null
        private set

    fun placed(target: FocusRequester) {
        val request = pending ?: return
        placedTarget = target
        request(target)
    }

    fun clear() {
        pending = null
        placedTarget = null
    }
}
