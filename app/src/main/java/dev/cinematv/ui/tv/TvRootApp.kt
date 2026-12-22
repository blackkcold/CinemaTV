package dev.cinematv.ui.tv

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cinematv.ui.typography.CinemaTvText as Text
import dev.cinematv.CinemaViewModel
import dev.cinematv.Page
import dev.cinematv.isUsable
import dev.cinematv.domain.navigation.SettingsReturnAnchor
import dev.cinematv.perf.LocalPerfProbePage
import dev.cinematv.perf.NativePerfProbe
import dev.cinematv.ui.*
import dev.cinematv.ui.shared.presentationKey
import dev.cinematv.ui.tv.components.*
import dev.cinematv.ui.tv.design.*
import dev.cinematv.ui.tv.focus.*
import dev.cinematv.ui.tv.motion.PosterMotionProvider
import dev.cinematv.ui.tv.pages.*
import dev.cinematv.data.MediaItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val HOME_EXIT_CONFIRMATION_MS = 2_200L
private const val HOME_EXIT_CONFIRMATION_COPY = "再按一次返回退出"

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TvRootApp(model: CinemaViewModel, onSceneDecoded: (String?) -> Unit = {}) {
    val compatibility = model.tvPerformancePreference == TvPerformancePreference.COMPATIBLE
    CinemaTvTheme(model.reducedMotion, if (compatibility) GlassQuality.BASIC else model.glassQuality, model.visualTheme) {
      TvRefreshPreferenceEffect(model.tvPerformancePreference, model.page == Page.PLAYER)
      PosterMotionProvider(resetKey = model.focusRoute) { posterInput ->
        val keyboard = LocalSoftwareKeyboardController.current
        val basicBackdrop = LocalTvEffects.current.glass == GlassQuality.BASIC
        // Keep at most one HOME still while a detail or player route is open. A different
        // server, connection state, or basic tier discards the retained painter.
        val homeBackdrop = remember(model.serverAddress, model.connectionState.isUsable, basicBackdrop) {
            BackdropState()
        }
        val routeBackdrop = remember(model.serverAddress, model.connectionState.isUsable, basicBackdrop) {
            BackdropState()
        }
        // Retain only the last successful home still in addition to the active scene.
        LaunchedEffect(model.page == Page.PLAYER, routeBackdrop) {
            if (model.page == Page.PLAYER) routeBackdrop.decoded = null
        }
        val appContext = LocalContext.current.applicationContext
        val currentPage by rememberUpdatedState(model.page)
        DisposableEffect(appContext, homeBackdrop, routeBackdrop) {
            val callbacks = object : android.content.ComponentCallbacks2 {
                override fun onConfigurationChanged(newConfig: android.content.res.Configuration) = Unit
                override fun onLowMemory() {
                    if (currentPage != Page.HOME) homeBackdrop.decoded = null
                    if (currentPage == Page.PLAYER) routeBackdrop.decoded = null
                }
                override fun onTrimMemory(level: Int) {
                    if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) onLowMemory()
                }
            }
            appContext.registerComponentCallbacks(callbacks)
            onDispose { appContext.unregisterComponentCallbacks(callbacks) }
        }
        val tabFocusSwitch = remember { TvTabFocusSwitch() }
        val navigation = remember { FocusRequester() }
        val rootScope = rememberCoroutineScope()
        fun cancelPendingTabSwitch(): Boolean {
            if (!model.tvFocusTabSwitch || !tabFocusSwitch.consumeBack()) return false
            val generation = tabFocusSwitch.generation
            rootScope.launch {
                awaitFocus(navigation) { generation == tabFocusSwitch.generation }
            }
            return true
        }
        val imeVisible = WindowInsets.isImeVisible
        // Keep ownership in the persistent root: a restored Search editor can
        // finish showing its IME after that route has already been disposed.
        // Do not clear focus here; destination D-pad restoration owns focus.
        LaunchedEffect(model.page, imeVisible) {
            if (shouldHideTvIme(model.page, imeVisible)) keyboard?.hide()
        }
        // The one route owner. HOME with no local state needs a second Back: the first
        // arms the exit, the second leaves. Dialogs and the player own their local Back
        // windows/handlers.
        BackHandler(enabled = model.page != Page.HOME || imeVisible) {
            if (!cancelPendingTabSwitch()) {
                tabFocusSwitch.cancel()
                if (imeVisible) keyboard?.hide() else model.back()
            }
        }
        val activity = LocalActivity.current
        var homeExitArmed by remember { mutableStateOf(false) }
        LaunchedEffect(model.page) { if (model.page != Page.HOME) homeExitArmed = false }
        LaunchedEffect(homeExitArmed) {
            if (homeExitArmed) {
                delay(HOME_EXIT_CONFIRMATION_MS)
                homeExitArmed = false
            }
        }
        BackHandler(enabled = model.page == Page.HOME && !imeVisible) {
            if (cancelPendingTabSwitch()) return@BackHandler
            tabFocusSwitch.cancel()
            if (homeExitArmed) {
                homeExitArmed = false
                activity?.finish()
            } else {
                homeExitArmed = true
            }
        }
        val savedPages = rememberSaveableStateHolder()
        var recentDetailRouteStates by rememberSaveable { mutableStateOf(emptyList<String>()) }
        LaunchedEffect(model.focusRoute, savedPages, model.focusCoordinator) {
            val update = retainRecentDetailRoute(recentDetailRouteStates, model.focusRoute)
            if (update.retained != recentDetailRouteStates) recentDetailRouteStates = update.retained
            update.evicted.forEach { staleRoute ->
                savedPages.removeState(staleRoute)
                model.focusCoordinator.forget(staleRoute)
            }
        }
        val registry = remember { TvFocusRegistry() }
        val navigationDown = remember { TvNavigationDownRelay() }
        val searchChrome = remember { TvSearchChromeState() }
        var homeHeroItem by remember(model) { mutableStateOf<MediaItem?>(null) }
        var homeHeroHasFocus by remember(model) { mutableStateOf(false) }
        val content = remember(model.focusRoute) { FocusRequester() }
        val navigationFocusOwner = remember(model, searchChrome) {
            TvNavigationFocusOwner {
                model.page !in listOf(Page.DETAIL, Page.PLAYER, Page.SETTINGS) &&
                    // While SEARCH browses results, the navigation must not exist at all:
                    // hidden means unreachable, not transparent.
                    !(model.page == Page.SEARCH && searchChrome.browsing)
            }
        }
        val focusObserver = LocalTvFocusOwnerObserver.current
        // Measurement lane only: a volatile read in production, the applied-state timeline
        // for the acceptance run. See NativePerfProbe.
        val perfFocusKey = (model.selected ?: model.focused)?.presentationKey
        SideEffect {
            focusObserver?.invoke(navigationFocusOwner)
            NativePerfProbe.record(model.page.name, perfFocusKey)
        }
        var navigationHasFocus by remember { mutableStateOf(false) }
        val glassScene = rememberProductionGlassScene(model.page != Page.PLAYER)
        val artworkItems = remember(model.featured, model.tvShows) { model.featured + model.tvShows }
        val showNav = navigationFocusOwner.available
        LaunchedEffect(showNav) { if (!showNav) { navigationFocusOwner.update(false); navigationHasFocus = false } }
        LaunchedEffect(model.page) { if (model.page != Page.HOME) homeHeroHasFocus = false }
        // The SEARCH page only publishes an intent; the root decides when it stops being valid.
        // DETAIL/PLAYER are SEARCH's own children: keeping Browsing across them stops the
        // return from flashing the expanded header. Any other route clears it immediately,
        // so a DETAIL opened from HOME never inherits a stale search state.
        LaunchedEffect(model.page, model.section) {
            val keepsSearchChrome = model.page == Page.SEARCH ||
                (model.page in listOf(Page.DETAIL, Page.PLAYER) && model.section == Page.SEARCH) ||
                (model.page == Page.SETTINGS &&
                    model.settingsDestination.returnAnchor == SettingsReturnAnchor.SEARCH)
            if (!keepsSearchChrome) {
                searchChrome.reset()
                // Browsing intent and its focus bookmark are one visit's state: the page
                // cannot tell "returned from DETAIL" from "entered from LIVE" on its own,
                // because both arrive with browsing = false. Dropping the bookmark here is
                // what keeps the two apart — a child return keeps it (the return restores
                // the opened result), every other route ends the visit (the next entry is a
                // fresh no-bookmark entry and lands on the query field).
                model.focusCoordinator.forget(Page.SEARCH.name)
            }
        }
        CompositionLocalProvider(LocalTvFocusRegistry provides registry, LocalNavigationFocus provides navigation,
            LocalContentFocus provides content, LocalNavigationHasFocus provides (navigationHasFocus && showNav),
            LocalNavigationFocusOwner provides navigationFocusOwner,
            LocalTvTabFocusSwitch provides tabFocusSwitch,
            LocalTvContentFocusOwner provides navigationFocusOwner,
            LocalTvNavigationDown provides navigationDown,
            LocalTvSearchChrome provides searchChrome,
            LocalProductionGlassScene provides glassScene,
            LocalPerfProbePage provides model.page.name) {
            val layout = LocalTvLayout.current
            val currentHomeArtwork = remember(model.page, model.featured, model.tvShows,
                model.discovery.items, model.libraryVersion) {
                if (model.page != Page.HOME) emptyList() else
                    (model.featured + model.tvShows + model.discovery.items + model.continueWatching())
                        .distinctBy { it.presentationKey }
            }
            val homeArtworkKeys = remember(currentHomeArtwork) {
                currentHomeArtwork.mapTo(HashSet()) { it.presentationKey }
            }
            val currentFocusedHomeItem = model.focused?.takeIf { it.presentationKey in homeArtworkKeys }
            val currentHeroItem = homeHeroItem?.takeIf { it.presentationKey in homeArtworkKeys }
            val homeBackdropItem = when {
                homeHeroHasFocus -> currentHeroItem ?: currentHomeArtwork.firstOrNull()
                currentFocusedHomeItem != null -> currentFocusedHomeItem
                else -> currentHeroItem ?: currentHomeArtwork.firstOrNull()
            }
            if (model.page != Page.PLAYER) ArtworkPrefetch(artworkItems, model.focused)
            Box(Modifier.fillMaxSize().testTag("tv-root").then(posterInput).background(TvColors.Background)) {
                if (model.page != Page.PLAYER) BackdropLayer(
                    when (model.page) {
                        Page.DETAIL -> model.selected
                        Page.HOME -> homeBackdropItem
                        else -> model.focused ?: model.featured.firstOrNull()
                    },
                    modifier = Modifier.recordProductionGlass(glassScene),
                    denseText = model.page != Page.HOME,
                    backdropState = routeBackdrop,
                    cachedBackdrop = if (model.page == Page.HOME && !basicBackdrop) homeBackdrop else null,
                ) { onSceneDecoded(it) }
                savedPages.SaveableStateProvider(model.focusRoute) {
                  key(model.focusRoute) {
                    when (model.page) {
                        Page.HOME -> HomeScreen(model,
                            onHeroItemChanged = { homeHeroItem = it },
                            onHeroFocusChanged = { homeHeroHasFocus = it })
                        Page.EXPLORE -> ExploreScreen(model)
                        Page.MOVIES -> CatalogScreen(model, false)
                        Page.SERIES -> CatalogScreen(model, true)
                        Page.SEARCH -> SearchScreen(model)
                        Page.DETAIL -> DetailScreen(model)
                        Page.PLAYER -> TvPlayerPage(model)
                        Page.LIVE -> LiveScreen(model)
                        Page.LIBRARY -> LibraryScreen(model)
                        Page.SETTINGS -> SettingsScreen(model)
                    }
                }
                }
                if (showNav) CompositionLocalProvider(LocalTvContentFocusOwner provides null) {
                    FloatingNavigation(model, {
                        navigationFocusOwner.update(it)
                        navigationHasFocus = it
                        if (it) homeExitArmed = false
                    }, Modifier.align(Alignment.TopCenter).padding(top = layout.navigationTop))
                }
                if (model.message.isNotBlank() && model.page != Page.PLAYER && !homeExitArmed) {
                    if (model.page == Page.DETAIL) {
                        // Keep the notice in the return-button band. The bounded height leaves
                        // the title below it and the episode controls free of the bottom overlay.
                        val width = minOf(480.dp, (layout.width - layout.gutter * 2 - 128.dp).coerceAtLeast(1.dp))
                        Box(Modifier.align(Alignment.TopEnd).padding(end = layout.gutter, top = 8.dp)
                            .widthIn(max = width).heightIn(min = 40.dp, max = 56.dp)
                            .testTag("detail-transient-notice")
                            .background(TvColors.Surface.copy(alpha = .96f), RoundedCornerShape(15.dp))
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                            contentAlignment = Alignment.CenterStart) {
                            Text(model.message, color = TvColors.Text, fontSize = 14.sp, lineHeight = 16.sp,
                                maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                    } else {
                        Text(model.message, color = TvColors.Text, fontSize = 14.sp, maxLines = 3,
                            modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = layout.gutter, vertical = 12.dp)
                                .background(TvColors.Surface.copy(alpha = .96f), RoundedCornerShape(15.dp)).padding(horizontal = 22.dp, vertical = 12.dp))
                    }
                    LaunchedEffect(model.message) { kotlinx.coroutines.delay(5500); model.dismissMessage() }
                }
                if (homeExitArmed && model.page == Page.HOME) {
                    Text(HOME_EXIT_CONFIRMATION_COPY, color = TvColors.Text, fontSize = 14.sp, maxLines = 1,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = layout.gutter, vertical = 12.dp)
                            .background(TvColors.Surface.copy(alpha = .96f), RoundedCornerShape(15.dp))
                            .padding(horizontal = 22.dp, vertical = 12.dp).testTag("home-exit-confirmation"))
                }
            }
        }
      }
    }
}
