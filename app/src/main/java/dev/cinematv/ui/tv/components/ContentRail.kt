package dev.cinematv.ui.tv.components

import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cinematv.ui.typography.CinemaTvText as Text
import dev.cinematv.CinemaViewModel
import dev.cinematv.BuildConfig
import dev.cinematv.data.MediaItem
import dev.cinematv.ui.shared.presentationKey
import dev.cinematv.ui.shared.watchProgress
import dev.cinematv.ui.tv.design.*
import dev.cinematv.ui.tv.focus.*

@Composable
fun ContentRail(title: String, items: List<MediaItem>, model: CinemaViewModel, portrait: Boolean = false, continueWatching: Boolean = false, historyEntries: Boolean = false, entryRequester: FocusRequester? = null, action: (@Composable () -> Unit)? = null,
    cardWidth: Dp? = null,
    onRailFocusChanged: ((Boolean) -> Unit)? = null,
    /** The currently focused card; emitted at focus transfer without waiting for artwork debounce. */
    onFocusedItemChanged: ((MediaItem) -> Unit)? = null,
    /** Stable semantic key for bookmarks; the title is display copy and may change. */
    regionKey: String? = null,
    /**
     * Asked only from a focused card, only for Up/Down. Return `true` to consume the key.
     * Navigating to an off-screen row needs the parent column prepared first, so the page
     * decides; any other owner keeps its key when this returns `false`.
     */
    onVerticalMove: ((Int) -> Boolean)? = null) {
    if (items.isEmpty()) return
    val layout = LocalTvLayout.current
    val region = regionKey ?: "rail:$title"
    val state = rememberTvListState(model, region)
    val scope = rememberCoroutineScope()
    val registry = LocalTvFocusRegistry.current
    val effects = LocalTvEffects.current
    val route = model.focusRoute
    val focusOwner = LocalNavigationFocusOwner.current
    val navigationHasFocus by rememberUpdatedState(LocalNavigationHasFocus.current)
    val saved = remember { model.focusCoordinator.restore(model.focusRoute, region) }
    // `presentationKey` is derived only from `MediaItem` constructor fields (id, source url,
    // media type), so an equal list always yields equal keys: caching cannot go stale when the
    // data changes. The list itself stays the cache key, never the rail title or route.
    val itemKeys = remember(items) { items.map { it.presentationKey } }
    val currentKeys by rememberUpdatedState(itemKeys)
    RegisterLazyFocusRegion(model, region, state, itemKeys)
    var activeKey by remember { mutableStateOf(saved ?: itemKeys.first()) }
    val traversal = remember(route, region) { RailFocusTraversal(activeKey) }
    val active = itemKeys.indexOf(activeKey).coerceAtLeast(0)
    var movement by remember { mutableStateOf<Job?>(null) }
    val rowVisibility = remember { BringIntoViewRequester() }
    var rowSize by remember { mutableStateOf(IntSize.Zero) }
    var focusedKey by remember(route, region) { mutableStateOf<String?>(null) }
    var visibilityJob by remember { mutableStateOf<Job?>(null) }
    val railHasFocus = focusedKey != null && focusedKey in itemKeys
    fun visibilityTrace(event: String) {
        // Debug-only passive diagnostics. No frame observer, state mutation,
        // focus request, or scroll command is introduced by this trace.
        if (BuildConfig.DEBUG) Log.d("CinemaTVRailVisibility",
            "uptime=${SystemClock.uptimeMillis()} event=$event route=$route currentRoute=${model.focusRoute} " +
                "region=$region focused=$focusedKey nav=${focusOwner?.hasFocus ?: navigationHasFocus} " +
                "rowSize=$rowSize requestActive=${visibilityJob?.isActive == true} owner=${focusOwner?.snapshot()}")
    }
    LaunchedEffect(route, railHasFocus, effects.reducedMotion, rowSize, navigationHasFocus) {
        if (railHasFocus && focusedKey != null && focusedKey in currentKeys &&
            !(focusOwner?.hasFocus ?: navigationHasFocus) && rowSize.height > 0 && model.focusRoute == route) {
            val job = currentCoroutineContext().job
            visibilityJob = job
            visibilityTrace("request-start")
            try {
                // The caller modifier is outside LazyRow's horizontal scroller.
                // Reveal this whole row (including its existing 15dp padding)
                // in the parent column, without changing the horizontal anchor.
                // A still-focused card can grow when Reduce Motion is disabled,
                // even though the focusable's automatic request does not rerun.
                // Request once, not on animated bounds/position updates. For a
                // row taller than its viewport, Foundation uses maximum visible
                // bounds; never retry an impossible full-height fit.
                rowVisibility.bringIntoView()
            } finally {
                visibilityTrace(if (job.isActive) "request-finished" else "request-cancelled")
                if (visibilityJob === job) visibilityJob = null
            }
        }
    }
    fun cancelMovement() {
        traversal.cancel(activeKey)
        movement?.cancel()
    }
    LaunchedEffect(route, itemKeys) {
        // A recommendation refresh must not finish a queued move to an index
        // that now represents a different movie.
        cancelMovement()
    }
    Column(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = layout.gutter, end = layout.gutter, bottom = 4.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(title, color = TvColors.Text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f))
            action?.invoke()
        }
        LazyRow(state = state, modifier = Modifier.fillMaxWidth()
                .bringIntoViewRequester(rowVisibility)
                .onSizeChanged { rowSize = it }
                .onFocusChanged { onRailFocusChanged?.invoke(it.hasFocus) }
                .focusRestorer(),
            contentPadding = PaddingValues(horizontal = layout.gutter, vertical = 15.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            items(items.size, key = { items[it].presentationKey }) { index ->
                val item = items[index]
                val target = rememberFocusTarget(model, region, item.presentationKey)
                val detailsTarget = remember(region, item.presentationKey) { FocusRequester() }
                var detailsFocused by remember(route, region, item.presentationKey) { mutableStateOf(false) }
                var cardFocused by remember(route, region, item.presentationKey) { mutableStateOf(false) }
                val showDetailsAction = continueWatching && (cardFocused || detailsFocused)
                FocusMediaCard(item, onFocus = {
                    cardFocused = true
                    onFocusedItemChanged?.invoke(item)
                    activeKey = item.presentationKey
                    detailsFocused = false
                    if (!traversal.requestingFocus) cancelMovement()
                    model.onMediaFocus(item, region, index)
                }, onClick = {
                    if (!continueWatching || !model.resumeContinueWatching(item)) model.open(item)
                },
                    portrait = portrait, continueWatching = continueWatching,
                    modifier = Modifier.focusRequester(target)
                        .then(if (continueWatching) Modifier.focusProperties { down = detailsTarget } else Modifier)
                        .then(if (entryRequester != null && index == active) Modifier.focusRequester(entryRequester) else Modifier)
                        .cancelRelocationOnFocusLoss()
                        .onFocusChanged { focus ->
                            cardFocused = focus.isFocused
                            if (focus.isFocused) {
                                focusedKey = item.presentationKey
                                visibilityTrace("focus-enter")
                            }
                            else if (focusedKey == item.presentationKey) {
                                focusedKey = null
                                visibilityTrace("focus-leave")
                                // Let this synchronous focus transaction finish:
                                // a different card in this row still owns the same
                                // vertical request, but navigation/another row does not.
                                scope.launch {
                                    yield()
                                    if (focusedKey == null) {
                                        visibilityTrace("cancel-after-focus-transaction")
                                        visibilityJob?.cancel()
                                    }
                                }
                            }
                        }
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) false
                            else if (event.key == Key.DirectionUp || event.key == Key.DirectionDown) {
                                // The page owns the vertical ladder: it may need to scroll the
                                // parent column and compose the destination row before a focus
                                // target exists. Only consume the key when it accepted it.
                                cancelMovement()
                                visibilityTrace("vertical-key:${event.key}")
                                visibilityJob?.cancel()
                                when {
                                    continueWatching && event.key == Key.DirectionDown && !detailsFocused ->
                                        runCatching { detailsTarget.requestFocus() }.getOrDefault(false) ||
                                            onVerticalMove?.invoke(1) == true
                                    continueWatching && event.key == Key.DirectionUp && detailsFocused -> false
                                    else -> onVerticalMove?.invoke(if (event.key == Key.DirectionUp) -1 else 1) == true
                                }
                            }
                            else if (event.key !in listOf(Key.DirectionLeft, Key.DirectionRight)) {
                                // Vertical navigation, activation and Back retain their
                                // existing owners, but invalidate an unfinished move.
                                cancelMovement()
                                visibilityTrace("cancel-key:${event.key}")
                                visibilityJob?.cancel()
                                false
                            }
                            else {
                                val move = traversal.move(currentKeys, activeKey,
                                    if (event.key == Key.DirectionRight) 1 else -1)
                                if (move != null) {
                                    movement?.cancel()
                                    fun ownership() = FocusRestorationGuard(route, model.focusCoordinator.last(route),
                                        focusOwner, focusOwner?.hasFocus ?: navigationHasFocus)
                                    var guard = ownership()
                                    val isCurrent = {
                                        traversal.isCurrent(move, currentKeys) &&
                                            guard.isCurrent(model.focusRoute, model.focusCoordinator.last(route),
                                                focusOwner?.hasFocus ?: navigationHasFocus)
                                    }
                                    val request = {
                                        if (!isCurrent()) false else traversal.requestFocus {
                                            registry.request(route, region, move.targetKey)
                                        }.also { granted -> if (granted) guard = ownership() }
                                    }
                                    val visible = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == move.targetKey }
                                    val needsScroll = visible == null || visible.offset < state.layoutInfo.viewportStartOffset ||
                                        visible.offset + visible.size > state.layoutInfo.viewportEndOffset
                                    // The native event transfers attached focus now, before
                                    // launching a coroutine or awaiting animation/frames.
                                    val transferred = request()
                                    if (transferred && !needsScroll) traversal.finish(move, activeKey)
                                    else movement = scope.launch {
                                        try {
                                            coroutineScope {
                                                val scroll = if (needsScroll) launch {
                                                    if (isCurrent()) {
                                                        val anchor = currentKeys.indexOf(move.anchorKey)
                                                        if (anchor >= 0) {
                                                            if (effects.reducedMotion) state.scrollToItem(anchor)
                                                            else state.animateScrollToItem(anchor)
                                                        }
                                                    }
                                                } else null
                                                try {
                                                    val granted = transferred || withTimeoutOrNull(2_000) {
                                                        awaitRailFocusTarget(isCurrent, request) { withFrameNanos { } }
                                                    } == true
                                                    if (granted) while (scroll?.isActive == true && isCurrent()) {
                                                        withFrameNanos { }
                                                    }
                                                } finally { scroll?.cancel() }
                                            }
                                        } finally { traversal.finish(move, activeKey) }
                                    }
                                }
                                true
                            }
                        }.width(cardWidth ?: if (portrait) layout.posterWidth else layout.landscapeWidth),
                    selected = item.presentationKey == model.selected?.presentationKey,
                    statusLabel = if (historyEntries && item.watchProgress?.let { it >= .95f } == true) "已看完" else null,
                    secondaryAction = if (showDetailsAction) {
                        {
                            GlassAction("详情", Modifier.testTag("continue-details-$index")
                                .focusRequester(detailsTarget).focusProperties { up = target }
                                .onFocusChanged {
                                    detailsFocused = it.isFocused
                                    if (it.isFocused) model.focusCoordinator.remember(route, region,
                                        item.presentationKey, index)
                                }.width(78.dp).height(36.dp)) {
                                model.open(item)
                            }
                        }
                    } else null)
            }
        }
    }
}
