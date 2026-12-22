package dev.cinematv.ui.tv.pages

import dev.cinematv.ui.icons.CinemaSymbol
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cinematv.ui.typography.CinemaTvText as Text
import dev.cinematv.FocusCoordinator
import dev.cinematv.CinemaViewModel
import dev.cinematv.Page
import dev.cinematv.data.LibraryStatus
import dev.cinematv.data.EpisodePlaybackAction
import dev.cinematv.data.MediaDomainMapper
import dev.cinematv.ui.tv.components.EpisodeGroupGlass
import dev.cinematv.ui.tv.components.DetailEpisodePanelHeader
import dev.cinematv.ui.tv.components.GlassAction
import dev.cinematv.ui.tv.components.SourceSwitchIcon
import dev.cinematv.ui.shared.*
import dev.cinematv.ui.tv.components.CinemaGlassSurface
import dev.cinematv.ui.tv.components.TvChip
import dev.cinematv.ui.tv.components.TvEmptyState
import dev.cinematv.ui.tv.components.TvDialogFrame
import dev.cinematv.ui.tv.components.TvDialogHeading
import dev.cinematv.ui.tv.components.TvLoadingState
import dev.cinematv.ui.tv.design.*
import dev.cinematv.ui.tv.focus.*
import kotlinx.coroutines.launch
import dev.nativekit.tv.TvChoiceGridRow
import dev.nativekit.core.KitSize

@Composable
@OptIn(ExperimentalFoundationApi::class)
fun DetailScreen(model: CinemaViewModel) {
    val libraryVersion = model.libraryVersion
    val item = model.selected
    if (item == null) {
        // A restored DETAIL route can outlive its selection; never leave a blank page.
        val backFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) { awaitFocus(backFocus) { model.selected == null } }
        Box(Modifier.fillMaxSize().testTag("tv-page-detail"), contentAlignment = Alignment.Center) {
            TvEmptyState(
                title = "作品信息未加载",
                detail = "返回列表并重新选择一部作品",
                action = { TvChip("返回", modifier = Modifier.focusRequester(backFocus)) { model.back() } },
            )
        }
        return
    }
    val resumeIndex = item.lastEpisode.coerceIn(0, (item.episodes.size - 1).coerceAtLeast(0))
    val resumeProgress = model.episodeProgress(resumeIndex)
    val preflightFocus = rememberFocusTarget(model, "actions", "preflight")
    val layout = LocalTvLayout.current
    val entry = LocalContentFocus.current
    val primary = rememberFocusTarget(model, "actions", "play")
    val sourceFocus = rememberFocusTarget(model, "actions", "source")
    val moreFocus = rememberFocusTarget(model, "actions", "more")
    val workNavigationFocus = rememberFocusTarget(model, "actions", "work-navigation")
    val itemBringIntoViewSpec = LocalBringIntoViewSpec.current
    val state = rememberTvListState(model, "detail-page")
    val scope = rememberCoroutineScope()
    var episodeFocusEpoch by remember { mutableIntStateOf(0) }
    val moreCloseFocus = remember { FocusRequester() }
    val sourceSearchFocus = remember { FocusRequester() }
    var workNavigationRequest by remember { mutableIntStateOf(0) }
    var picker by remember { mutableStateOf(false) }
    var pickerWasOpened by remember { mutableStateOf(false) }
    var moreOpen by remember { mutableStateOf(false) }
    var moreOpenForSource by remember { mutableStateOf(false) }
    var sourceReturnToPrimary by remember { mutableStateOf(false) }
    var moreWasOpened by remember { mutableStateOf(false) }
    var synopsisExpanded by remember(item.presentationKey) { mutableStateOf(false) }
    var synopsisOverflows by remember(item.presentationKey, item.description) { mutableStateOf(false) }
    val registry = LocalTvFocusRegistry.current
    val episodeRowStart = 2
    val groupedEpisodes = item.episodes.size > 12
    val grid = remember(item.episodes.size, groupedEpisodes) {
        detailEpisodeGrid(item.episodes.size)
    }
    var episodePage by rememberSaveable(item.presentationKey, item.episodes.size) { mutableIntStateOf(0) }
    var previewEpisode by rememberSaveable(item.presentationKey, item.episodes.size) { mutableIntStateOf(0) }
    val groupFocus = remember { FocusRequester() }
    val displayedPage = episodePage.coerceIn(0, (grid.pageCount - 1).coerceAtLeast(0))
    val episodeRows = grid.rows(displayedPage)
    fun focusEpisode(rawIndex: Int) {
        if (item.episodes.isEmpty()) return
        val index = rawIndex.coerceIn(0, item.episodes.lastIndex)
        val route = model.focusRoute
        val request = ++episodeFocusEpoch
        val bookmark = model.focusCoordinator.last(route)
        val page = grid.pageOf(index)
        val samePage = episodePage == page
        episodePage = page
        previewEpisode = index
        if (samePage && registry.request(route, "episodes", index.toString())) return
        scope.launch {
            withFrameNanos { }
            if (request != episodeFocusEpoch || model.focusRoute != route ||
                model.focusCoordinator.last(route) !== bookmark) return@launch
            val row = episodeRowStart + grid.rowOf(index)
            val visible = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == row }
            if (visible == null) state.scrollToItem(row)
            repeat(48) {
                if (request != episodeFocusEpoch || model.focusRoute != route ||
                    model.focusCoordinator.last(route) !== bookmark) return@launch
                if (registry.request(route, "episodes", index.toString())) return@launch
                withFrameNanos { }
            }
        }
    }
    fun focusEpisodeGroup() {
        if (runCatching { groupFocus.requestFocus() }.getOrDefault(false)) return
        val route = model.focusRoute
        val request = ++episodeFocusEpoch
        scope.launch {
            state.scrollToItem(episodeRowStart - 1)
            repeat(48) {
                if (request != episodeFocusEpoch || model.focusRoute != route) return@launch
                if (runCatching { groupFocus.requestFocus() }.getOrDefault(false)) return@launch
                withFrameNanos { }
            }
        }
    }
    DisposableEffect(model.focusRoute, state, item.episodes.size, episodeRowStart) {
        registry.attachLazyRegion(model.focusRoute, "episodes") { key, fallbackIndex ->
            if (item.episodes.isEmpty()) null else {
                val episode = (key.toIntOrNull() ?: fallbackIndex)
                    .coerceIn(0, item.episodes.lastIndex)
                episodePage = grid.pageOf(episode)
                previewEpisode = episode
                withFrameNanos { }
                state.scrollToItem(episodeRowStart + grid.rowOf(episode))
                episode.toString()
            }
        }
        onDispose { registry.detachLazyRegion(model.focusRoute, "episodes") }
    }
    LaunchedEffect(item.presentationKey, MediaDomainMapper.versionId(item), model.detailLoading,
        item.episodes.size, resumeIndex, model.playbackPreflightEnabled) {
        if (!model.detailLoading && item.episodes.isNotEmpty() && model.playbackPreflightEnabled) {
            model.preflightEpisode(resumeIndex)
        } else {
            model.cancelPlaybackPreflight()
        }
    }
    DisposableEffect(model, item.presentationKey) {
        onDispose { model.cancelPlaybackPreflight() }
    }
    // A missing playlist waits for the request result before fallback focus is restored. Existing
    // bookmarks remain authoritative, so a late response never pulls focus away from the viewer.
    RestorePageFocus(model)
    LaunchedEffect(picker) {
        if (!picker && pickerWasOpened) {
            awaitFocus(moreFocus) { !picker && pickerWasOpened && model.page == Page.DETAIL }
        }
    }
    LaunchedEffect(moreOpen) {
        if (moreOpen) {
            moreWasOpened = true
        } else if (moreWasOpened && !picker) {
            moreWasOpened = false
            val target = if (sourceReturnToPrimary) primary else if (moreOpenForSource) sourceFocus else moreFocus
            sourceReturnToPrimary = false
            moreOpenForSource = false
            awaitFocus(target) { !moreOpen && !picker && model.page == Page.DETAIL }
        }
    }
    LaunchedEffect(model.detailSourcePickerRequested, item.presentationKey) {
        if (model.consumeDetailSourcePickerRequest()) {
            moreOpenForSource = true
            sourceReturnToPrimary = false
            moreOpen = true
            model.findAlternatives()
        }
    }
    val workNavigationIndex = episodeRowStart + if (item.episodes.isEmpty()) 1 else episodeRows
    fun openWorkNavigation() {
        val navigation = model.workNavigation?.takeIf { it.visible } ?: return
        val seasonId = navigation.selectedSeasonId
        val workId = navigation.workId
        val openingItemKey = item.presentationKey
        val route = model.focusRoute
        val openingBookmark = model.focusCoordinator.last(route)
        val request = ++workNavigationRequest
        fun focusStillOnOpeningAction() =
            openingBookmark != null && model.focusCoordinator.last(route) === openingBookmark
        scope.launch {
            fun isCurrentRequest() = request == workNavigationRequest && route == model.focusRoute &&
                model.workNavigation?.workId == workId && model.selected?.presentationKey == openingItemKey &&
                focusStillOnOpeningAction()
            fun requestSeasonFocus() = isCurrentRequest() &&
                registry.request(route, "work-seasons", seasonId)
            if (!isCurrentRequest()) return@launch
            state.scrollToItem(workNavigationIndex)
            // Try an already attached target immediately after scrolling. When the row is lazy and
            // still offscreen, wait on a bounded number of actual Compose frames and recheck both
            // route ownership and the live requester. A fixed 2s layout deadline can expire on a
            // slow 4K renderer even though the requested row is still being laid out.
            if (requestSeasonFocus()) return@launch
            var navigationLaidOut = state.layoutInfo.visibleItemsInfo.any { it.key == "work-navigation" }
            var frames = 0
            while (!navigationLaidOut && frames < 48) {
                if (!isCurrentRequest()) return@launch
                withFrameNanos { }
                frames++
                if (!isCurrentRequest()) return@launch
                if (requestSeasonFocus()) return@launch
                navigationLaidOut = state.layoutInfo.visibleItemsInfo.any { it.key == "work-navigation" }
            }
            if (!navigationLaidOut || !isCurrentRequest()) return@launch
            if (requestSeasonFocus()) return@launch

            // An offscreen season may not have a live requester yet. The registry's lazy-region
            // fallback scrolls directly to the logical key, then waits for that item to attach.
            when (registry.restore(route, FocusCoordinator.Bookmark("work-seasons", seasonId),
                isCurrent = { isCurrentRequest() })) {
                FocusRestoreResult.Restored, FocusRestoreResult.Aborted -> return@launch
                else -> Unit
            }
            repeat(48) {
                if (!isCurrentRequest()) return@launch
                if (requestSeasonFocus()) return@launch
                withFrameNanos { }
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
    if (item.episodes.isNotEmpty()) {
        EpisodeGroupGlass(state, layout.gutter, episodeRowStart,
            episodeRows,
            Modifier.matchParentSize())
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides RailViewportBringIntoViewSpec) {
    LazyColumn(state = state, modifier = Modifier.fillMaxSize().testTag("tv-page-detail"), contentPadding = PaddingValues(bottom = 45.dp)) {
        item(key = "hero") {
            Column(Modifier.fillMaxWidth().padding(start = layout.gutter, end = layout.gutter, top = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassAction("← 返回", Modifier.width(104.dp).height(40.dp).testTag("detail-back"),
                    icon = CinemaSymbol.Back, detailStyle = true, capsule = true) { model.back() }
                Text(item.title, color = TvColors.Text, fontSize = 38.sp, lineHeight = 44.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(.82f).testTag("detail-title"))
                val ratingViews = remember(item.presentationKey, item.ratings, item.rating, item.ratingSource,
                    model.primaryRatingSource) { item.ratingViews(primarySource = model.primaryRatingSource) }
                Row(Modifier.fillMaxWidth(.82f), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(TvSpace.xs)) {
                    Text(item.metadataLine(includeRating = ratingViews.isEmpty()).ifBlank {
                        if (item.isTv) "剧集" else "电影"
                    }, color = TvColors.Accent, fontSize = 15.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (ratingViews.isNotEmpty()) RatingStrip(ratingViews, style = TvType.caption)
                }
                Text(item.description.ifBlank { "暂无作品简介" }, color = TvColors.Text.copy(alpha = .9f),
                    fontSize = 14.sp, maxLines = if (synopsisExpanded) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(.74f).testTag("detail-synopsis"),
                    onTextLayout = { synopsisOverflows = it.hasVisualOverflow })
                if (synopsisExpanded || synopsisOverflows) {
                    GlassAction(if (synopsisExpanded) "收起简介" else "展开简介",
                        Modifier.width(112.dp).height(34.dp).testTag("detail-synopsis-toggle")) {
                        synopsisExpanded = !synopsisExpanded
                    }
                }
                if (model.detailLoading) Text("正在匹配片源与剧集…", color = TvColors.Secondary, fontSize = 13.sp)
                // The scroll viewport extends into the gutter so focused outlines can
                // scale beyond the first and last action without being clipped.
                CompositionLocalProvider(LocalBringIntoViewSpec provides itemBringIntoViewSpec) {
                Row(Modifier.fillMaxWidth().layout { measurable, constraints ->
                    val inset = 8.dp.roundToPx()
                    val child = measurable.measure(constraints.offset(horizontal = inset * 2))
                    layout(constraints.maxWidth, child.height) { child.placeRelative(-inset, 0) }
                }.horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 4.dp).focusRestorer(primary).focusGroup(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val playLabel = when {
                        item.episodes.isEmpty() && model.detailLoading -> "停止读取详情"
                        item.episodes.isEmpty() && model.detailError.isNotBlank() -> "重试读取详情"
                        item.episodes.isEmpty() -> "更多播放操作"
                        resumeProgress?.completed == true -> "▶ 重新播放"
                        item.positionMs > 0 -> "▶ 继续播放"
                        else -> "▶ 立即播放"
                    }
                    GlassAction(playLabel,
                        Modifier.focusRequester(entry).focusRequester(primary).width(150.dp).height(48.dp)
                            .testTag("detail-play")
                            .onPreviewKeyEvent { event ->
                                if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown && item.episodes.isNotEmpty()) {
                                    focusEpisode(0)
                                    true
                                } else false
                            },
                        prominent = true, detailStyle = true, icon = CinemaSymbol.Play,
                        onFocus = { model.focusCoordinator.remember(model.focusRoute, "actions", "play") }) {
                        when {
                            item.episodes.isNotEmpty() -> model.playEpisode(resumeIndex,
                                if (resumeProgress?.completed == true) EpisodePlaybackAction.RESTART else EpisodePlaybackAction.RESUME)
                            model.detailLoading -> model.cancelDetailLoad()
                            model.detailError.isNotBlank() -> model.retryDetail()
                            else -> {
                                sourceReturnToPrimary = true
                                moreOpenForSource = true
                                moreOpen = true
                                model.findAlternatives()
                            }
                        }
                    }
                    if (resumeProgress != null && !resumeProgress.completed && resumeProgress.positionMs > 0) {
                        GlassAction("从头播放", Modifier.width(104.dp).height(48.dp), detailStyle = true) {
                            model.playEpisode(resumeIndex, EpisodePlaybackAction.RESTART)
                        }
                    }
                    GlassAction("换源", Modifier.focusRequester(sourceFocus).width(104.dp).height(48.dp), detailStyle = true,
                        leading = { SourceSwitchIcon(it) },
                        onFocus = { model.focusCoordinator.remember(model.focusRoute, "actions", "source") }) {
                        sourceReturnToPrimary = false
                        moreOpenForSource = true
                        moreOpen = true
                        model.findAlternatives()
                    }
                    if (model.workNavigation?.visible == true) {
                        GlassAction("季与片源", Modifier.width(104.dp).height(48.dp)
                            .focusRequester(workNavigationFocus).testTag("detail-work-navigation"), detailStyle = true,
                            onFocus = { model.focusCoordinator.remember(model.focusRoute, "actions", "work-navigation") },
                            onClick = { openWorkNavigation() })
                    }
                    GlassAction(if (model.repo.isFavorite(item)) "已收藏 ✓" else "收藏",
                        Modifier.width(112.dp).height(48.dp), icon = CinemaSymbol.Bookmark,
                        iconSelected = model.repo.isFavorite(item), detailStyle = true) { model.toggleFavorite() }
                    GlassAction("更多", Modifier.focusRequester(moreFocus).width(104.dp).height(48.dp)
                        .testTag("detail-more"), detailStyle = true, icon = CinemaSymbol.More, onFocus = {
                            model.focusCoordinator.remember(model.focusRoute, "actions", "more")
                        }) { moreOpenForSource = false; moreOpen = true }
                }
                }
                if (item.episodes.isNotEmpty()) {
                    val availability = model.playbackAvailability
                    val matchesResume = availability.episodeIndex == resumeIndex
                    Row(Modifier.fillMaxWidth().padding(top = 1.dp, bottom = 2.dp)
                        .testTag("detail-preflight-status"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            if (matchesResume && availability.label.isNotBlank())
                                "${availability.sourceName.ifBlank { item.source?.name.orEmpty() }} · ${availability.label}"
                            else "当前集可直接播放；检测只提供地址响应提示",
                            Modifier.weight(1f), color = TvColors.Secondary, fontSize = 12.sp,
                            maxLines = 2, overflow = TextOverflow.Ellipsis
                        )
                        GlassAction(
                            if (matchesResume && availability.isChecking) "取消检测" else "检测当前集",
                            Modifier.width(106.dp).height(35.dp).focusRequester(preflightFocus)
                                .testTag("detail-preflight-toggle"),
                            detailStyle = true,
                            onFocus = { model.focusCoordinator.remember(model.focusRoute, "actions", "preflight") }
                        ) {
                            if (matchesResume && availability.isChecking) model.cancelPlaybackPreflight()
                            else model.preflightEpisode(resumeIndex, userInitiated = true)
                        }
                    }
                }
                if (item.positionMs > 0) Text(
                    if (item.isTv) "上次观看至第 ${item.lastEpisode + 1} 集 · ${formatPlaybackPosition(item.positionMs)}"
                    else "上次观看 · ${formatPlaybackPosition(item.positionMs)}",
                    color = TvColors.Secondary, fontSize = 13.sp)
                if (model.detailError.isNotBlank()) Text(model.detailError, color = TvColors.Accent,
                    fontSize = 14.sp, modifier = Modifier.testTag("detail-error"))
                if (model.resumeCheckpointNotice.isNotBlank()) Text(model.resumeCheckpointNotice,
                    color = TvColors.Secondary, fontSize = 14.sp,
                    modifier = Modifier.fillMaxWidth(.74f).testTag("detail-resume-checkpoint-notice"))
            }
        }
        fun episodeName(index: Int): String =
            item.episodeNames.getOrNull(index)?.takeIf(String::isNotBlank)
                ?: if (item.episodes.size == 1) "播放" else "第 ${index + 1} 集"
        fun episodeStatus(index: Int): String? {
            val progress = model.episodeProgress(index)
            val position = progress?.positionMs?.takeIf { it > 0L }
            val time = position?.let {
                if (it < 60_000L) "${(it / 1_000L).coerceAtLeast(1L)}秒" else "${it / 60_000L}分"
            }
            return when {
                progress?.completed == true -> "已看完"
                position != null && index == item.lastEpisode -> "当前集 · ${time.orEmpty()}"
                position != null -> "已观看 · ${time.orEmpty()}"
                else -> null
            }
        }
        item(key = "episode-heading") {
            val title = if (item.episodes.size > 1)
                "${item.seasonNumber?.let { "第 $it 季 · " }.orEmpty()}剧集 · ${item.episodes.size} 集" else "播放列表"
            if (groupedEpisodes) {
                val preview = previewEpisode.coerceIn(0, item.episodes.lastIndex)
                Box(Modifier.padding(horizontal = layout.gutter)) {
                    DetailEpisodePanelHeader(grid, displayedPage, groupFocus, title,
                        episodeName(preview), episodeStatus(preview),
                        onPageFocus = { page ->
                            if (episodePage != page) {
                                episodePage = page
                                previewEpisode = grid.start(page)
                            }
                        },
                        onEnterPage = { focusEpisode(grid.start(it)) },
                        onCurrent = { focusEpisode(resumeIndex) },
                        onLast = { focusEpisode(item.episodes.lastIndex) })
                }
            } else Text(title, color = TvColors.Text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = layout.gutter + 16.dp, top = 22.dp, bottom = 8.dp))
        }
        if (item.episodes.isEmpty()) item(key = "episodes-empty") {
            if (model.detailLoading) {
                TvLoadingState("正在获取播放列表…",
                    Modifier.padding(horizontal = layout.gutter, vertical = 16.dp))
            } else {
                TvEmptyState(
                    title = "当前片源没有可播放地址",
                    detail = model.detailError.ifBlank { "可在更多操作中重试或核对其他片源" },
                    modifier = Modifier.padding(horizontal = layout.gutter, vertical = 12.dp),
                    action = { TvChip("更多操作") { moreOpen = true } },
                )
            }
        }
        items(episodeRows, key = { "episode-row:$displayedPage:$it" }) { row ->
            TvChoiceGridRow(grid.columns,
                (grid.endExclusive(displayedPage) - grid.start(displayedPage) - row * grid.columns)
                    .coerceIn(0, grid.columns),
                Modifier.padding(horizontal = layout.gutter + 16.dp, vertical = if (groupedEpisodes) 2.dp else 4.dp)) { col, slot ->
                val index = grid.start(displayedPage) + row * grid.columns + col
                val target = rememberFocusTarget(model, "episodes", index.toString())
                val progress = model.episodeProgress(index)
                val status = episodeStatus(index)
                val label = if (groupedEpisodes) "${index + 1}"
                    else listOfNotNull(episodeName(index), status).joinToString(" · ")
                val keyHandler = Modifier.onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) false
                    else when (event.key) {
                        Key.DirectionLeft -> if (groupedEpisodes && col == 0) {
                            focusEpisodeGroup(); true
                        } else false
                        Key.DirectionUp -> if (index == 0) {
                            val route = model.focusRoute
                            val request = ++episodeFocusEpoch
                            if (!registry.request(route, "actions", "play")) scope.launch {
                                state.scrollToItem(0)
                                repeat(48) {
                                    if (request != episodeFocusEpoch || model.focusRoute != route) return@launch
                                    if (registry.request(route, "actions", "play")) return@launch
                                    withFrameNanos { }
                                }
                            }
                            true
                        } else episodeVerticalTarget(grid, index, -1)?.let {
                            focusEpisode(it); true
                        } ?: false
                        Key.DirectionDown -> episodeVerticalTarget(grid, index, 1)?.let {
                            focusEpisode(it); true
                        } ?: false
                        else -> false
                    }
                }
                Box(slot, contentAlignment = Alignment.Center) {
                GlassAction(label, Modifier.fillMaxWidth().height(if (groupedEpisodes) KitSize.Choice else 43.dp).focusRequester(target)
                    .testTag(if (index == 0) "detail-episode-first" else "detail-episode:$index")
                    .semantics {
                        if (groupedEpisodes) contentDescription = episodeName(index)
                        if (status != null) stateDescription = status
                    }
                    .then(keyHandler),
                    protectLabel = !groupedEpisodes, groupCell = true,
                    selected = progress?.positionMs?.let { it > 0L && index == item.lastEpisode } == true,
                    onFocus = {
                        previewEpisode = index
                        model.focusCoordinator.remember(model.focusRoute, "episodes", index.toString(), index)
                    }) { model.playEpisode(index) }
                if (groupedEpisodes && status != null) {
                    val mark = when {
                        progress?.completed == true -> "✓"
                        index == item.lastEpisode && (progress?.positionMs ?: 0L) > 0L -> "•"
                        else -> "◦"
                    }
                    Text(mark, Modifier.align(Alignment.TopEnd).padding(end = 4.dp)
                        .clearAndSetSemantics { }, color = TvColors.Secondary, fontSize = 11.sp)
                    progress?.fraction?.takeIf { it > 0f }?.let { fraction ->
                        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 9.dp, vertical = 3.dp)) {
                            Box(Modifier.fillMaxWidth(fraction).height(2.dp).background(TvColors.Accent.copy(alpha = .75f)))
                        }
                    }
                }
                }
            }
        }
        if (model.workNavigation?.visible == true) item(key = "work-navigation") {
            Box(Modifier.padding(horizontal = layout.gutter, vertical = 16.dp)) {
                WorkNavigationPanel(model, tv = true)
            }
        }
    }
    }
    }
    if (moreOpen) {
        val options = sourceOptionLabels(model.alternatives.distinctBy { MediaDomainMapper.versionId(it) })
        val sourceSummary = listOfNotNull(
            item.source?.name?.takeIf(String::isNotBlank)?.let { "片源 · $it" },
            model.resolutionStatus.takeIf(String::isNotBlank)?.let { "状态 · $it" },
        ).joinToString("    ")
        TvDialogFrame(onDismissRequest = { moreOpen = false }, maxWidth = 620.dp) {
            // This dialog owns a separate Android window and its LazyColumn items attach after
            // the page's open-state effect. Request focus here, once the target exists, and stop
            // retrying as soon as Compose accepts it so list updates cannot steal user focus.
            var initialFocusCompleted by remember { mutableStateOf(false) }
            var showSourceResults by remember { mutableStateOf(moreOpenForSource) }
            LaunchedEffect(moreOpenForSource) {
                if (!initialFocusCompleted) {
                    val target = if (moreOpenForSource) sourceSearchFocus else moreCloseFocus
                    if (awaitFocus(target) { moreOpen && !initialFocusCompleted }) {
                        initialFocusCompleted = true
                    }
                }
            }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 650.dp).testTag("detail-more-list"),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item(key = "more-title") {
                    if (moreOpenForSource) TvDialogHeading("换源", item.title)
                    else TvDialogHeading("更多操作 · ${item.title}")
                }
                item(key = "more-source-search") { GlassAction(
                    if (model.alternativesLoading) "停止查找片源" else "查找其他片源",
                    Modifier.focusRequester(sourceSearchFocus).fillMaxWidth().height(44.dp)
                        .testTag("detail-source-search")) {
                    showSourceResults = true
                    if (model.alternativesLoading) model.cancelAlternativeSearch() else model.findAlternatives()
                } }
                if (sourceSummary.isNotEmpty()) item(key = "more-facts") {
                    Text(sourceSummary, color = TvColors.Secondary, fontSize = 13.sp)
                }
                if (!moreOpenForSource) item(key = "more-close") { GlassAction("返回详情",
                    Modifier.fillMaxWidth().height(44.dp).focusRequester(moreCloseFocus)) {
                    moreOpen = false
                } }
                if (showSourceResults && model.alternativesLoading) item(key = "more-source-loading") {
                    TvLoadingState("正在查找并核对片源…")
                }
                if (showSourceResults && model.alternativesError.isNotBlank()) item(key = "more-source-error") {
                    Text(model.alternativesError, color = TvColors.Accent, fontSize = 14.sp)
                }
                if (showSourceResults && options.isNotEmpty()) item(key = "more-source-heading") {
                    Text("可切换来源", color = TvColors.Secondary, fontSize = 14.sp)
                }
                items(if (showSourceResults) options else emptyList(), key = { option -> "source:${MediaDomainMapper.versionId(option.first)}" }) { (candidate, label) ->
                    val versionId = MediaDomainMapper.versionId(candidate)
                    GlassAction(label, Modifier.fillMaxWidth().height(44.dp)) {
                        model.selectDetailSource(versionId)
                        moreOpen = false
                    }
                }
                if (moreOpenForSource) item(key = "source-close") { GlassAction("返回详情",
                    Modifier.fillMaxWidth().height(44.dp).focusRequester(moreCloseFocus)) { moreOpen = false } }
                if (!moreOpenForSource) item(key = "more-library-status") { GlassAction("片库状态",
                    Modifier.fillMaxWidth().height(44.dp)) {
                    pickerWasOpened = true
                    moreOpen = false
                    picker = true
                } }
                if (!moreOpenForSource) item(key = "more-association") { ManualWorkAssociationPanel(model, tv = true) }
                if (!moreOpenForSource) item(key = "more-attribution") {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        item.catalogAttribution.takeIf(String::isNotBlank)?.let {
                            Text("来源 · $it", color = TvColors.Secondary, fontSize = 13.sp)
                        }
                        model.selectedRecommendationReason.takeIf { it.startsWith("因为") || it.startsWith("来自") }?.let {
                            Text("推荐 · $it", color = TvColors.Secondary, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
    if (picker) {
        val cancel = remember { FocusRequester() }
        TvDialogFrame(onDismissRequest = { picker = false }, maxWidth = 480.dp, compact = true) {
            TvDialogHeading("加入片库", "选择这部作品的观看状态")
            LibraryStatus.entries.forEach { status ->
                GlassAction(status.title, Modifier.fillMaxWidth().height(40.dp),
                    selected = model.repo.libraryStatus(item) == status) {
                    model.setLibraryStatus(status); picker = false
                }
            }
            if (model.hasLibraryStatus(item)) {
                GlassAction("移除片库状态", Modifier.fillMaxWidth().height(40.dp), destructive = true) {
                    model.removeLibraryStatus()
                    picker = false
                }
            }
            GlassAction("取消", Modifier.focusRequester(cancel).fillMaxWidth().height(40.dp)) { picker = false }
            LaunchedEffect(Unit) { awaitFocus(cancel) { picker && model.page == Page.DETAIL } }
        }
    }

}
