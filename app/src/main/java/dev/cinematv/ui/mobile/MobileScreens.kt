package dev.cinematv.ui.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import dev.cinematv.ui.typography.cinemaUiFontFamily
import dev.cinematv.ui.typography.withCinemaNoto
import dev.cinematv.ui.typography.CinemaText as Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.LiveTv
import dev.cinematv.ui.tv.design.GlassQuality
import dev.cinematv.ui.tv.design.LocalTvEffects
import dev.cinematv.ui.tv.components.LocalGlassStatus
import dev.cinematv.ui.tv.components.LocalProductionGlassScene
import dev.cinematv.ui.tv.components.ProductionGlassProvider
import dev.cinematv.ui.tv.components.recordProductionGlass
import dev.cinematv.ui.tv.components.rememberProductionGlassScene
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil3.compose.AsyncImage
import dev.cinematv.ui.icons.CinemaIcon
import dev.cinematv.ui.icons.CinemaSymbol
import dev.cinematv.CinemaViewModel
import dev.cinematv.ConnectionAction
import dev.cinematv.ConnectionCopy
import dev.cinematv.Page
import dev.cinematv.data.LibraryStatus
import dev.cinematv.data.ChannelIdentity
import dev.cinematv.data.EpisodePlaybackAction
import dev.cinematv.data.MediaItem
import dev.cinematv.data.MediaDomainMapper
import dev.cinematv.data.MediaUrlPolicy
import dev.cinematv.data.SearchFilters
import dev.cinematv.data.SearchRatingMode
import dev.cinematv.data.ratingMode
import dev.cinematv.data.withRatingMode
import dev.cinematv.ui.shared.metadataLine
import dev.cinematv.ui.shared.doubanRankLabel
import dev.cinematv.ui.shared.cardMetadataLine
import dev.cinematv.ui.shared.ratingViews
import dev.cinematv.ui.shared.RatingStrip
import dev.cinematv.ui.shared.presentationKey
import dev.cinematv.ui.tv.design.TvType
import dev.cinematv.ui.shared.sourceOptionLabels
import dev.cinematv.ui.shared.ManualWorkAssociationPanel
import dev.cinematv.ui.shared.WorkNavigationPanel
import dev.cinematv.ui.shared.TmdbLogo
import dev.cinematv.ui.shared.CinemaBrandStartup
import dev.cinematv.ui.shared.NativeSettingsSection
import dev.cinematv.ui.shared.openSettingsTask
import dev.cinematv.domain.navigation.SettingsDestination
import dev.cinematv.domain.navigation.SettingsTarget
import dev.cinematv.domain.navigation.SettingsReturnAnchor
import dev.cinematv.playback.SmartPlaybackPreference
import androidx.compose.ui.platform.LocalUriHandler
import dev.cinematv.ui.CinemaBackdrop
import dev.cinematv.ui.Ink
import dev.cinematv.ui.Ivory
import dev.cinematv.ui.Muted
import dev.cinematv.ui.Accent
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private val surface = Color(0xFF191B21)
private val stroke = Color(0xFF424650)

/** Mobile rating/rank chips toggle back to "all" when the same exclusive filter is activated again. */
internal fun toggleMobileRatingMode(current: SearchRatingMode, target: SearchRatingMode): SearchRatingMode =
    if (current == target) SearchRatingMode.Any else target

@Composable
fun MobileRootApp(model: CinemaViewModel) {
    val page = model.page
    ProductionGlassProvider(model.glassQuality, model.reducedMotion) {
    MaterialTheme(typography = MaterialTheme.typography.withCinemaNoto(cinemaUiFontFamily()), colorScheme = darkColorScheme(
        background = Ink, surface = surface, primary = Ivory, onPrimary = Ink,
        onBackground = Ivory, onSurface = Ivory, secondary = Accent
    )) {
        Scaffold(
            modifier = Modifier.fillMaxSize().systemBarsPadding(),
            containerColor = Ink,
            topBar = {
                if (page != Page.PLAYER && page != Page.DETAIL) Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        CinemaBrandStartup(Modifier.width(140.dp).height(34.dp))
                    }
                    IconButton(onClick = { model.openSettingsTask(SettingsTarget.SERVER_CONNECTION) }, modifier = Modifier.semantics { contentDescription = "打开设置" }) {
                        CinemaIcon(CinemaSymbol.Settings, selected = page == Page.SETTINGS)
                    }
                }
            },
            bottomBar = {
                if (page != Page.DETAIL && page != Page.PLAYER) {
                    NavigationBar(containerColor = surface) {
                        listOf(
                            "精选" to Page.HOME,
                            "浏览" to Page.MOVIES,
                            "搜索" to Page.SEARCH,
                            "直播" to Page.LIVE,
                            "片库" to Page.LIBRARY
                        ).forEach { (label, destination) ->
                            NavigationBarItem(
                                modifier = Modifier.semantics { contentDescription = "打开" + label },
                                selected = page == destination || (destination == Page.MOVIES && page in listOf(Page.SERIES, Page.EXPLORE)),
                                onClick = { model.navigate(destination) },
                                icon = {
                                    val approved = when (destination) {
                                        Page.HOME -> CinemaSymbol.Home
                                        Page.SEARCH -> CinemaSymbol.Search
                                        Page.LIBRARY -> CinemaSymbol.Library
                                        else -> null
                                    }
                                    if (approved != null) CinemaIcon(approved, Modifier.size(24.dp), selected = page == destination)
                                    else Icon(if (destination == Page.LIVE) Icons.Outlined.LiveTv else Icons.Outlined.Movie,
                                        contentDescription = null, modifier = Modifier.size(22.dp))
                                },
                                label = { Text(label, fontSize = 10.sp, maxLines = 1) },
                                alwaysShowLabel = true
                            )
                        }
                    }
                }
            }
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                when (page) {
                    Page.HOME -> MobileHome(model)
                    Page.EXPLORE -> MobileCatalog(model, null)
                    Page.MOVIES -> MobileCatalog(model, false)
                    Page.SERIES -> MobileCatalog(model, true)
                    Page.SEARCH -> MobileSearch(model)
                    Page.DETAIL -> MobileDetail(model)
                    Page.PLAYER -> MobilePlayerPage(model)
                    Page.LIVE -> MobileLive(model)
                    Page.LIBRARY -> MobileLibrary(model)
                    Page.SETTINGS -> MobileSettings(model)
                }
                if (model.message.isNotBlank() && page != Page.PLAYER) {
                    Surface(
                        color = Color(0xFF303039),
                        shape = RoundedCornerShape(15.dp),
                        modifier = Modifier.align(Alignment.BottomCenter)
                            .padding(14.dp)
                    ) {
                        Text(model.message, Modifier.padding(13.dp), fontSize = 13.sp)
                    }
                    LaunchedEffect(model.message) {
                        kotlinx.coroutines.delay(5000)
                        model.dismissMessage()
                    }
                }
            }
        }
    }
}
}

@Composable
private fun MobileHeading(title: String, subtitle: String? = null) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp)) {
        Text(title, color = Ivory, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        if (!subtitle.isNullOrBlank()) Text(subtitle, color = Muted, fontSize = 13.sp)
    }
}

@Composable
private fun MobileMediaCard(item: MediaItem, model: CinemaViewModel, modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null) {
    val posterUrl = remember(item.poster) { MediaUrlPolicy.artworkUrl(item.poster) }
    Column(modifier.clickable { onClick?.invoke() ?: model.open(item) }, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(.72f).clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF343945))
        ) {
            if (posterUrl.isNotBlank()) AsyncImage(
                model = posterUrl, contentDescription = item.title,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
            ) else Text(item.title, Modifier.align(Alignment.Center).padding(12.dp),
                color = Ivory, fontSize = 15.sp, maxLines = 3)
            item.doubanRankLabel()?.let { rank ->
                Text(rank, color = Ivory, fontSize = 11.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.align(Alignment.TopStart).padding(7.dp)
                        .background(Ink.copy(alpha = .8f), RoundedCornerShape(5.dp))
                        .padding(horizontal = 7.dp, vertical = 4.dp))
            }
        }
        Text(item.title, color = Ivory, fontSize = 14.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        Text(item.cardMetadataLine().ifBlank { listOf(item.year, item.category).filter(String::isNotBlank).joinToString(" · ") },
            color = Muted, fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
private fun MobileRail(title: String, items: List<MediaItem>, model: CinemaViewModel) {
    if (items.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, color = Ivory, fontWeight = FontWeight.SemiBold,
            fontSize = 20.sp, modifier = Modifier.padding(horizontal = 20.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(13.dp)
        ) {
            items(items, key = { it.id + (it.source?.url ?: "") }) { item ->
                MobileMediaCard(item, model, Modifier.width(127.dp))
            }
        }
    }
}

@Composable
private fun MobileHome(model: CinemaViewModel) {
    val hero = model.featured.firstOrNull()
    val emptyAction = ConnectionCopy.action(model.connectionState, model.sourceCapabilities)
    LazyColumn(verticalArrangement = Arrangement.spacedBy(22.dp),
        contentPadding = PaddingValues(bottom = 26.dp)) {
        item {
            val heroScene = rememberProductionGlassScene()
            CompositionLocalProvider(LocalProductionGlassScene provides heroScene) {
                Box(Modifier.fillMaxWidth().height(390.dp)) {
                    // Record the real scene only. Labels and glass consumers are drawn afterward.
                    CinemaBackdrop(hero, Modifier.recordProductionGlass(heroScene))
                    Column(
                        Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (hero != null) {
                            Text("CINEMA TV", color = Accent, fontWeight = FontWeight.Bold,
                                letterSpacing = 3.sp, fontSize = 12.sp)
                            Text(hero.title, color = Ivory,
                                fontSize = 35.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                            Text(listOf(hero.year, hero.category).filter(String::isNotBlank)
                                .joinToString(" · "), color = Muted)
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                MobileGlassButton(onClick = { model.open(hero) }) { Text("查看影片") }
                                MobileGlassOutlinedButton(onClick = { model.navigate(Page.SEARCH) }) {
                                    Text("搜索")
                                }
                            }
                        } else {
                            Text("CINEMA TV", color = Accent, fontWeight = FontWeight.Bold,
                                letterSpacing = 3.sp, fontSize = 12.sp)
                            Text("开始使用 CinemaTV", color = Ivory,
                                fontSize = 30.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                            Text(ConnectionCopy.summary(model.connectionState, model.sourceCapabilities),
                                color = Muted, modifier = Modifier.testTag("mobile-home-connection-state"))
                            when (emptyAction) {
                                ConnectionAction.EDIT_CONNECTION -> MobileGlassButton(
                                    onClick = { model.openSettingsTask(SettingsTarget.SERVER_CONNECTION) }
                                ) { Text("连接影视服务") }
                                ConnectionAction.EDIT_SOURCES -> MobileGlassButton(
                                    onClick = { model.openSettingsTask(SettingsTarget.VOD_SOURCES) }
                                ) { Text("添加点播源") }
                                ConnectionAction.SEARCH -> MobileGlassButton(
                                    onClick = { model.navigate(Page.SEARCH) }
                                ) { Text("开始找片") }
                                ConnectionAction.OPEN_LIVE -> MobileGlassOutlinedButton(
                                    onClick = { model.navigate(Page.LIVE) }
                                ) { Text("打开直播") }
                                ConnectionAction.WAIT -> Text("正在连接，请稍候…", color = Muted)
                            }
                        }
                    }
                }
            }
        }
        item { MobileRail("继续观看", model.history(), model) }
        item { MobileRail("精选电影", model.featured, model) }
        item { MobileRail("热门剧集", model.tvShows, model) }
        if (model.catalogAttribution.isNotBlank()) item {
            Text(model.catalogAttribution, color = Muted, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 20.dp))
        }
        item {
            TextButton(onClick = { model.navigate(Page.EXPLORE) },
                modifier = Modifier.padding(start = 16.dp)) {
                Text("探索更多影片")
            }
        }
    }
}

@Composable
private fun MobileCatalog(model: CinemaViewModel, tvOnly: Boolean?) {
    val contents = when (tvOnly) {
        true -> model.browseSeries
        false -> model.browseMovies
        null -> (model.browseMovies + model.browseSeries).distinctBy { it.title + it.year }
    }
    Column(Modifier.fillMaxSize()) {
        MobileHeading(when (tvOnly) {
            true -> "剧集"
            false -> "电影"
            null -> "探索"
        }, "点击封面查看详情")
        Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(onClick = { model.navigate(Page.MOVIES) }) { Text("电影") }
            TextButton(onClick = { model.navigate(Page.SERIES) }) { Text("剧集") }
            TextButton(onClick = { model.navigate(Page.EXPLORE) }) { Text("发现") }
        }
        listOf(false, true).filter { tvOnly == null || it == tvOnly }.forEach { series ->
            val paging = model.browseState(series)
            if (paging.description().isNotBlank()) Column(Modifier.padding(horizontal = 16.dp)) {
                Text("${if (series) "剧集" else "电影"}：${paging.description()}", color = Muted, fontSize = 11.sp)
                Row {
                    if (paging.nextOffset != null) TextButton(enabled = !paging.loading, onClick = { model.loadMoreCatalog(series) }) { Text(if (paging.loading) "加载中…" else "加载更多") }
                    TextButton(enabled = !paging.loading, onClick = { model.refreshCatalog() }) { Text("刷新目录") }
                }
            }
        }
        if (contents.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("暂无推荐内容，请检查服务器连接", color = Muted)
            }
        } else LazyVerticalGrid(
            columns = GridCells.Adaptive(142.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 25.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            horizontalArrangement = Arrangement.spacedBy(13.dp)
        ) {
            items(contents, key = { it.id + it.title }) { item ->
                MobileMediaCard(item, model)
            }
        }
    }
}

@Composable
private fun MobileSearch(model: CinemaViewModel) {
    val filters = model.searchFilters
    val ratingMode = filters.ratingMode
    Column(Modifier.fillMaxSize()) {
        MobileHeading("搜索影视", "本地片库、元数据目录与 LibreTV 片源")
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = model.query, onValueChange = { model.query = it },
                label = { Text("片名、别名或演员") },
                modifier = Modifier.weight(1f),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { model.search() })
            )
            MobileGlassButton(onClick = { model.search() }) { Text("搜索") }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { FilterChip(selected = filters.isTv != null,
                onClick = { model.updateSearchFilters(filters.copy(isTv = when (filters.isTv) { null -> false; false -> true; true -> null })) },
                label = { Text(when (filters.isTv) { true -> "剧集"; false -> "电影"; null -> "全部类型" }) }) }
            item { FilterChip(selected = filters.year != null, onClick = model::cycleSearchYear,
                label = { Text(filters.year ?: "全部年份") }) }
            item { FilterChip(selected = ratingMode == SearchRatingMode.TmdbAtLeast8,
                onClick = { model.updateSearchFilters(filters.withRatingMode(
                    toggleMobileRatingMode(ratingMode, SearchRatingMode.TmdbAtLeast8))) },
                label = { Text("TMDB ≥ 8") }) }
            item { FilterChip(selected = ratingMode == SearchRatingMode.DoubanAtLeast8,
                onClick = { model.updateSearchFilters(filters.withRatingMode(
                    toggleMobileRatingMode(ratingMode, SearchRatingMode.DoubanAtLeast8))) },
                label = { Text("豆瓣 ≥ 8") }) }
            item { FilterChip(selected = ratingMode == SearchRatingMode.DoubanTop250,
                onClick = { model.updateSearchFilters(filters.withRatingMode(
                    toggleMobileRatingMode(ratingMode, SearchRatingMode.DoubanTop250))) },
                label = { Text("豆瓣 TOP250") }) }
            item { TextButton(onClick = { model.updateSearchFilters(SearchFilters()) }) { Text("重置") } }
        }
        if (model.searchFilters.ratingSource == "Douban") LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(dev.cinematv.data.doubanchart.DoubanPublicCatalog.uiTags, key = { it }) { tag ->
                val selected = model.searchFilters.doubanTag == tag
                FilterChip(selected = selected, onClick = { model.selectDoubanTag(if (selected) null else tag) },
                    label = { Text(tag) })
            }
        }
        if (model.searchFilters.ratingSource == "Douban") Text("豆瓣榜单与评分来自公开页面，个人使用；登录后可读取个人片单。", color = Muted,
            fontSize = 11.sp, modifier = Modifier.padding(horizontal = 20.dp))
        if (model.catalogStatus.isNotBlank()) Text(model.catalogStatus, color = Muted,
            fontSize = 11.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        if (model.searchAttribution.isNotBlank()) Text(model.searchAttribution, color = Muted,
            fontSize = 10.sp, modifier = Modifier.padding(horizontal = 20.dp))
        if (model.searchHistory.isNotEmpty()) {
            Text("最近搜索", color = Muted, fontSize = 13.sp,
                modifier = Modifier.padding(start = 20.dp, top = 12.dp))
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                items(model.searchHistory, key = { it }) { text ->
                    TextButton(onClick = { model.query = text; model.search() }) {
                        Text(text, maxLines = 1)
                    }
                }
            }
        }
        if (model.searchStage.isNotBlank()) Text(model.searchStage, color = Muted, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 20.dp))
        if (model.busy || model.chartLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(
            if (model.busy || model.chartLoading) "正在逐源搜索 · 已找到 " + model.searchHits.size + " 部"
            else "搜索结果 · " + model.searchHits.size,
            Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            color = Muted, fontSize = 13.sp
        )
        if (!model.searchFilters.doubanTopOnly && (model.canLoadSearchCatalog || model.searchCatalogLoading)) TextButton(
            enabled = !model.searchCatalogLoading, onClick = { model.loadMoreSearchCatalog() }, modifier = Modifier.padding(horizontal = 16.dp)) {
            Text(if (model.searchCatalogLoading) "加载目录中…" else "加载更多目录")
        }
        if (model.searchHits.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(if (model.busy || model.chartLoading) "正在获取结果..." else "请输入关键词搜索",
                    color = Muted)
            }
        } else LazyVerticalGrid(
            columns = GridCells.Adaptive(142.dp),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Display-group keys mirror the TV grid, so the same work is one row on both
            // surfaces and a streaming merge does not change a row's identity.
            items(model.searchHits, key = { it.displayKey }) { hit ->
                // Display the presentation copy: a neutral search may hide a Douban badge there.
                // The click still opens the authoritative group record by key.
                MobileMediaCard(hit.presentation, model, onClick = { model.openSearchGroup(hit.displayKey) })
            }
        }
    }
}

@Composable
private fun MobileDetail(model: CinemaViewModel) {
    val libraryVersion = model.libraryVersion
    val item = model.selected
    if (item == null) {
        Box(Modifier.fillMaxSize().padding(24.dp).testTag("mobile-detail-empty"), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("作品信息未加载", fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                Text("返回列表并重新选择一部作品", color = Muted, fontSize = 14.sp)
                MobileGlassOutlinedButton(onClick = { model.back() },
                    modifier = Modifier.testTag("mobile-detail-empty-back")) {
                    MobileIconLabel(CinemaSymbol.Back, "← 返回")
                }
            }
        }
        return
    }
    val resumeEpisode = item.lastEpisode.coerceIn(0, (item.episodes.size - 1).coerceAtLeast(0))
    val resumeProgress = model.episodeProgress(resumeEpisode)
    LaunchedEffect(item.presentationKey, MediaDomainMapper.versionId(item), model.detailLoading,
        item.episodes.size, resumeEpisode, model.playbackPreflightEnabled) {
        if (!model.detailLoading && item.episodes.isNotEmpty() && model.playbackPreflightEnabled) {
            model.preflightEpisode(resumeEpisode)
        } else {
            model.cancelPlaybackPreflight()
        }
    }
    DisposableEffect(model, item.presentationKey) {
        onDispose { model.cancelPlaybackPreflight() }
    }
    val availability = model.playbackAvailability
    val availabilityMatchesResume = availability.episodeIndex == resumeEpisode
    val playLabel = when {
        resumeProgress?.completed == true -> "重新播放"
        (resumeProgress?.positionMs ?: 0L) > 0L -> "继续播放"
        else -> "播放"
    }
    var showAlternates by remember(item.id) { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "detail-header") {
        Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(240.dp)) {
            CinemaBackdrop(item)
            TextButton(
                onClick = { model.back() },
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
            ) { MobileIconLabel(CinemaSymbol.Back, "← 返回") }
        }
        Column(Modifier.padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(item.title, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            val detailRatings = remember(item.presentationKey, item.ratings, item.rating, item.ratingSource) {
                item.ratingViews(primarySource = model.primaryRatingSource)
            }
            if (detailRatings.isEmpty()) {
                Text(item.metadataLine(), color = Muted)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(item.metadataLine(includeRating = false).ifBlank { if (item.isTv) "剧集" else "电影" },
                        color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false))
                    RatingStrip(detailRatings, style = TvType.meta)
                }
            }
            Text(item.description.ifBlank { if (model.busy) "正在加载详情..." else "暂无简介" },
                color = Ivory.copy(alpha = .86f), fontSize = 14.sp, lineHeight = 22.sp)
            if (model.resolutionStatus.isNotBlank()) Text(model.resolutionStatus, color = Muted, fontSize = 12.sp)
            if (item.catalogAttribution.isNotBlank()) Text(item.catalogAttribution, color = Muted, fontSize = 11.sp)
            if (model.selectedRecommendationReason.startsWith("因为") || model.selectedRecommendationReason.startsWith("来自"))
                Text(model.selectedRecommendationReason, color = Accent, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                MobileGlassButton(onClick = { model.playEpisode(resumeEpisode) },
                    modifier = Modifier.testTag("mobile-play-primary")) {
                    MobileIconLabel(CinemaSymbol.Play, playLabel)
                }
                MobileGlassOutlinedButton(onClick = { model.toggleFavorite() }) { MobileIconLabel(CinemaSymbol.Bookmark, if (model.repo.isFavorite(item)) "已收藏" else "收藏", selected = model.repo.isFavorite(item)) }
            }
            if (resumeProgress != null && resumeProgress.positionMs > 0L && !resumeProgress.completed) {
                TextButton(onClick = { model.playEpisode(resumeEpisode, EpisodePlaybackAction.RESTART) },
                    modifier = Modifier.testTag("mobile-play-restart")) { Text("从头播放") }
            }
            if (item.episodes.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().testTag("mobile-preflight-status"),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (availabilityMatchesResume && availability.label.isNotBlank())
                            "${availability.sourceName.ifBlank { item.source?.name.orEmpty() }} · ${availability.label}"
                        else "当前集可直接播放；检测只提供地址响应提示",
                        Modifier.weight(1f), color = Muted, fontSize = 12.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                    TextButton(
                        onClick = {
                            if (availabilityMatchesResume && availability.isChecking) model.cancelPlaybackPreflight()
                            else model.preflightEpisode(resumeEpisode, userInitiated = true)
                        },
                        modifier = Modifier.testTag("mobile-preflight-toggle")
                    ) {
                        Text(if (availabilityMatchesResume && availability.isChecking) "取消检测" else "检测当前集")
                    }
                }
            }
            MobileGlassOutlinedButton(onClick = {
                if (showAlternates) model.cancelAlternativeSearch() else model.findAlternatives()
                showAlternates = !showAlternates
            }) {
                Text(if (showAlternates) "收起来源" else "选择来源")
            }
            if (showAlternates) {
                if (model.alternativesLoading) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().testTag("mobile-alternatives-loading"))
                    Text("正在查找可确认的其他来源…", color = Muted, fontSize = 13.sp)
                }
                if (model.alternativesError.isNotBlank()) {
                    Text(model.alternativesError, color = Muted, fontSize = 13.sp,
                        modifier = Modifier.testTag("mobile-alternatives-status"))
                }
                // Version identity, not the provider URL, and a readable label per version.
                sourceOptionLabels(model.alternatives.distinctBy { MediaDomainMapper.versionId(it) })
                    .forEach { (alternate, label) ->
                        val versionId = MediaDomainMapper.versionId(alternate)
                        // Same bounded entry as TV: switching keeps every confirmed candidate.
                        TextButton(onClick = { model.selectDetailSource(versionId) }) { Text(label) }
                    }
                if (!model.alternativesLoading && model.alternativesError.isBlank() && model.alternatives.isEmpty()) {
                    Text("尚无其他来源", color = Muted, fontSize = 13.sp)
                }
            }
            WorkNavigationPanel(model, tv = false)
            ManualWorkAssociationPanel(model, tv = false)
            Text("加入片库", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(LibraryStatus.entries) { status ->
                    TextButton(onClick = { model.setLibraryStatus(status) }) {
                        Text(status.title)
                    }
                }
            }
            if (model.hasLibraryStatus(item)) TextButton(onClick = { model.removeLibraryStatus() }) {
                Text("移除片库状态（保留收藏和进度）")
            }
            Text("选集 · " + item.episodes.size, fontSize = 19.sp,
                fontWeight = FontWeight.SemiBold)
            if (item.episodes.isEmpty()) Text("当前没有可播放的剧集", color = Muted)
        }
        }
        }
        items(item.episodes.indices.chunked(4), key = { "episode-row:${it.first()}" }) { group ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                group.forEach { index ->
                    MobileGlassOutlinedButton(
                        modifier = Modifier.weight(1f).testTag("mobile-episode:$index"),
                        contentPadding = PaddingValues(horizontal = 3.dp, vertical = 8.dp),
                        onClick = { model.playEpisode(index) }
                    ) { Text(model.episodeLabel(index) + if (model.episodeProgress(index)?.completed == true) " · 重播" else "",
                        fontSize = 12.sp, maxLines = 2) }
                }
            }
        }
    }
}

@Composable
private fun MobileLibrary(model: CinemaViewModel) {
    val version = model.libraryVersion
    // Capture snapshot-derived values in the lazy content lambda. Reading the version
    // alone leaves a model-only lambda unchanged, so cleared history can stay on screen.
    val history = remember(model, version) { model.history() }
    val shelves = remember(model, version) {
        LibraryStatus.entries.associateWith { model.libraryByStatus(it) }
    }
    val quarantinedProgressCount = remember(model, version) { model.quarantinedProgressCount }
    var confirmClear by remember { mutableStateOf(false) }
    if (confirmClear) AlertDialog(onDismissRequest = { confirmClear = false },
        title = { Text("清空全部观看记录？") },
        text = { Text("将永久删除此设备全部观看记录和每集续播进度，无法撤销。收藏和片库状态会保留。") },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("取消") } },
        confirmButton = { TextButton(onClick = { confirmClear = false; model.clearWatchHistory() }) { Text("确认清空") } })
    LazyColumn(verticalArrangement = Arrangement.spacedBy(19.dp),
        contentPadding = PaddingValues(bottom = 35.dp)) {
        item { MobileHeading("我的片库", "最近观看与收藏") }
        if (quarantinedProgressCount > 0) item {
            Text("${quarantinedProgressCount} 条续播进度无法确认对应剧集，已保留但不会自动续播。", color = Muted,
                fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp))
        }
        if (history.isNotEmpty()) item {
            TextButton(onClick = { confirmClear = true }, modifier = Modifier.padding(horizontal = 16.dp)) { Text("清空全部观看记录") }
        }
        item { MobileRail("继续观看", history, model) }
        LibraryStatus.entries.forEach { status ->
            item { MobileRail(status.title, shelves[status].orEmpty(), model) }
        }
        if (history.isEmpty() && shelves.values.all { it.isEmpty() }) item {
            Text("暂无片库内容，请先播放或收藏作品", color = Muted,
                modifier = Modifier.padding(20.dp))
        }
    }
}

@Composable
private fun MobileLive(model: CinemaViewModel) {
    val activeKey = model.activeChannel?.let { ChannelIdentity.key(model.activeLiveSource, it) }
    val channels = remember(model.channels, model.activeLiveSource) {
        model.channels.distinctBy { ChannelIdentity.key(model.activeLiveSource, it) }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val now by produceState(System.currentTimeMillis(), lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                value = System.currentTimeMillis()
                delay(30_000L)
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        MobileHeading("直播电视", "M3U 频道 · XMLTV 节目单")
        if (model.liveSources.isEmpty()) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("添加一个直播源后，这里会显示频道和节目单。", color = Muted, fontSize = 13.sp)
                MobileGlassButton(
                    onClick = {
                        model.openSettingsTask(
                            SettingsTarget.LIVE_SUBSCRIPTION,
                            SettingsReturnAnchor.LIVE
                        )
                    },
                    modifier = Modifier.testTag("mobile-live-add-subscription")
                ) { Text("添加直播") }
            }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(model.liveSources, key = { it.url }) { source ->
                MobileGlassOutlinedButton(onClick = { model.loadChannels(source) }) {
                    Text(source.name)
                }
            }
        }
        if (model.activeChannel != null) {
            val current = model.epgPrograms.firstOrNull { now >= it.start && now < it.stop }
            Text("当前节目：" + (current?.title ?: "暂无节目单"),
                modifier = Modifier.padding(18.dp), color = Accent)
        }
        if (model.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        LazyColumn(contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(channels, key = { ChannelIdentity.key(model.activeLiveSource, it) }) { channel ->
                val channelKey = ChannelIdentity.key(model.activeLiveSource, channel)
                val selected = channelKey == activeKey
                Surface(color = if (selected) Accent.copy(alpha = .16f) else surface, shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().testTag("mobile-live-channel")
                        .selectable(selected = selected, role = Role.RadioButton, onClick = { model.focusChannel(channel) })
                        .semantics { contentDescription = "选择频道 ${channel.name}" }) {
                    Row(Modifier.padding(9.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(channel.name, fontWeight = FontWeight.SemiBold)
                            Text((if (selected) "已选 · " else "") + channel.group, color = Muted, fontSize = 12.sp)
                        }
                        MobileGlassButton(onClick = { model.playChannel(channel) }) { Text("播放") }
                    }
                }
            }
        }
    }
}

@Composable
private fun MobileField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    secret: Boolean = false,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value, onValueChange = onValueChange, label = { Text(label) },
        singleLine = true, modifier = modifier.fillMaxWidth(),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None
    )
}

@Composable
private fun MobileSettings(model: CinemaViewModel) {
    var recommendationOpen by remember { mutableStateOf(false) }
    var subscriptionsOpen by rememberSaveable { mutableStateOf(false) }
    if (subscriptionsOpen) dev.cinematv.ui.shared.SourceSubscriptionsDialog(
        model, tv = false, onDismiss = { subscriptionsOpen = false })
    if (recommendationOpen) dev.cinematv.ui.recommendation.RecommendationDashboardDialog(
        model.recommendationSnapshots, tv = false, onDismiss = { recommendationOpen = false },
        onOpenItem = { recommendationOpen = false; model.open(it) })
    val route = model.settingsDestination
    val section = NativeSettingsSection.fromDomain(route.section)
    val target = route.target
    val scrollStates = remember { mutableMapOf<SettingsTarget, ScrollState>() }
    val contentScroll = scrollStates.getOrPut(target) { ScrollState(0) }
    var metadataAdvancedOpen by rememberSaveable { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current

    fun selectSection(next: NativeSettingsSection) {
        model.setSettingsDestination(next.destination(anchor = route.returnAnchor))
    }
    fun selectTarget(next: SettingsTarget) {
        model.setSettingsDestination(SettingsDestination(next.section, next, route.returnAnchor))
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { model.closeSettings() }) { Text("← 返回") }
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Text("CinemaTV 设置", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(ConnectionCopy.summary(model.connectionState, model.sourceCapabilities),
                    color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        ScrollableTabRow(selectedTabIndex = section.index, edgePadding = 12.dp,
            modifier = Modifier.testTag("mobile-settings-groups")) {
            NativeSettingsSection.entries.forEach { item ->
                Tab(selected = section == item, onClick = { selectSection(item) },
                    modifier = Modifier.testTag("mobile-settings-group:${item.wireName}"),
                    text = { Text(item.title, maxLines = 1, fontSize = 12.sp) })
            }
        }

        val options = when (section) {
            NativeSettingsSection.CONNECTION -> listOf(SettingsTarget.SERVER_CONNECTION to "服务器")
            NativeSettingsSection.SOURCES -> listOf(
                SettingsTarget.VOD_SOURCES to "点播源",
                SettingsTarget.LIVE_SUBSCRIPTION to "直播订阅",
                SettingsTarget.SOURCE_LIST_SUBSCRIPTIONS to "列表订阅"
            )
            NativeSettingsSection.PLAYBACK -> listOf(SettingsTarget.SMART_PLAYBACK to "智能换源")
            NativeSettingsSection.DISPLAY -> listOf(SettingsTarget.DISPLAY_MOTION to "画面与动效")
            NativeSettingsSection.LIBRARY -> listOf(
                SettingsTarget.LIBRARY_MANAGEMENT to "观看记录",
                SettingsTarget.RECOMMENDATIONS to "推荐看板"
            )
            NativeSettingsSection.HELP -> listOf(
                SettingsTarget.UPDATES to "更新与关于",
                SettingsTarget.DIAGNOSTICS to "诊断"
            )
        }
        if (options.size > 1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 7.dp)
            .testTag("mobile-settings-target-navigation"),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (option, label) ->
                FilterChip(selected = target == option,
                    onClick = { selectTarget(option) },
                    modifier = Modifier.testTag("mobile-settings-target:${option.name.lowercase()}"),
                    label = { Text(label) })
            }
        }

        Column(Modifier.fillMaxSize().verticalScroll(contentScroll)
            .padding(horizontal = 20.dp, vertical = 15.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (target) {
                SettingsTarget.OVERVIEW, SettingsTarget.SERVER_CONNECTION -> {
                    Column(Modifier.testTag("mobile-settings-content:connection"),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("LibreTV 服务器", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        MobileField("服务器 URL", model.serverAddress, { model.serverAddress = it })
                        MobileGlassButton(onClick = { model.connect() }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (model.busy) "正在连接…" else "连接 / 刷新")
                        }
                        if (model.insecureLoginPrompt) {
                            Column(Modifier.fillMaxWidth().testTag("mobile-insecure-login-prompt"),
                                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("当前服务器使用未加密的 HTTP 连接，登录凭据可能被窃听。", color = Accent, fontSize = 12.sp)
                                MobileGlassOutlinedButton(
                                    onClick = { model.confirmInsecureLogin() },
                                    modifier = Modifier.fillMaxWidth().testTag("mobile-insecure-login-confirm")
                                ) { Text("仍要使用 HTTP 登录") }
                            }
                        }
                        if (model.passwordRequired && !model.authorized) {
                            MobileField("服务器密码", model.password, { model.password = it }, secret = true)
                            MobileGlassButton(onClick = { model.login() }, modifier = Modifier.fillMaxWidth()) {
                                Text("登录 LibreTV")
                            }
                        }
                        when {
                            model.sourceCapabilities.canSearchVod -> MobileGlassButton(
                                onClick = { model.navigate(Page.SEARCH) }, modifier = Modifier.fillMaxWidth()
                            ) { Text("开始找片") }
                            model.sourceCapabilities.canOpenLive -> MobileGlassOutlinedButton(
                                onClick = { model.navigate(Page.LIVE) }, modifier = Modifier.fillMaxWidth()
                            ) { Text("打开直播 · 添加点播源") }
                            else -> MobileGlassOutlinedButton(
                                onClick = { selectTarget(SettingsTarget.VOD_SOURCES) }, modifier = Modifier.fillMaxWidth()
                            ) { Text("添加点播源") }
                        }
                        HorizontalDivider(color = stroke)
                        TextButton(onClick = { metadataAdvancedOpen = !metadataAdvancedOpen },
                            modifier = Modifier.testTag("mobile-metadata-advanced")) {
                            Text(if (metadataAdvancedOpen) "收起高级元数据设置" else "高级元数据设置（可选）")
                        }
                        if (metadataAdvancedOpen) {
                            Text("高清剧照服务仅用于补充公开作品资料，可留空。", color = Muted, fontSize = 12.sp)
                            MobileField("BFF 地址", model.metadataAddress, { model.metadataAddress = it })
                            MobileField("BFF Token（不持久保存）", model.metadataAccessToken,
                                { model.metadataAccessToken = it }, secret = true)
                            MobileGlassOutlinedButton(onClick = { model.configureMetadata() }) {
                                Text("保存元数据连接")
                            }
                            if (model.insecureMetadataPrompt) {
                                Text("该元数据服务使用未加密的 HTTP；访问令牌将以明文发送。确认后才会保存并发送。",
                                    color = Muted, fontSize = 12.sp)
                                MobileGlassOutlinedButton(onClick = { model.confirmInsecureMetadata() },
                                    modifier = Modifier.testTag("mobile-metadata-insecure-confirm")) {
                                    Text("仍要使用 HTTP 保存")
                                }
                            }
                        }
                    }
                }
                SettingsTarget.VOD_SOURCES -> {
                    Column(Modifier.testTag("mobile-settings-content:sources"),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("点播片源", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        Text("添加你有权使用的 CMS API；检测只检查连接状态。", color = Muted, fontSize = 12.sp)
                        MobileField("名称", model.sourceName, { model.sourceName = it })
                        MobileField("Apple CMS API URL", model.sourceAddress, { model.sourceAddress = it })
                        MobileGlassButton(onClick = { model.addSource(false) }) { Text("添加点播源") }
                        model.sources.forEach { source ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(source.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(if (source.enabled) "已启用" else "已停用", color = Muted, fontSize = 11.sp)
                                    model.sourceProbes[source.url]?.let { probe ->
                                        Text(
                                            when {
                                                probe.message == "检测中…" -> "正在检测接口…"
                                                probe.reachable -> "接口可用 · ${probe.latencyMs} ms"
                                                else -> "检测未通过 · ${probe.message}"
                                            },
                                            color = if (probe.reachable) Accent else Muted,
                                            fontSize = 11.sp,
                                            modifier = Modifier.testTag("mobile-source-probe-result:${source.url.hashCode()}")
                                        )
                                    }
                                }
                                TextButton(onClick = { model.probeSource(source) }) { Text("检测") }
                                TextButton(onClick = { model.toggleSource(source) }) {
                                    Text(if (source.enabled) "停用" else "启用")
                                }
                            }
                        }
                        if (model.sources.isEmpty()) Text("还没有点播源。添加后即可搜索片名。", color = Muted)
                    }
                }
                SettingsTarget.LIVE_SUBSCRIPTION -> {
                    Column(Modifier.testTag("mobile-settings-content:live"),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("添加直播订阅", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        MobileField("直播源名称", model.liveName, { model.liveName = it })
                        MobileField("M3U 订阅 URL", model.liveAddress, { model.liveAddress = it })
                        MobileField("XMLTV 节目单 URL（可选）", model.liveEpg, { model.liveEpg = it })
                        MobileGlassButton(onClick = { model.addSource(true) }) { Text("添加直播订阅") }
                        if (model.liveSources.isEmpty()) Text("添加后可从直播页查看频道；返回键会回到原页面。", color = Muted)
                        else {
                            Text("已添加直播源", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                            model.liveSources.forEach { Text(it.name, color = Muted) }
                        }
                    }
                }
                SettingsTarget.SOURCE_LIST_SUBSCRIPTIONS -> {
                    Column(Modifier.testTag("mobile-settings-content:subscriptions"),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("片源列表订阅", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        Text("从列表订阅中导入或管理片源。", color = Muted)
                        MobileGlassButton(onClick = { subscriptionsOpen = true },
                            modifier = Modifier.testTag("source-subscriptions-open")) { Text("管理列表订阅") }
                    }
                }
                SettingsTarget.SMART_PLAYBACK -> {
                    Column(Modifier.testTag("mobile-settings-content:playback"),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("换源偏好", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
                            .testTag("mobile-playback-preflight-enabled"),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("进入详情时检查当前集", fontWeight = FontWeight.SemiBold)
                                Text("只读检测地址响应，不会保证解码成功，也不会拦住播放。",
                                    color = Muted, fontSize = 12.sp)
                            }
                            Switch(checked = model.playbackPreflightEnabled,
                                onCheckedChange = model::updatePlaybackPreflightEnabled)
                        }
                        val selectedPreferenceLabel = when (model.smartPlaybackPreference) {
                            SmartPlaybackPreference.AUTO -> "自动尝试其他来源"
                            SmartPlaybackPreference.ASK -> "故障时先询问"
                            SmartPlaybackPreference.MANUAL -> "只手动换源"
                        }
                        Text("当前选择：$selectedPreferenceLabel",
                            Modifier.testTag("mobile-smart-playback-current-choice"),
                            fontWeight = FontWeight.SemiBold)
                        SmartPlaybackPreference.entries.forEach { preference ->
                            val label = when (preference) {
                                SmartPlaybackPreference.AUTO -> "自动尝试其他来源"
                                SmartPlaybackPreference.ASK -> "故障时先询问"
                                SmartPlaybackPreference.MANUAL -> "只手动换源"
                            }
                            val detail = when (preference) {
                                SmartPlaybackPreference.AUTO -> "开始播放前自动尝试已确认的同集来源；播放中只使用你确认过的来源。"
                                SmartPlaybackPreference.ASK -> "故障时列出可能的同集来源，由你决定是否切换。"
                                SmartPlaybackPreference.MANUAL -> "只重试当前来源；如需换源，请从详情页手动选择。"
                            }
                            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                .testTag("mobile-smart-playback-${preference.name.lowercase()}")
                                .selectable(selected = model.smartPlaybackPreference == preference,
                                    role = Role.RadioButton,
                                    onClick = { model.updateSmartPlaybackPreference(preference) }),
                                verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = model.smartPlaybackPreference == preference, onClick = null)
                                Column(Modifier.padding(start = 8.dp)) {
                                    Text(label, fontWeight = FontWeight.SemiBold)
                                    Text(detail, color = Muted, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
                SettingsTarget.DISPLAY_MOTION -> {
                    Column(Modifier.testTag("mobile-settings-content:display"),
                        verticalArrangement = Arrangement.spacedBy(11.dp)) {
                        Text("画面与动效", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("减少动态效果", Modifier.weight(1f))
                            Switch(checked = model.reducedMotion, onCheckedChange = model::updateReducedMotion)
                        }
                        Text("玻璃材质", fontWeight = FontWeight.SemiBold)
                        Column(Modifier.fillMaxWidth().selectableGroup()) {
                            GlassQuality.entries.forEach { quality ->
                                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                    .testTag("mobile-glass-quality-${quality.name}")
                                    .selectable(selected = model.glassQuality == quality, role = Role.RadioButton,
                                        onClick = { model.updateGlassQuality(quality) }),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(selected = model.glassQuality == quality, onClick = null)
                                    Text(quality.title, Modifier.padding(start = 10.dp))
                                }
                            }
                        }
                        Text("设备策略：${LocalTvEffects.current.glass.title}。${LocalGlassStatus.current}",
                            color = Muted, fontSize = 13.sp)
                        Text("普通模糊需 Android 12 及以上，完整光学需 Android 13 及以上并手动选择。省电、低内存或效果失败时可临时回落，不改保存选择。",
                            color = Muted, fontSize = 12.sp)
                    }
                }
                SettingsTarget.LIBRARY_MANAGEMENT -> {
                    Column(Modifier.testTag("mobile-settings-content:library"),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("片库与观看记录", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        Text("收藏、观看进度和续播记录保存在本机。", color = Muted)
                        MobileGlassButton(onClick = { model.navigate(Page.LIBRARY) },
                            modifier = Modifier.testTag("mobile-settings-open-library")) { Text("打开我的片库") }
                        Text("评分来源", fontWeight = FontWeight.SemiBold)
                        Column(Modifier.fillMaxWidth().selectableGroup()) {
                            listOf("" to "自动", "douban" to "豆瓣", "tmdb" to "TMDB").forEach { (value, label) ->
                                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                    .testTag("mobile-primary-rating-${value.ifBlank { "auto" }}")
                                    .selectable(selected = model.primaryRatingSource == value, role = Role.RadioButton,
                                        onClick = { model.updatePrimaryRatingSource(value) }),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(selected = model.primaryRatingSource == value, onClick = null)
                                    Text(label, Modifier.padding(start = 10.dp))
                                }
                            }
                        }
                    }
                }
                SettingsTarget.RECOMMENDATIONS -> {
                    Column(Modifier.testTag("mobile-settings-content:recommendations"),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("本地推荐看板", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        Text("根据本机片库和观看记录汇总，不会上传个人观看记录。", color = Muted)
                        MobileGlassButton(onClick = { recommendationOpen = true },
                            modifier = Modifier.testTag("recommendation-dashboard-open")) { Text("打开推荐看板") }
                    }
                }
                SettingsTarget.UPDATES -> {
                    Column(Modifier.testTag("mobile-settings-content:help"),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        dev.cinematv.ui.update.UpdateSettings(tv = false)
                        if (model.metadataAddress.isNotBlank()) TmdbLogo()
                        TextButton(onClick = { uriHandler.openUri("https://www.themoviedb.org") }) { Text("TMDB 官网") }
                        Text("TMDB 元数据与图像（配置后）。This product uses the TMDB API but is not endorsed or certified by TMDB.",
                            color = Muted, fontSize = 12.sp)
                    }
                }
                SettingsTarget.DIAGNOSTICS -> dev.cinematv.ui.diagnostics.DiagnosticsSection(tv = false)
            }
            Text("仅连接自行部署且有合法访问权限的服务器和片源。", color = Muted, fontSize = 12.sp)
        }
    }
}
