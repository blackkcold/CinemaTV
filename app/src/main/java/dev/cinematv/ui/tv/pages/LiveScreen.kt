package dev.cinematv.ui.tv.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.cinematv.ui.typography.CinemaTvText as Text
import coil3.compose.AsyncImage
import dev.cinematv.CinemaViewModel
import dev.cinematv.Page
import dev.cinematv.data.TvProgram
import dev.cinematv.data.ChannelIdentity
import dev.cinematv.data.MediaUrlPolicy
import dev.cinematv.ui.tv.components.GlassAction
import dev.cinematv.ui.tv.components.CinemaGlassSurface
import dev.cinematv.ui.tv.components.TvChip
import dev.cinematv.ui.tv.components.TvEmptyState
import dev.cinematv.ui.tv.components.TvErrorState
import dev.cinematv.ui.tv.components.TvLoadingState
import dev.cinematv.ui.tv.components.TvPageHeader
import dev.cinematv.ui.tv.components.TvProgressBar
import dev.cinematv.ui.tv.design.*
import dev.cinematv.ui.tv.focus.*
import dev.cinematv.domain.navigation.SettingsReturnAnchor
import dev.cinematv.domain.navigation.SettingsTarget
import dev.cinematv.ui.shared.openSettingsTask
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
fun LiveScreen(model: CinemaViewModel) {
    val layout = LocalTvLayout.current
    val entry = LocalContentFocus.current
    val nav = LocalNavigationFocus.current
    val navigationDown = LocalTvNavigationDown.current
    val navigationOwner = LocalNavigationFocusOwner.current
    val tabSwitch = LocalTvTabFocusSwitch.current
    val scope = rememberCoroutineScope()
    val route = model.focusRoute
    var group by rememberSaveable(model.activeLiveSource?.url) { mutableStateOf<String?>(null) }
    val channels = remember(model.channels, model.activeLiveSource, group) {
        model.channels.filter { group == null || it.group == group }
            .distinctBy { ChannelIdentity.key(model.activeLiveSource, it) }
    }
    val list = rememberTvListState(model, "channels")
    val lifecycle = LocalLifecycleOwner.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(model, lifecycle) {
        lifecycle.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                now = System.currentTimeMillis()
                model.refreshEpgIfStale(now)
                kotlinx.coroutines.delay(30_000)
            }
        }
    }
    val programs = ProgramGuideWindow.window(model.epgPrograms, now)
    val current = programs.firstOrNull { now in it.start until it.stop }
    val channelRegistry = LocalTvFocusRegistry.current
    RegisterLazyFocusRegion(model, "channels", list,
        channels.map { ChannelIdentity.key(model.activeLiveSource, it) })
    RestorePageFocus(model)
    val liveBookmark = remember(model.focusRoute) { model.focusCoordinator.last(model.focusRoute) }
    var initialChannelFocusDone by remember(model.focusRoute) { mutableStateOf(false) }
    LaunchedEffect(model.focusRoute, channels.isEmpty()) {
        if (!initialChannelFocusDone && channels.isNotEmpty()) {
            val acquisition = navigationOwner?.contentAcquisition
            withFrameNanos { }; withFrameNanos { }
            if (model.focusRoute != route || (model.tvFocusTabSwitch && (navigationOwner?.hasFocus == true ||
                navigationOwner?.contentAcquisition != acquisition))) return@LaunchedEffect
            val saved = liveBookmark?.takeIf { it.region == "channels" }?.itemKey
            val restored = saved != null && channelRegistry.request(model.focusRoute, "channels", saved)
            if (!restored) awaitFocus(entry) {
                channels.isNotEmpty() && model.focusRoute == route && (!model.tvFocusTabSwitch ||
                    (navigationOwner?.hasFocus != true && navigationOwner?.contentAcquisition == acquisition))
            }
            initialChannelFocusDone = true
        }
    }
    val relayOwner = remember(model) { Any() }
    val latestChannels = rememberUpdatedState(channels)
    DisposableEffect(navigationDown, relayOwner) {
        navigationDown.setHandler(relayOwner) {
            val owner = navigationOwner
            val navAcquisition = owner?.acquisition
            val contentAcquisition = owner?.contentAcquisition
            val entryLease = navAcquisition?.let {
                TvNavigationEntryLease(it, if (model.tvFocusTabSwitch) tabSwitch?.generation else null)
            }
            fun stillOwnsNavigation(): Boolean =
                owner != null && owner.hasFocus && entryLease?.isCurrent(owner.acquisition, tabSwitch?.generation) == true &&
                    owner.contentAcquisition == contentAcquisition && model.focusRoute == route
            val currentChannels = latestChannels.value
            val saved = model.focusCoordinator.last(route)?.takeIf { it.region == "channels" }
            when {
                model.liveSources.isEmpty() -> {
                    scope.launch { awaitFocus(entry) { stillOwnsNavigation() } }
                    true
                }
                currentChannels.isEmpty() && model.channelsError.isNotBlank() -> {
                    scope.launch { awaitFocus(entry) { stillOwnsNavigation() } }
                    true
                }
                currentChannels.isEmpty() -> {
                    scope.launch { awaitFocus(entry) { stillOwnsNavigation() } }
                    true
                }
                saved != null && channelRegistry.request(route, "channels", saved.itemKey) -> true
                else -> {
                    if (runCatching { entry.requestFocus() }.getOrDefault(false)) {
                        true
                    } else {
                        scope.launch {
                            if (!stillOwnsNavigation()) return@launch
                            list.scrollToItem(0)
                            withFrameNanos { }; withFrameNanos { }
                            if (stillOwnsNavigation()) awaitFocus(entry) { stillOwnsNavigation() }
                        }
                        true
                    }
                }
            }
        }
        onDispose { navigationDown.clearHandler(relayOwner) }
    }
    Column(Modifier.fillMaxSize().padding(top = layout.contentTop).testTag("tv-page-live")) {
        Row(Modifier.padding(horizontal = layout.gutter), verticalAlignment = Alignment.CenterVertically) {
            TvPageHeader("此刻，正在发生。", "直播频道与节目导览", modifier = Modifier.weight(1f))
            Text(clock(now), color = TvColors.Secondary, fontSize = 18.sp)
        }
        if (model.liveSources.isEmpty()) {
            val addLiveTarget = rememberFocusTarget(model, "live-empty", "add-subscription")
            TvEmptyState("还没有直播订阅", "添加 M3U 频道列表后，频道和节目导览会出现在这里。",
                modifier = Modifier.padding(horizontal = layout.gutter, vertical = 24.dp),
                action = {
                    TvChip(
                        "添加直播",
                        modifier = Modifier.focusRequester(entry).focusRequester(addLiveTarget)
                            .testTag("live-add-subscription")
                            .onFocusChanged {
                                if (it.isFocused) model.focusCoordinator.remember(
                                    model.focusRoute, "live-empty", "add-subscription"
                                )
                            }
                    ) {
                        model.openSettingsTask(SettingsTarget.LIVE_SUBSCRIPTION, SettingsReturnAnchor.LIVE)
                    }
                })
        } else {
            val fallbackChipOwnsEntry = channels.isEmpty() && model.channelsError.isBlank()
            LazyRow(contentPadding = PaddingValues(horizontal = layout.gutter, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(model.liveSources, key = { it.url }) { source ->
                    TvChip(source.name, modifier = Modifier.width(155.dp).focusProperties { up = nav },
                        selected = model.activeLiveSource?.url == source.url) { model.loadChannels(source) }
                }
                item {
                    TvChip("全部频道",
                        modifier = Modifier.width(98.dp)
                            .then(if (fallbackChipOwnsEntry) Modifier.focusRequester(entry) else Modifier),
                        selected = group == null) { group = null }
                }
                items(model.channels.map { it.group }.filter(String::isNotBlank).distinct(), key = { "group:$it" }) { value ->
                    TvChip(value, modifier = Modifier.width(100.dp), selected = group == value) { group = value }
                }
            }
            Row(Modifier.fillMaxSize().padding(start = layout.gutter, end = layout.gutter, bottom = 25.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                LazyColumn(state = list, modifier = Modifier.weight(1f).fillMaxHeight().focusRestorer(),
                    verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 10.dp)) {
                    if (channels.isEmpty()) item {
                        when {
                            model.channelsLoading -> TvLoadingState("正在载入频道…", Modifier.padding(vertical = 16.dp))
                            model.channelsError.isNotBlank() -> TvErrorState(
                                title = "频道列表加载失败",
                                detail = model.channelsError,
                                onRetry = { model.activeLiveSource?.let { model.loadChannels(it) } },
                                modifier = Modifier.padding(vertical = 16.dp),
                                retryModifier = Modifier.focusRequester(entry),
                            )
                            else -> TvEmptyState("暂无可用频道", "当前订阅没有返回频道。",
                                modifier = Modifier.padding(vertical = 16.dp))
                        }
                    }
                    itemsIndexed(channels, key = { _, channel -> ChannelIdentity.key(model.activeLiveSource, channel) }) { index, channel ->
                        val key = ChannelIdentity.key(model.activeLiveSource, channel)
                        val target = rememberFocusTarget(model, "channels", key)
                        val logoUrl = remember(channel.logo) { MediaUrlPolicy.artworkUrl(channel.logo) }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            if (logoUrl.isNotBlank()) AsyncImage(logoUrl, null, modifier = Modifier.size(30.dp))
                            GlassAction(channel.name, Modifier.weight(1f).height(47.dp).focusRequester(target)
                                .then(if (index == 0) Modifier.focusRequester(entry) else Modifier),
                                selected = model.activeChannel?.let { ChannelIdentity.key(model.activeLiveSource, it) == key } == true,
                                onFocus = { model.focusCoordinator.remember(model.focusRoute, "channels", key, index); model.focusChannel(channel) }) { model.playChannel(channel) }
                        }
                    }
                }
                CinemaGlassSurface(Modifier.weight(2f).fillMaxHeight(), radius = 22.dp, level = glassLevelFor(Page.LIVE, TvGlassRole.PANEL)) {
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(23.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        item {
                            Text(model.activeChannel?.name ?: "节目导览", color = TvColors.Text, fontSize = 25.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(7.dp))
                            Text(
                                when {
                                    model.activeChannel == null -> "选择左侧频道查看节目。"
                                    programs.isEmpty() && model.epgLoading -> "正在载入节目单…"
                                    programs.isEmpty() && model.epgError.isNotBlank() -> "节目单暂时无法载入。"
                                    programs.isEmpty() -> "当前频道暂无节目单。"
                                    else -> "当前节目与后续播出安排"
                                },
                                color = TvColors.Secondary, fontSize = 13.sp,
                            )
                        }
                        if (current != null) item(key = "now-playing") {
                            Text("正在播出", color = TvColors.Accent, fontSize = 12.sp)
                            Text(current.title, color = TvColors.Text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
                            Text("${clock(current.start)} — ${clock(current.stop)}", color = TvColors.Secondary, fontSize = 13.sp, modifier = Modifier.padding(vertical = 10.dp))
                            val progress = ((now - current.start).toFloat() /
                                (current.stop - current.start).coerceAtLeast(1)).coerceIn(0f, 1f)
                            TvProgressBar(progress)
                        }
                        if (programs.isEmpty()) item(key = "guide-empty") {
                            // A failed refresh keeps an already loaded guide on screen; only an
                            // empty guide shows the real failure instead of "no guide".
                            when {
                                model.activeChannel == null -> TvEmptyState(
                                    title = "选择一个频道",
                                    detail = "从左侧频道开始，右侧会显示当前与后续节目。",
                                    modifier = Modifier.padding(vertical = 18.dp),
                                )
                                model.epgLoading -> TvLoadingState("正在载入节目单…", Modifier.padding(vertical = 18.dp))
                                model.epgError.isNotBlank() -> TvErrorState(
                                    title = "节目单加载失败",
                                    detail = model.epgError,
                                    onRetry = { model.retryEpg() },
                                    modifier = Modifier.padding(vertical = 18.dp),
                                )
                                else -> TvEmptyState(
                                    title = "暂无节目单",
                                    detail = "当前频道没有可用的 EPG 数据。",
                                    modifier = Modifier.padding(vertical = 18.dp),
                                )
                            }
                        }
                        items(programs.filter { it != current }, key = { "${it.start}:${it.stop}:${it.title}" }) { program ->
                            GuideProgram(program, current = false)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GuideProgram(program: TvProgram, current: Boolean) {
    var focused by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().trackTvContentFocus().onFocusChanged { focused = it.isFocused }.focusable()
        .background(if (focused) TvColors.Text.copy(alpha = .13f) else TvColors.Background.copy(alpha = .15f), RoundedCornerShape(10.dp))
        .border(1.dp, TvColors.Text.copy(alpha = if (focused) .6f else 0f), RoundedCornerShape(10.dp)).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(15.dp)) {
        Text(clock(program.start), color = TvColors.Secondary, fontSize = 13.sp)
        Text(program.title, color = if (current) TvColors.Accent else TvColors.Text, fontSize = 14.sp, maxLines = 2)
    }
}

private fun clock(time: Long) = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(time))
