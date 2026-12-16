package dev.cinematv.ui.tv.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.focusGroup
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
    Row(modifier.fillMaxWidth().padding(horizontal = layout.gutter)
        .onFocusChanged { onFocusWithin(it.hasFocus) }
        // The page decides where Down lands: HOME rows may be off-screen and need the
        // parent column prepared before focus. Consume only when the page accepted it;
        // otherwise the existing focusProperties { down = content } path stays intact.
        .onPreviewKeyEvent { event ->
            event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown &&
                navigationDown.handle()
        }
        .focusGroup(),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        CinemaBrandStartup(Modifier.width(120.dp).height(29.dp))
        NavSettingsAction(model)
        MainNavigationTabs(model)
        Row(Modifier.width(84.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            NAV_ICONS.forEach { (label, symbol, destination) ->
                NavIcon(label, symbol, model, destination)
            }
        }
    }
}

@Composable
private fun MainNavigationTabs(model: CinemaViewModel) {
    val entries = MAIN_TABS
    val selected = entries.indexOfFirst { it.second == model.section }
    val navigation = LocalNavigationFocus.current
    val content = LocalContentFocus.current
    val effects = LocalTvEffects.current
    var focusedIndex by remember { mutableStateOf<Int?>(null) }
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
    Box(Modifier.width(itemWidth * entries.size + 8.dp).height(44.dp).testTag("tv-main-navigation")) {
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
                    .then(if (index == selected) Modifier.focusRequester(navigation) else Modifier)
                    .focusProperties { canFocus = true; down = content }
                    .onFocusChanged { if (it.isFocused) focusedIndex = index else if (focusedIndex == index) focusedIndex = null }
                    .selectable(index == selected, interactions, indication = null, role = Role.Tab) { model.navigate(destination) },
                    contentAlignment = Alignment.Center) {
                    Text(label, color = if (index == selected || index == focusedIndex) Color.White else TvColors.Accent,
                        fontSize = 14.sp, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun NavIcon(label: String, icon: CinemaSymbol, model: CinemaViewModel, destination: Page) {
    val selected = model.section == destination
    val navigation = LocalNavigationFocus.current
    val content = LocalContentFocus.current
    Box(contentAlignment = Alignment.Center) {
        GlassAction("", Modifier.size(39.dp).semantics { contentDescription = "打开$label" }
            .then(if (selected) Modifier.focusRequester(navigation) else Modifier)
            .focusProperties { canFocus = true; down = content }, selected = selected, icon = icon,
            role = TvGlassRole.NAVIGATION) { model.navigate(destination) }
    }
}


@Composable
private fun NavSettingsAction(model: CinemaViewModel) {
    val selected = model.page == Page.SETTINGS
    val navigation = LocalNavigationFocus.current
    val content = LocalContentFocus.current
    GlassAction(
        "\u8bbe\u7f6e",
        Modifier.width(82.dp).height(39.dp)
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
