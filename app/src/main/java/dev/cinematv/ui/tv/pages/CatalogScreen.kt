package dev.cinematv.ui.tv.pages

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cinematv.ui.typography.CinemaTvText as Text
import dev.cinematv.CinemaViewModel
import dev.cinematv.ConnectionCopy
import dev.cinematv.ui.tv.components.GlassAction
import dev.cinematv.ui.shared.*
import dev.cinematv.ui.tv.components.*
import dev.cinematv.ui.tv.design.*
import dev.cinematv.ui.tv.focus.*

@Composable
fun CatalogScreen(model: CinemaViewModel, series: Boolean) {
    val all = if (series) model.browseSeries else model.browseMovies
    val layout = LocalTvLayout.current
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var year by rememberSaveable { mutableStateOf<String?>(null) }
    var rated by rememberSaveable { mutableStateOf(false) }
    val filtered = remember(all, category, year, rated) { CatalogFilter(category, year, rated).apply(all) }
    val region = if (series) "series-grid" else "movie-grid"
    val saved = remember { model.focusCoordinator.scroll(model.focusRoute, region) }
    val grid = rememberLazyGridState(saved.index, saved.offset)
    val route = model.focusRoute
    DisposableEffect(grid) { onDispose { model.focusCoordinator.saveScroll(route, region, grid.firstVisibleItemIndex, grid.firstVisibleItemScrollOffset) } }
    RegisterLazyFocusGridRegion(model, region, grid, filtered.map { it.presentationKey })
    val entry = LocalContentFocus.current
    val nav = LocalNavigationFocus.current
    RestorePageFocus(model)
    val entryBookmark = remember(model.focusRoute) { model.focusCoordinator.last(model.focusRoute) }
    val navigationHasFocus by rememberUpdatedState(LocalNavigationHasFocus.current)
    val navigationOwner = LocalNavigationFocusOwner.current
    var initialFilterFocusDone by remember(model.focusRoute) { mutableStateOf(false) }
    LaunchedEffect(model.focusRoute, all.isEmpty()) {
        if (!initialFilterFocusDone && !navigationHasFocus && all.isNotEmpty() &&
            (entryBookmark == null || entryBookmark.region != region)) {
            val acquisition = navigationOwner?.contentAcquisition
            withFrameNanos { }; withFrameNanos { }
            if (model.focusRoute != route || (model.tvFocusTabSwitch && (navigationHasFocus ||
                navigationOwner?.hasFocus == true || navigationOwner?.contentAcquisition != acquisition))) return@LaunchedEffect
            runCatching { entry.requestFocus() }
            initialFilterFocusDone = true
        }
    }
    Column(Modifier.fillMaxSize().padding(top = layout.contentTop).testTag(if (series) "tv-page-series" else "tv-page-movies")) {
        Column(Modifier.padding(horizontal = layout.gutter)) {
            Text(if (series) "好故事，慢慢看。" else "为大屏而生。", color = TvColors.Text, fontSize = 34.sp)
            Spacer(Modifier.height(5.dp))
            Text(if (series) "剧集 · 找到下一部想追的故事" else "电影 · 发现值得留出时间的作品", color = TvColors.Secondary, fontSize = 14.sp)
        }
        LazyRow(contentPadding = PaddingValues(horizontal = layout.gutter, vertical = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            item { TvChip("全部", modifier = Modifier.focusRequester(entry).focusProperties { up = nav }.width(80.dp),
                selected = category == null && year == null && !rated) { category = null; year = null; rated = false } }
            items(all.map { it.category }.filter(String::isNotBlank).distinct().take(12)) { value ->
                TvChip(value, modifier = Modifier.widthIn(min = 80.dp, max = 160.dp), selected = category == value) {
                    category = if (category == value) null else value
                }
            }
            items(all.map { it.year }.filter(String::isNotBlank).distinct().sortedDescending().take(8)) { value ->
                TvChip(value, modifier = Modifier.width(80.dp), selected = year == value) { year = if (year == value) null else value }
            }
            item { TvChip("评分优先", modifier = Modifier.width(108.dp), selected = rated) { rated = !rated } }
        }
        LazyVerticalGrid(state = grid,
            columns = GridCells.Adaptive(if (series) layout.landscapeWidth else layout.posterWidth),
            modifier = Modifier.fillMaxSize().focusRestorer(),
            contentPadding = PaddingValues(start = layout.gutter, end = layout.gutter, top = 14.dp, bottom = 45.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(28.dp)) {
            if (filtered.isEmpty()) item(key = "catalog-empty", span = { GridItemSpan(maxLineSpan) }) {
                val state = model.connectionState
                val capabilities = model.sourceCapabilities
                val connectionAction = ConnectionCopy.action(state, capabilities)
                val browse = model.browseState(series)
                when {
                    // The paging state owns this page's request; the global busy flag would also
                    // fire for unrelated work and invent a loading state here.
                    all.isEmpty() && browse.loading -> TvLoadingState(
                        if (series) "正在载入剧集…" else "正在载入电影…",
                        Modifier.padding(vertical = 24.dp),
                    )
                    all.isEmpty() && browse.retryableFailure -> TvErrorState(
                        title = if (series) "剧集目录暂时无法载入" else "电影目录暂时无法载入",
                        detail = browse.notice.ifBlank { ConnectionCopy.summary(state, capabilities) },
                        onRetry = { model.refreshCatalog() },
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                    all.isEmpty() && connectionAction == dev.cinematv.ConnectionAction.WAIT -> TvLoadingState(
                        "正在连接影视服务…", Modifier.padding(vertical = 24.dp)
                    )
                    all.isEmpty() -> TvEmptyState(
                        title = when (connectionAction) {
                            dev.cinematv.ConnectionAction.SEARCH -> "还没有可浏览的作品"
                            dev.cinematv.ConnectionAction.OPEN_LIVE -> "直播订阅已就绪"
                            dev.cinematv.ConnectionAction.EDIT_SOURCES -> "先添加点播源"
                            dev.cinematv.ConnectionAction.EDIT_CONNECTION -> "检查影视服务连接"
                            dev.cinematv.ConnectionAction.WAIT -> "正在连接影视服务"
                        },
                        detail = ConnectionCopy.summary(state, capabilities),
                        modifier = Modifier.padding(vertical = 24.dp),
                        action = if (connectionAction == dev.cinematv.ConnectionAction.WAIT) null else {
                            {
                                GlassAction(connectionAction.label(),
                                    Modifier.focusRequester(entry).testTag("catalog-empty-primary"),
                                    prominent = true) { model.followConnectionAction(connectionAction) }
                            }
                        },
                    )
                    else -> TvEmptyState(
                        title = if (all.isEmpty()) "还没有可浏览的作品" else "没有符合筛选条件的作品",
                        detail = if (all.isEmpty()) ConnectionCopy.summary(model.connectionState, capabilities) +
                            if (connectionAction == dev.cinematv.ConnectionAction.SEARCH) " · 可搜索影片与剧集" else ""
                            else "调整筛选，或换个关键词再试",
                        modifier = Modifier.padding(vertical = 24.dp),
                        action = if (all.isNotEmpty()) {
                            { TvChip("清除筛选") { category = null; year = null; rated = false } }
                        } else null,
                    )
                }
            }
            itemsIndexed(filtered, key = { _, item -> item.presentationKey }) { index, item ->
                val target = rememberFocusTarget(model, region, item.presentationKey)
                FocusMediaCard(item, { model.onMediaFocus(item, region, index) }, { model.open(item) },
                    modifier = Modifier.focusRequester(target), portrait = !series)
            }
            // Paging belongs after the results. A fixed header would leave portrait
            // captions below the viewport even before the first row receives focus.
            item(key = "catalog-paging", span = { GridItemSpan(maxLineSpan) }) {
                CatalogPagingControls(model, series)
            }
        }
    }
}
