package dev.cinematv.ui.tv.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.background
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import dev.cinematv.CinemaViewModel
import dev.cinematv.Page
import dev.cinematv.ui.icons.CinemaSymbol
import dev.cinematv.ui.shared.CinemaBrandStartup
import dev.cinematv.ui.shared.openSettingsTask
import dev.cinematv.domain.navigation.SettingsTarget
import dev.cinematv.ui.tv.design.*
import dev.cinematv.ui.tv.focus.*
import dev.cinematv.ui.typography.CinemaTvText as Text
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val MAIN_TABS = listOf("精选" to Page.HOME, "电影" to Page.MOVIES, "剧集" to Page.SERIES,
    "发现" to Page.EXPLORE, "直播" to Page.LIVE)
private val NAV_ICONS = listOf(
    Triple("搜索", CinemaSymbol.Search, Page.SEARCH),
    Triple("片库", CinemaSymbol.Library, Page.LIBRARY),
)

@Composable
fun FloatingNavigation(model: CinemaViewModel, onFocusWithin: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val layout = LocalTvLayout.current
    val navigationDown = LocalTvNavigationDown.current
    val tabSwitch = LocalTvTabFocusSwitch.current
    val content = rememberUpdatedState(LocalContentFocus.current)
    val scope = rememberCoroutineScope()
    var pressedTab by remember { mutableIntStateOf(-1) }
    var boundaryIndex by remember { mutableStateOf<Int?>(null) }
    fun boundaryFocus(index: Int, focused: Boolean) {
        if (focused) boundaryIndex = index else if (boundaryIndex == index) boundaryIndex = null
    }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(windowFocused, model.tvFocusTabSwitch) { tabSwitch?.cancel(); pressedTab = -1 }
    fun enterTab(index: Int) {
        tabSwitch?.cancel()
        val generation = tabSwitch?.generation
        val destination = MAIN_TABS.getOrNull(index)?.second ?: return
        if (model.page != destination) model.navigate(destination)
        scope.launch {
            // The destination's Down relay may be installed during composition.
            withFrameNanos { }
            withFrameNanos { }
            fun current() = model.page == destination && tabSwitch?.focused == index &&
                tabSwitch?.generation == generation
            if (!current()) return@launch
            if (!navigationDown.handle()) awaitFocus(content.value) {
                current()
            }
        }
    }
    fun settle(delta: Int, index: Int?) {
        val selected = MAIN_TABS.indexOfFirst { it.second == model.section }
        tabSwitch?.keyUp(index, delta, selected)
        val generation = tabSwitch?.generation ?: return
        if (tabSwitch.pending != null) scope.launch {
            delay(160)
            val currentSelected = MAIN_TABS.indexOfFirst { it.second == model.section }
            val target = tabSwitch.take(generation, tabSwitch.focused, currentSelected)
            if (target != null) model.navigate(MAIN_TABS[target].second)
        }
    }
    Row(modifier.fillMaxWidth().padding(horizontal = layout.gutter)
        .onFocusChanged { onFocusWithin(it.hasFocus) }
        // The page decides where Down lands: HOME rows may be off-screen and need the
        // parent column prepared before focus. Consume only when the page accepted it;
        // otherwise the existing focusProperties { down = content } path stays intact.
        .onPreviewKeyEvent { event ->
            val index = tabSwitch?.focused ?: boundaryIndex
            if (event.type == KeyEventType.KeyDown && event.key != Key.DirectionCenter && event.key != Key.Enter) {
                pressedTab = -1
            }
            if (model.tvFocusTabSwitch && event.key == Key.Back && event.type == KeyEventType.KeyDown) {
                tabSwitch?.backDown()
            }
            if (model.tvFocusTabSwitch && tabSwitch != null && index != null && windowFocused) {
                val delta = when (event.key) {
                    Key.DirectionLeft -> -1
                    Key.DirectionRight -> 1
                    else -> 0
                }
                when {
                    delta != 0 && (index in MAIN_TABS.indices || index == -1 && delta == 1 ||
                        index == MAIN_TABS.size && delta == -1) -> {
                        if (event.type == KeyEventType.KeyDown) {
                            tabSwitch.keyDown(index, delta)
                            val generation = tabSwitch.generation
                            // Some remotes omit KeyUp. Bound the wait after the last repeat.
                            scope.launch {
                                delay(350)
                                if (tabSwitch.generation == generation) settle(delta, tabSwitch.focused)
                            }
                        }
                        if (event.type == KeyEventType.KeyUp) settle(delta, index)
                        // Let Compose perform the actual directional focus traversal.
                        false
                    }
                    index in MAIN_TABS.indices && event.key == Key.DirectionDown -> {
                        if (event.type == KeyEventType.KeyDown) enterTab(index)
                        true
                    }
                    index in MAIN_TABS.indices && (event.key == Key.DirectionCenter || event.key == Key.Enter) -> {
                        if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                            tabSwitch.cancel()
                            pressedTab = index
                        }
                        if (event.type == KeyEventType.KeyUp) {
                            val activate = pressedTab == index
                            pressedTab = -1
                            if (activate) enterTab(index)
                        }
                        true
                    }
                    else -> {
                        if (event.type == KeyEventType.KeyDown && event.key != Key.Back) tabSwitch.cancel()
                        false
                    }
                }
            } else event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown &&
                navigationDown.handle()
        }
        .focusGroup(),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        CinemaBrandStartup(Modifier.width(120.dp).height(29.dp))
        NavSettingsAction(model) { boundaryFocus(-1, it) }
        MainNavigationTabs(model, ::enterTab) { pressedTab = -1 }
        Row(Modifier.width(84.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            NAV_ICONS.forEach { (label, symbol, destination) ->
                NavIcon(label, symbol, model, destination) { focused ->
                    if (destination == Page.SEARCH) boundaryFocus(MAIN_TABS.size, focused)
                }
            }
        }
    }
}

@Composable
private fun MainNavigationTabs(model: CinemaViewModel, enterTab: (Int) -> Unit, onBlur: () -> Unit) {
    val entries = MAIN_TABS
    val selected = entries.indexOfFirst { it.second == model.section }
    val navigation = LocalNavigationFocus.current
    val content = LocalContentFocus.current
    val effects = LocalTvEffects.current
    val tabSwitch = LocalTvTabFocusSwitch.current
    var focusedIndex by remember { mutableStateOf<Int?>(null) }
    var hadFocus by remember { mutableStateOf(false) }
    val target = (focusedIndex ?: selected.coerceAtLeast(0)).toFloat()
    val position = remember { Animatable(selected.coerceAtLeast(0).toFloat()) }
    var lensVelocity by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(target, effects.reducedMotion) {
        if (effects.reducedMotion) { position.snapTo(target); lensVelocity = 0f }
        else {
            position.animateTo(target, spring(.68f, 300f)) { lensVelocity = velocity }
            lensVelocity = 0f
        }
    }
    val source = currentProductionGlassScene()
    val containerScene = rememberProductionGlassScene(source != null && effects.glass == GlassQuality.ENHANCED)
    val combined = if (source != null && containerScene != null)
        rememberCombinedBackdrop(source.backdrop, containerScene.backdrop) else null
    val itemWidth = 58.dp
    val itemPx = with(LocalDensity.current) { itemWidth.toPx() }
    Box(Modifier.width(itemWidth * entries.size + 8.dp).height(44.dp).testTag("tv-main-navigation")
        .onFocusChanged {
            if (hadFocus && !it.hasFocus) { tabSwitch?.blur(); onBlur() }
            hadFocus = it.hasFocus
        }.focusGroup()) {
        // Source graph: scene -> glass container -> lens -> crisp foreground labels.
        Box(Modifier.matchParentSize().recordProductionGlass(containerScene)
            .cinemaGlassMaterial(radius = 22.dp, dense = true, role = TvGlassRole.NAVIGATION))
        if (selected >= 0 || focusedIndex != null) Box(Modifier.padding(4.dp).offset { IntOffset((position.value * itemPx).roundToInt(), 0) }
            .width(itemWidth).height(36.dp).cinemaNavigationLens(combined) {
                val squash = if (effects.reducedMotion) 0f else (abs(lensVelocity) * .016f).coerceAtMost(.12f)
                scaleX = 1f + squash; scaleY = 1f - squash * .6f
            })
        Row(Modifier.fillMaxSize().padding(4.dp)) {
            entries.forEachIndexed { index, (label, destination) ->
                val interactions = remember { MutableInteractionSource() }
                Box(Modifier.width(itemWidth).fillMaxHeight()
                    .drawBehind {
                        if (index == focusedIndex) {
                            val outer = 1.dp.toPx()
                            val inset = 3.dp.toPx()
                            drawRoundRect(TvColors.Background, Offset(outer, outer),
                                Size(size.width - 2 * outer, size.height - 2 * outer),
                                CornerRadius(16.dp.toPx()), style = Stroke(3.dp.toPx()))
                            drawRoundRect(TvColors.Text, Offset(inset, inset),
                                Size(size.width - 2 * inset, size.height - 2 * inset),
                                CornerRadius(13.dp.toPx()), style = Stroke(1.dp.toPx()))
                        }
                    }
                    .then(if (index == selected) Modifier.focusRequester(navigation) else Modifier)
                    .focusProperties { canFocus = true; down = content }
                    .onFocusChanged {
                        if (it.isFocused) { focusedIndex = index; tabSwitch?.focus(index) }
                        else if (focusedIndex == index) focusedIndex = null
                    }
                    .selectable(index == selected, interactions, indication = null, role = Role.Tab) {
                        if (model.tvFocusTabSwitch) enterTab(index) else model.navigate(destination)
                    }
                    .testTag("tv-main-tab:${destination.name}"),
                    contentAlignment = Alignment.Center) {
                    Text(label, color = if (index == selected || index == focusedIndex) Color.White else TvColors.Accent,
                        fontSize = 14.sp, maxLines = 1)
                    if (index == selected) Box(Modifier.align(Alignment.BottomCenter).width(14.dp).height(2.dp)
                        .background(TvColors.Accent))
                }
            }
        }
    }
}

@Composable
private fun NavIcon(label: String, icon: CinemaSymbol, model: CinemaViewModel, destination: Page,
    onFocus: (Boolean) -> Unit) {
    val selected = model.section == destination
    val navigation = LocalNavigationFocus.current
    val content = LocalContentFocus.current
    Box(contentAlignment = Alignment.Center) {
        GlassAction("", Modifier.size(39.dp).semantics { contentDescription = "打开$label" }
            .onFocusChanged { onFocus(it.isFocused) }
            .then(if (selected) Modifier.focusRequester(navigation) else Modifier)
            .focusProperties { canFocus = true; down = content }, selected = selected, icon = icon,
            role = TvGlassRole.NAVIGATION) { model.navigate(destination) }
    }
}


@Composable
private fun NavSettingsAction(model: CinemaViewModel, onFocus: (Boolean) -> Unit) {
    val selected = model.page == Page.SETTINGS
    val navigation = LocalNavigationFocus.current
    val content = LocalContentFocus.current
    GlassAction(
        "\u8bbe\u7f6e",
        Modifier.width(82.dp).height(39.dp)
            .onFocusChanged { onFocus(it.isFocused) }
            .semantics { contentDescription = "打开设置" }
            .then(if (selected) Modifier.focusRequester(navigation) else Modifier)
            .focusProperties { canFocus = true; down = content }
            .testTag("tv-settings-action"),
        selected = selected,
        icon = CinemaSymbol.Settings,
        role = TvGlassRole.NAVIGATION
    ) {
        model.openSettingsTask(SettingsTarget.SERVER_CONNECTION)
    }
}
