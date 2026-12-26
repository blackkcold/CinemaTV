package dev.cinematv.ui.tv.pages

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cinematv.BuildConfig
import dev.cinematv.CinemaViewModel
import dev.cinematv.ConnectionCopy
import dev.cinematv.Page
import dev.cinematv.domain.navigation.SettingsDestination
import dev.cinematv.domain.navigation.SettingsReturnAnchor
import dev.cinematv.domain.navigation.SettingsTarget
import dev.cinematv.playback.SmartPlaybackPreference
import dev.cinematv.ui.icons.CinemaSymbol
import dev.cinematv.ui.recommendation.RecommendationDashboardDialog
import dev.cinematv.ui.shared.LibraryProgressReviews
import dev.cinematv.ui.shared.NativeSettingsSection
import dev.cinematv.ui.shared.TmdbLogo
import dev.cinematv.ui.tv.components.CinemaGlassSurface
import dev.cinematv.ui.tv.components.GlassAction
import dev.cinematv.ui.tv.components.TvField
import dev.cinematv.ui.tv.components.TvPageHeader
import dev.cinematv.ui.tv.design.*
import dev.cinematv.ui.tv.focus.*
import dev.cinematv.ui.typography.CinemaTvText as Text
import dev.cinematv.ui.update.UpdateSettings

@Composable
@Suppress("UNUSED_PARAMETER")
fun SettingsScreen(model: CinemaViewModel, initialSection: Int = 0) {
    val uriHandler = LocalUriHandler.current
    val layout = LocalTvLayout.current
    val entry = LocalContentFocus.current
    val route = model.settingsDestination
    val section = NativeSettingsSection.fromDomain(route.section)
    val target = route.target
    var recommendationOpen by remember { mutableStateOf(false) }
    var recommendationWasOpened by remember { mutableStateOf(false) }
    var metadataAdvancedOpen by rememberSaveable { mutableStateOf(false) }
    val recommendationEntry = remember { FocusRequester() }

    LaunchedEffect(recommendationOpen) {
        if (!recommendationOpen && recommendationWasOpened) {
            awaitFocus(recommendationEntry) { !recommendationOpen && model.page == Page.SETTINGS }
        }
    }
    if (recommendationOpen) {
        RecommendationDashboardDialog(model.recommendationSnapshots, tv = true,
            onDismiss = { recommendationOpen = false },
            onOpenItem = { recommendationOpen = false; model.open(it) })
    }

    val reviews = remember(model.libraryVersion) {
        LibraryProgressReviews.project(model.repo.library.snapshot)
    }
    var pendingMenuFocus by remember { mutableStateOf<NativeSettingsSection?>(null) }
    val connectActionFocus = remember { FocusRequester() }
    val insecureLoginFocus = remember { FocusRequester() }
    var loginAreaWasFocused by remember { mutableStateOf(false) }
    var hadPasswordPrompt by remember {
        mutableStateOf(model.passwordRequired && !model.authorized)
    }

    fun selectSection(next: NativeSettingsSection) {
        model.setSettingsDestination(next.destination(anchor = route.returnAnchor))
        model.focusCoordinator.remember(model.focusRoute, "settings-menu", next.index.toString())
        pendingMenuFocus = next
    }

    fun selectTarget(next: SettingsTarget) {
        model.setSettingsDestination(SettingsDestination(next.section, next, route.returnAnchor))
        model.focusCoordinator.remember(model.focusRoute, "settings-target", next.name)
    }

    fun openConnectionFromSubscriptions() {
        val next = NativeSettingsSection.CONNECTION
        model.setSettingsDestination(next.destination(anchor = route.returnAnchor))
        model.focusCoordinator.remember(model.focusRoute, "settings-menu", next.index.toString())
        model.focusCoordinator.remember(model.focusRoute, "settings-target",
            SettingsTarget.SERVER_CONNECTION.name)
        pendingMenuFocus = next
    }

    LaunchedEffect(pendingMenuFocus, route.section, model.page) {
        val requested = pendingMenuFocus ?: return@LaunchedEffect
        if (model.page != Page.SETTINGS || section != requested) {
            pendingMenuFocus = null
            return@LaunchedEffect
        }
        awaitFocus(entry) {
            model.page == Page.SETTINGS && model.settingsDestination.section == requested.domainSection
        }
        pendingMenuFocus = null
    }

    val passwordPromptVisible = model.passwordRequired && !model.authorized
    LaunchedEffect(passwordPromptVisible) {
        if (hadPasswordPrompt && !passwordPromptVisible) {
            if (loginAreaWasFocused && model.page == Page.SETTINGS &&
                route.target == SettingsTarget.SERVER_CONNECTION) {
                val focused = awaitFocus(connectActionFocus) {
                    model.page == Page.SETTINGS &&
                        model.settingsDestination.target == SettingsTarget.SERVER_CONNECTION &&
                        !model.passwordRequired && model.authorized
                }
                if (!focused) awaitFocus(entry) { model.page == Page.SETTINGS }
            }
            loginAreaWasFocused = false
        }
        hadPasswordPrompt = passwordPromptVisible
    }

    RestorePageFocus(model)
    Column(
        Modifier.fillMaxSize()
            .padding(horizontal = layout.gutter, vertical = 24.dp)
            .testTag("tv-page-settings"),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        TvPageHeader(
            "CinemaTV 设置",
            ConnectionCopy.summary(model.connectionState, model.sourceCapabilities),
            action = {
                GlassAction(
                    "返回",
                    Modifier.width(94.dp).height(38.dp).testTag("settings-back"),
                    icon = CinemaSymbol.Back
                ) { model.closeSettings() }
            }
        )
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            Column(
                Modifier.width((layout.width * .205f).coerceIn(220.dp, 300.dp))
                    .fillMaxHeight()
                    .testTag("settings-groups"),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                NativeSettingsSection.entries.forEach { item ->
                    val key = item.index.toString()
                    val requester = rememberFocusTarget(model, "settings-menu", key)
                    GlassAction(
                        item.title,
                        Modifier.fillMaxWidth().height(52.dp)
                            .testTag("settings-group:${item.wireName}")
                            .focusRequester(requester)
                            .then(if (item == section) Modifier.focusRequester(entry) else Modifier),
                        selected = item == section,
                        onFocus = {
                            model.focusCoordinator.remember(model.focusRoute, "settings-menu", key)
                        }
                    ) { selectSection(item) }
                }
            }
            CinemaGlassSurface(
                Modifier.weight(1f).fillMaxHeight(),
                radius = 22.dp,
                level = glassLevelFor(Page.SETTINGS, TvGlassRole.PANEL)
            ) {
                Box(Modifier.fillMaxSize().clip(RoundedCornerShape(22.dp))) {
                    Box(
                        Modifier.matchParentSize().background(
                            Brush.verticalGradient(
                                listOf(
                                    TvColors.Background.copy(alpha = .24f),
                                    TvColors.Background.copy(alpha = .18f),
                                    TvColors.Background.copy(alpha = .26f)
                                )
                            )
                        )
                    )
                    Column(Modifier.fillMaxSize().testTag("settings-panel")) {
                        SettingsTargets(
                            section = section,
                            selected = target,
                            onSelect = ::selectTarget,
                            model = model
                        )
                        if (target == SettingsTarget.SOURCE_LIST_SUBSCRIPTIONS) {
                            dev.cinematv.ui.shared.SourceSubscriptionsScreen(
                                model,
                                tv = true,
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                onOpenConnection = { openConnectionFromSubscriptions() }
                            )
                        } else {
                            val listState = rememberTvListState(model, "settings:${target.name}")
                            LazyColumn(
                                state = listState,
                                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 18.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                                modifier = Modifier.weight(1f).fillMaxWidth()
                                    .testTag("settings-target:${target.name.lowercase()}")
                            ) {
                                when (target) {
                                SettingsTarget.OVERVIEW, SettingsTarget.SERVER_CONNECTION -> {
                                    item(key = "connection-title") { SettingTitle("连接 LibreTV", "输入你有权访问的服务器地址；连接状态会同步到首页与发现。") }
                                    item(key = "server-field") {
                                        TvField(
                                            model.serverAddress, { model.serverAddress = it },
                                            "https://your-libretv.example",
                                            Modifier.fillMaxWidth().testTag("settings-server-address"),
                                            shellModifier = Modifier.onFocusChanged {
                                                if (it.hasFocus) loginAreaWasFocused = false
                                            },
                                            onSubmit = model::connect
                                        )
                                    }
                                    item(key = "connect-action") {
                                        GlassAction(
                                            if (model.busy) "正在连接…" else "连接 / 刷新",
                                            Modifier.focusRequester(connectActionFocus).width(160.dp).height(43.dp),
                                            prominent = true,
                                            enabled = model.serverAddress.isNotBlank() && !model.busy,
                                            onFocus = { loginAreaWasFocused = false },
                                            onClick = model::connect
                                        )
                                    }
                                    if (model.insecureLoginPrompt) {
                                        item(key = "insecure-login-prompt") {
                                            Column(Modifier.testTag("settings-insecure-login-prompt"),
                                                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Text("当前服务器使用未加密的 HTTP 连接，登录凭据可能被窃听。",
                                                    color = TvColors.Warning, fontSize = 13.sp)
                                                GlassAction("仍要使用 HTTP 登录",
                                                    Modifier.focusRequester(insecureLoginFocus)
                                                        .width(190.dp).height(43.dp)
                                                        .testTag("settings-insecure-login-confirm")) {
                                                    model.confirmInsecureLogin()
                                                }
                                            }
                                        }
                                    }
                                    if (model.passwordRequired && !model.authorized) {
                                        item(key = "password-field") {
                                            TvField(
                                                model.password, { model.password = it },
                                                "LibreTV 登录密码",
                                                Modifier.fillMaxWidth().testTag("settings-server-password"),
                                                shellModifier = Modifier.onFocusChanged {
                                                    if (it.hasFocus) loginAreaWasFocused = true
                                                },
                                                isPassword = true, onSubmit = model::login
                                            )
                                        }
                                        item(key = "login-action") {
                                            GlassAction("登录", Modifier.width(130.dp).height(43.dp),
                                                prominent = true,
                                                enabled = model.password.isNotBlank() && !model.busy,
                                                onFocus = { loginAreaWasFocused = true },
                                                onClick = model::login)
                                        }
                                    }
                                    if (model.sourceCapabilities.canSearchVod) item(key = "start-search") {
                                        GlassAction("开始找片", Modifier.width(150.dp).height(43.dp)
                                            .testTag("settings-start-search"),
                                            onFocus = { loginAreaWasFocused = false }) { model.navigate(Page.SEARCH) }
                                    } else if (model.sourceCapabilities.canOpenLive) {
                                        item(key = "open-live") {
                                            GlassAction("打开直播", Modifier.width(150.dp).height(43.dp),
                                                onFocus = { loginAreaWasFocused = false }) {
                                                model.navigate(Page.LIVE)
                                            }
                                        }
                                        item(key = "add-vod-sources") {
                                            GlassAction("添加点播源", Modifier.width(150.dp).height(43.dp),
                                                onFocus = { loginAreaWasFocused = false }) {
                                                selectTarget(SettingsTarget.VOD_SOURCES)
                                            }
                                        }
                                    } else if (model.authorized) item(key = "add-vod-sources-authorized") {
                                        GlassAction("添加点播源", Modifier.width(150.dp).height(43.dp),
                                            onFocus = { loginAreaWasFocused = false }) {
                                            selectTarget(SettingsTarget.VOD_SOURCES)
                                        }
                                    }
                                    item(key = "metadata-toggle") {
                                        GlassAction(
                                            if (metadataAdvancedOpen) "收起可选元数据服务" else "可选：高清剧照服务",
                                            Modifier.fillMaxWidth().height(42.dp)
                                                .testTag("settings-metadata-advanced"),
                                            selected = metadataAdvancedOpen,
                                            onFocus = { loginAreaWasFocused = false }
                                        ) { metadataAdvancedOpen = !metadataAdvancedOpen }
                                    }
                                    if (metadataAdvancedOpen) {
                                        item(key = "metadata-note") { Text("元数据代理只补充剧照与资料，不参与点播源连接。", color = TvColors.Secondary, fontSize = 13.sp) }
                                        item(key = "metadata-address") {
                                            TvField(model.metadataAddress, { model.metadataAddress = it },
                                                "BFF 服务地址", Modifier.fillMaxWidth(),
                                                shellModifier = Modifier.onFocusChanged {
                                                    if (it.hasFocus) loginAreaWasFocused = false
                                                })
                                        }
                                        item(key = "metadata-token") {
                                            TvField(model.metadataAccessToken, { model.metadataAccessToken = it },
                                                "BFF 访问令牌（本次会话有效）", Modifier.fillMaxWidth(), isPassword = true,
                                                shellModifier = Modifier.onFocusChanged {
                                                    if (it.hasFocus) loginAreaWasFocused = false
                                                })
                                        }
                                        item(key = "metadata-save") {
                                            GlassAction("保存元数据连接", Modifier.width(170.dp).height(43.dp),
                                                enabled = model.metadataAddress.isNotBlank() && !model.busy,
                                                onFocus = { loginAreaWasFocused = false },
                                                onClick = model::configureMetadata)
                                        }
                                        if (model.insecureMetadataPrompt) {
                                            item(key = "metadata-insecure-prompt") {
                                                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    Text("该元数据服务使用未加密的 HTTP；访问令牌将以明文发送。确认后才会保存并发送。",
                                                        color = TvColors.Secondary, fontSize = 13.sp)
                                                    GlassAction("仍要使用 HTTP 保存",
                                                        Modifier.width(210.dp).height(43.dp)
                                                            .testTag("settings-metadata-insecure-confirm"),
                                                        onFocus = { loginAreaWasFocused = false },
                                                        onClick = model::confirmInsecureMetadata)
                                                }
                                            }
                                        }
                                    }
                                }
                                SettingsTarget.VOD_SOURCES -> {
                                    item { SettingTitle("点播片源", "启用的来源会参与搜索与目录浏览；停用不会删除来源。") }
                                    item { SettingTitle("添加点播源", "Apple CMS JSON API") }
                                    item { TvField(model.sourceName, { model.sourceName = it },
                                        "来源名称", Modifier.fillMaxWidth()) }
                                    item { TvField(model.sourceAddress, { model.sourceAddress = it },
                                        "https://…/api.php/provide/vod", Modifier.fillMaxWidth()) }
                                    item {
                                        GlassAction("添加点播源", Modifier.width(150.dp).height(41.dp),
                                            enabled = model.sourceName.isNotBlank() &&
                                                model.sourceAddress.isNotBlank() && !model.busy,
                                            onClick = { model.addSource(false) })
                                    }
                                    if (model.sources.isEmpty()) item {
                                        Text("还没有添加点播源。", color = TvColors.Secondary, fontSize = 14.sp)
                                    }
                                    items(model.sources, key = { it.url }) { source ->
                                        Column(
                                            Modifier.fillMaxWidth().testTag("settings-vod-source:${source.name}"),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            val health = model.sourceProbes[source.url]
                                            Text(source.name + if (!source.enabled) " · 已停用" else "",
                                                color = TvColors.Text, fontSize = 15.sp)
                                            Text(
                                                if (health == null) "未检测" else if (health.reachable)
                                                    "连接正常 · ${health.latencyMs}ms" else health.message,
                                                color = TvColors.Secondary, fontSize = 12.sp, maxLines = 2
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                                GlassAction("检测", Modifier.width(75.dp).height(35.dp)) {
                                                    model.probeSource(source)
                                                }
                                                GlassAction(
                                                    if (source.enabled) "停用" else "启用",
                                                    Modifier.width(75.dp).height(35.dp)
                                                ) { model.toggleSource(source) }
                                                if (model.canRemoveManualSource(source.url)) {
                                                    GlassAction(model.sourceRemovalLabel(source.url),
                                                        Modifier.width(115.dp).height(35.dp)) {
                                                        model.removeSource(source.url)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                SettingsTarget.LIVE_SUBSCRIPTION -> {
                                    item { SettingTitle("直播订阅", "添加 M3U 频道列表，可选配 XMLTV 节目单。") }
                                    item { TvField(model.liveName, { model.liveName = it },
                                        "订阅名称", Modifier.fillMaxWidth()) }
                                    item { TvField(model.liveAddress, { model.liveAddress = it },
                                        "M3U 订阅 URL", Modifier.fillMaxWidth()) }
                                    item { TvField(model.liveEpg, { model.liveEpg = it },
                                        "XMLTV URL（可选）", Modifier.fillMaxWidth()) }
                                    item {
                                        GlassAction("添加直播订阅", Modifier.width(170.dp).height(41.dp),
                                            enabled = model.liveName.isNotBlank() &&
                                                model.liveAddress.isNotBlank() && !model.busy,
                                            onClick = { model.addSource(true) })
                                    }
                                    if (model.liveSources.isEmpty()) item {
                                        Text("尚无直播订阅。填写 M3U 地址后即可在直播页查看频道。",
                                            color = TvColors.Secondary, fontSize = 14.sp)
                                    }
                                    items(model.liveSources, key = { "live:${it.url}" }) { source ->
                                        Row(
                                            Modifier.fillMaxWidth().testTag("settings-live-source:${source.name}"),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(source.name, color = TvColors.Text,
                                                modifier = Modifier.weight(1f))
                                            if (model.canRemoveManualSource(source.url, live = true)) {
                                                GlassAction(model.sourceRemovalLabel(source.url, live = true),
                                                    Modifier.width(120.dp).height(35.dp)) {
                                                    model.removeSource(source.url, true)
                                                }
                                            }
                                        }
                                    }
                                }
                                SettingsTarget.SMART_PLAYBACK -> {
                                    item { SettingTitle("智能换源", "选择来源无法播放时的处理方式。") }
                                    item {
                                        GlassAction(
                                            if (model.playbackPreflightEnabled) "进入详情时检查当前集：开启"
                                            else "进入详情时检查当前集：关闭",
                                            Modifier.fillMaxWidth().height(44.dp)
                                                .testTag("settings-playback-preflight-enabled"),
                                            selected = model.playbackPreflightEnabled,
                                            onClick = { model.updatePlaybackPreflightEnabled(!model.playbackPreflightEnabled) }
                                        )
                                        Text("只读检测地址响应，不保证设备能够解码，也不会阻止立即播放。",
                                            color = TvColors.Secondary, fontSize = 13.sp, lineHeight = 20.sp)
                                    }
                                    item {
                                        val selectedLabel = when (model.smartPlaybackPreference) {
                                            SmartPlaybackPreference.AUTO -> "自动尝试其他来源"
                                            SmartPlaybackPreference.ASK -> "故障时先询问"
                                            SmartPlaybackPreference.MANUAL -> "只手动换源"
                                        }
                                        Text(
                                            "当前选择：$selectedLabel",
                                            Modifier.testTag("settings-smart-playback-current-choice"),
                                            color = TvColors.Text,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                    item {
                                        SmartPlaybackPreference.entries.forEach { preference ->
                                            val label = when (preference) {
                                                SmartPlaybackPreference.AUTO -> "自动尝试其他来源"
                                                SmartPlaybackPreference.ASK -> "故障时先询问"
                                                SmartPlaybackPreference.MANUAL -> "只手动换源"
                                            }
                                            val detail = when (preference) {
                                                SmartPlaybackPreference.AUTO -> "开始播放前自动尝试已确认对应同一集的来源；播放中只使用你确认过的来源。"
                                                SmartPlaybackPreference.ASK -> "故障时列出可能的同集来源，由你决定是否切换。"
                                                SmartPlaybackPreference.MANUAL -> "只重试当前来源；如需换源，请从详情页手动选择。"
                                            }
                                            Column(
                                                Modifier.fillMaxWidth(),
                                                verticalArrangement = Arrangement.spacedBy(7.dp)
                                            ) {
                                                GlassAction(
                                                    label,
                                                    Modifier.fillMaxWidth().height(45.dp)
                                                        .testTag("smart-playback:${preference.name.lowercase()}"),
                                                    selected = model.smartPlaybackPreference == preference
                                                ) { model.updateSmartPlaybackPreference(preference) }
                                                Text(detail, color = TvColors.Secondary,
                                                    fontSize = 13.sp, lineHeight = 19.sp)
                                            }
                                        }
                                    }
                                }
                                SettingsTarget.DISPLAY_MOTION -> {
                                    item { SettingTitle("画面与动效", "按设备能力选择材质与动态偏好。") }
                                    item {
                                        GlassAction(
                                            if (model.reducedMotion) "减少动态效果：开启" else "减少动态效果：关闭",
                                            Modifier.width(230.dp).height(44.dp),
                                            selected = model.reducedMotion,
                                            onClick = { model.updateReducedMotion(!model.reducedMotion) }
                                        )
                                    }
                                    item { Text("玻璃材质", color = TvColors.Text, fontSize = 18.sp) }
                                    item {
                                        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                            GlassQuality.entries.forEach { quality ->
                                                GlassAction(quality.title, Modifier.width(102.dp).height(40.dp),
                                                    selected = model.glassQuality == quality,
                                                    onClick = { model.updateGlassQuality(quality) })
                                            }
                                        }
                                    }
                                    item { Text("界面主题", color = TvColors.Text, fontSize = 18.sp) }
                                    item {
                                        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                            selectableVisualThemes.forEach { theme ->
                                                GlassAction(theme.title, Modifier.width(102.dp).height(40.dp),
                                                    selected = model.visualTheme == theme,
                                                    onClick = { model.updateVisualTheme(theme) })
                                            }
                                        }
                                    }
                                    item {
                                        Text("当前生效主题：${LocalTvVisual.current.theme.title}。${dev.cinematv.ui.tv.components.LocalGlassStatus.current}",
                                            color = TvColors.Secondary, fontSize = 14.sp)
                                    }
                                    item {
                                        val preference = model.tvPerformancePreference
                                        GlassAction("性能策略：${preference.title}", Modifier.width(230.dp).height(44.dp),
                                            onClick = {
                                                val choices = dev.cinematv.ui.tv.design.TvPerformancePreference.entries
                                                model.updateTvPerformancePreference(choices[(preference.ordinal + 1) % choices.size])
                                            })
                                    }
                                    item {
                                        Text("流畅高刷仅在支持时请求界面刷新率。兼容优先使用基础材质。播放时跟随系统。",
                                            color = TvColors.Secondary, fontSize = 14.sp)
                                    }
                                    item { Text("主评分来源", color = TvColors.Text, fontSize = 18.sp) }
                                    item {
                                        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                            listOf("" to "自动", "douban" to "豆瓣", "tmdb" to "TMDB")
                                                .forEach { (value, label) ->
                                                    GlassAction(label, Modifier.width(102.dp).height(40.dp),
                                                        selected = model.primaryRatingSource == value,
                                                        onClick = { model.updatePrimaryRatingSource(value) })
                                                }
                                        }
                                    }
                                    item {
                                        Text(
                                            "AUTO 依据设备与渲染状态选择材质；完整光学效果需要 Android 13 及以上。系统回落不会改写保存偏好。减少动态只停用动效。",
                                            color = TvColors.Secondary, fontSize = 13.sp, lineHeight = 21.sp
                                        )
                                    }
                                    item {
                                        GlassAction(
                                            if (model.tvFocusTabSwitch) "聚焦即切换：开启" else "聚焦即切换：关闭",
                                            Modifier.width(230.dp).height(44.dp),
                                            selected = model.tvFocusTabSwitch,
                                            onClick = { model.updateTvFocusTabSwitch(!model.tvFocusTabSwitch) }
                                        )
                                    }
                                    item { Text("仅影响精选、电影、剧集、发现和直播主栏，停稳后切换页面。",
                                        color = TvColors.Secondary, fontSize = 13.sp) }
                                }
                                SettingsTarget.LIBRARY_MANAGEMENT -> {
                                    item { SettingTitle("观看记录", "核对进度、管理本地资料；清理操作需要再次确认。") }
                                    libraryProgressReviewItems(reviews, model::open)
                                    item {
                                        GlassAction("打开片库", Modifier.width(155.dp).height(42.dp),
                                            onClick = { model.navigate(Page.LIBRARY) })
                                    }
                                }
                                SettingsTarget.RECOMMENDATIONS -> {
                                    item { SettingTitle("本地推荐", "查看推荐理由、已使用的本地信号与偏好。") }
                                    item {
                                        GlassAction(
                                            "打开推荐看板",
                                            Modifier.testTag("recommendation-dashboard-open")
                                                .focusRequester(recommendationEntry)
                                                .width(180.dp).height(42.dp)
                                        ) {
                                            recommendationWasOpened = true
                                            recommendationOpen = true
                                        }
                                    }
                                    item { Text("推荐只使用本机可见的观看与收藏信号。",
                                        color = TvColors.Secondary, fontSize = 13.sp) }
                                }
                                SettingsTarget.UPDATES -> {
                                    item { SettingTitle("更新与关于", "版本、更新通道和第三方许可信息。") }
                                    item { Text("CinemaTV · ${BuildConfig.VERSION_NAME}",
                                        color = TvColors.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold) }
                                    item { dev.cinematv.ui.update.UpdateSettings(tv = true) }
                                    item { Text("为大屏与故事而生。", color = TvColors.Text, fontSize = 22.sp) }
                                    if (model.metadataAddress.isNotBlank()) item { TmdbLogo() }
                                    item {
                                        GlassAction("TMDB 官网", Modifier.width(140.dp).height(36.dp)) {
                                            uriHandler.openUri("https://www.themoviedb.org")
                                        }
                                    }
                                    item {
                                        Text(
                                            "元数据与图像：TMDB（配置高清剧照服务后）。\nThis product uses the TMDB API but is not endorsed or certified by TMDB.\nhttps://www.themoviedb.org",
                                            color = TvColors.Secondary, fontSize = 13.sp, lineHeight = 22.sp
                                        )
                                    }
                                    item {
                                        Text(
                                            "开源组件：Kotlin、AndroidX Compose、系统 WebView、Media3、Coil、Kyant Backdrop（Apache-2.0）。CinemaTV 原创代码采用 MITNC-1.0 许可；第三方许可与修改说明随 APK 提供。\n仅添加你有权访问的服务器和内容源。",
                                            color = TvColors.Secondary, fontSize = 13.sp, lineHeight = 22.sp
                                        )
                                    }
                                }
                                SettingsTarget.DIAGNOSTICS -> {
                                    item { SettingTitle("诊断", "本机诊断日志默认关闭，不上传。") }
                                    item { dev.cinematv.ui.diagnostics.DiagnosticsSection(tv = true) }
                                }
                                SettingsTarget.SOURCE_LIST_SUBSCRIPTIONS -> Unit
                            }
                        }
                    }
                }
            }
        }
    }
}

}

@Composable
private fun SettingsTargets(
    section: NativeSettingsSection,
    selected: SettingsTarget,
    onSelect: (SettingsTarget) -> Unit,
    model: CinemaViewModel
) {
    val options = when (section) {
        NativeSettingsSection.CONNECTION -> listOf(SettingsTarget.SERVER_CONNECTION)
        NativeSettingsSection.SOURCES -> listOf(
            SettingsTarget.VOD_SOURCES, SettingsTarget.LIVE_SUBSCRIPTION,
            SettingsTarget.SOURCE_LIST_SUBSCRIPTIONS
        )
        NativeSettingsSection.PLAYBACK -> listOf(SettingsTarget.SMART_PLAYBACK)
        NativeSettingsSection.DISPLAY -> listOf(SettingsTarget.DISPLAY_MOTION)
        NativeSettingsSection.LIBRARY -> listOf(
            SettingsTarget.LIBRARY_MANAGEMENT, SettingsTarget.RECOMMENDATIONS
        )
        NativeSettingsSection.HELP -> listOf(SettingsTarget.UPDATES, SettingsTarget.DIAGNOSTICS)
    }
    if (options.size < 2) {
        Spacer(Modifier.height(4.dp))
        return
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 14.dp)
            .testTag("settings-target-navigation"),
        horizontalArrangement = Arrangement.spacedBy(9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEach { target ->
            val label = targetLabel(target)
            val legacyName = legacyTargetName(target)
            val requester = rememberFocusTarget(model, "settings-target", target.name)
            GlassAction(
                label,
                Modifier.height(39.dp).testTag("settings-section:$legacyName")
                    .focusRequester(requester),
                selected = selected == target,
                onFocus = {
                    model.focusCoordinator.remember(model.focusRoute, "settings-target", target.name)
                }
            ) { onSelect(target) }
        }
    }
}

private fun targetLabel(target: SettingsTarget): String = when (target) {
    SettingsTarget.OVERVIEW -> "概览"
    SettingsTarget.SERVER_CONNECTION -> "服务器"
    SettingsTarget.VOD_SOURCES -> "点播源"
    SettingsTarget.LIVE_SUBSCRIPTION -> "直播订阅"
    SettingsTarget.SOURCE_LIST_SUBSCRIPTIONS -> "列表订阅"
    SettingsTarget.SMART_PLAYBACK -> "智能换源"
    SettingsTarget.DISPLAY_MOTION -> "画面与动效"
    SettingsTarget.LIBRARY_MANAGEMENT -> "观看记录"
    SettingsTarget.RECOMMENDATIONS -> "推荐看板"
    SettingsTarget.UPDATES -> "更新与关于"
    SettingsTarget.DIAGNOSTICS -> "诊断"
}

private fun legacyTargetName(target: SettingsTarget): String = when (target) {
    SettingsTarget.OVERVIEW, SettingsTarget.SERVER_CONNECTION -> "connection"
    SettingsTarget.VOD_SOURCES -> "sources"
    SettingsTarget.LIVE_SUBSCRIPTION -> "live"
    SettingsTarget.SOURCE_LIST_SUBSCRIPTIONS -> "subscriptions"
    SettingsTarget.SMART_PLAYBACK -> "playback"
    SettingsTarget.DISPLAY_MOTION -> "display"
    SettingsTarget.LIBRARY_MANAGEMENT -> "library"
    SettingsTarget.RECOMMENDATIONS -> "recommendations"
    SettingsTarget.UPDATES -> "updates"
    SettingsTarget.DIAGNOSTICS -> "developer"
}

@Composable
private fun SettingTitle(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        TvText(title, style = TvType.h2, color = TvColors.Text)
        TvText(subtitle, style = TvType.caption, color = TvColors.Secondary)
    }
}
