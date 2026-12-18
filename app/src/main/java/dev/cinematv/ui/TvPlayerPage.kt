package dev.cinematv.ui

import dev.cinematv.ui.tv.components.GlassAction
import dev.cinematv.ui.tv.components.TvErrorState
import dev.cinematv.playback.PlaybackErrorCopy

import dev.cinematv.ui.icons.CinemaSymbol
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import dev.cinematv.ui.typography.CinemaTvText as Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.ui.PlayerView
import dev.cinematv.playback.NativePlaybackSession
import dev.cinematv.playback.ObservePlaybackLifecycle
import dev.cinematv.playback.PlaybackProgressWritePolicy
import dev.cinematv.playback.PlaybackFailureClassifier
import dev.cinematv.playback.PlaybackFailureKind
import dev.cinematv.playback.PlaybackRecoveryStage
import dev.cinematv.playback.PlaybackStallPolicy
import dev.cinematv.playback.togglePlayPause
import java.util.concurrent.atomic.AtomicLong
import dev.cinematv.ui.tv.components.CinemaGlassSurface
import dev.cinematv.ui.tv.components.TvProgressBar
import dev.cinematv.ui.tv.design.LocalTvLayout
import dev.cinematv.ui.tv.focus.awaitFocus
import dev.cinematv.ui.tv.focus.trackTvContentFocus
import dev.cinematv.ui.shared.RemoteBackPress
import dev.cinematv.Page
import dev.cinematv.CinemaViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private enum class PlayerPanel { MORE, EPISODES, QUALITY, AUDIO, SUBTITLE, SPEED }

/**
 * The player owns a local Back ladder. From a hidden state the first Back brings the
 * controls back and arms the exit; a second Back within the armed window leaves the route.
 * A visible, unarmed state still hides the controls, so the ladder never loops and never
 * exits from a hidden control surface by accident. A playback error skips the ladder.
 */
internal enum class PlayerBackStep { CLOSE_PANEL, SHOW_CONTROLS, HIDE_CONTROLS, EXIT }

internal fun playerBackStep(
    panelOpen: Boolean,
    controlsVisible: Boolean,
    hasError: Boolean,
    exitArmed: Boolean,
): PlayerBackStep =
    when {
        hasError -> PlayerBackStep.EXIT
        panelOpen -> PlayerBackStep.CLOSE_PANEL
        !controlsVisible -> PlayerBackStep.SHOW_CONTROLS
        exitArmed -> PlayerBackStep.EXIT
        else -> PlayerBackStep.HIDE_CONTROLS
    }
private data class TrackChoice(val title: String, val group: Tracks.Group, val trackIndex: Int)

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun trackChoices(player: Player, type: Int): List<TrackChoice> =
    player.currentTracks.groups.filter { it.type == type }.flatMap { group ->
        (0 until group.length).filter { group.isTrackSupported(it) }.map { index ->
            val format = group.getTrackFormat(index)
            val text = when (type) {
                C.TRACK_TYPE_VIDEO -> when {
                    format.height > 0 -> "${format.height}p"
                    format.bitrate > 0 -> "${format.bitrate / 1000} kb/s"
                    else -> "视频轨道 ${index + 1}"
                }
                C.TRACK_TYPE_AUDIO -> listOfNotNull(
                    format.label?.takeIf(String::isNotBlank),
                    format.language?.takeIf { it.isNotBlank() && it != "und" },
                    format.channelCount.takeIf { it > 0 }?.let { count ->
                        when (count) {
                            1 -> "单声道"
                            2 -> "双声道"
                            6 -> "5.1 声道"
                            8 -> "7.1 声道"
                            else -> "$count 声道"
                        }
                    }
                ).joinToString(" · ").ifBlank { "音轨 ${index + 1}" }
                else -> listOfNotNull(
                    format.label?.takeIf(String::isNotBlank),
                    format.language?.takeIf { it.isNotBlank() && it != "und" }
                ).joinToString(" · ").ifBlank { "字幕 ${index + 1}" }
            }
            TrackChoice(text, group, index)
        }
    }

private fun applyChoice(player: Player, type: Int, choice: TrackChoice?) {
    val builder = player.trackSelectionParameters.buildUpon().clearOverridesOfType(type)
        .setTrackTypeDisabled(type, type == C.TRACK_TYPE_TEXT && choice == null)
    if (choice != null) {
        builder.setOverrideForType(
            TrackSelectionOverride(choice.group.mediaTrackGroup, listOf(choice.trackIndex))
        )
    }
    player.trackSelectionParameters = builder.build()
}

/**
 * Compose is the sole owner of the remote-driven playback controls. PlayerView
 * provides the video surface, but its touch-oriented controller stays disabled.
 */
@Composable
fun TvPlayerPage(model: CinemaViewModel) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val session = model.playbackSession
    if (session == null) {
        val backFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) { awaitFocus(backFocus) { model.playbackSession == null } }
        Box(Modifier.fillMaxSize().background(Color.Black).testTag("tv-page-player"), contentAlignment = Alignment.Center) {
            TvErrorState(
                title = "播放会话未就绪",
                detail = "请返回详情页重新选择剧集",
                retryLabel = "返回",
                onRetry = { model.back() },
                retryModifier = Modifier.focusRequester(backFocus),
            )
        }
        return
    }
    val episodeAtCreation = session.episodeIndex
    val playback = remember(session) {
        NativePlaybackSession(context, mediaId = "playback-${session.generation}", uri = session.url,
            title = model.playbackTitle, positionMs = model.playbackPosition, cacheVod = session.item != null,
            autoPlay = session.autoPlay)
    }
    val player = playback.player
    val position = remember(session) { mutableLongStateOf(0L) }
    val duration = remember(session) { mutableLongStateOf(0L) }
    var error by remember(session) { mutableStateOf("") }
    var renderedFirstFrame by remember(session) { mutableStateOf(session.hasRenderedFirstFrame) }
    var playerState by remember(session) { mutableIntStateOf(player.playbackState) }
    var stallRecoveryTriggered by remember(session) { mutableStateOf(false) }
    var isPlaying by remember(session) { mutableStateOf(true) }
    var isCurrentMediaSeekable by remember(session) { mutableStateOf(player.isCurrentMediaItemSeekable) }
    val lastSavedPosition = remember(session) { AtomicLong(model.playbackPosition.coerceAtLeast(0L)) }
    var recoveryPositionMs by remember(session) { mutableLongStateOf(model.playbackPosition.coerceAtLeast(0L)) }
    var loading by remember(session) { mutableStateOf(player.isLoading) }
    var playRequested by remember(session) { mutableStateOf(player.playWhenReady) }
    var controlsVisible by remember(session) { mutableStateOf(true) }
    var exitArmed by remember(session) { mutableStateOf(false) }
    var panel by remember(session) { mutableStateOf<PlayerPanel?>(null) }
    var tracksVersion by remember(session) { mutableIntStateOf(0) }
    var interaction by remember(session) { mutableIntStateOf(0) }
    var seekActivityVersion by remember(session) { mutableIntStateOf(0) }
    val rootFocus = remember(session) { FocusRequester() }
    val playFocus = remember(session) { FocusRequester() }
    val panelFocus = remember(session) { FocusRequester() }
    val activeEpisodeFocus = remember(session) { FocusRequester() }
    val episodesControlFocus = remember(session) { FocusRequester() }
    val moreControlFocus = remember(session) { FocusRequester() }
    val retryFocus = remember(session) { FocusRequester() }
    val errorSourceFocus = remember(session) { FocusRequester() }
    val recoveryFirstFocus = remember(session) { FocusRequester() }
    val recoveryListState = rememberLazyListState()
    val recoveryCandidateFocusers = remember(session) { mutableMapOf<Int, FocusRequester>() }
    var recoveryReturnIndex by remember(session) { mutableIntStateOf(0) }
    val recoveryFocusScope = rememberCoroutineScope()
    var returnFocus by remember(session) { mutableStateOf(playFocus) }
    val backPress = remember(session) { RemoteBackPress() }
    val composedAt = remember(session) { android.os.SystemClock.uptimeMillis() }
    val layout = LocalTvLayout.current
    val beginRecovery: (String, PlaybackFailureKind) -> Unit = { copy, failure ->
        val observed = player.currentPosition
        val positionForRecovery = if (!session.hasRenderedFirstFrame && session.resumePositionLocked) {
            session.initialPositionMs
        } else observed.takeIf { it != C.TIME_UNSET }?.coerceAtLeast(0L) ?: model.playbackPosition
        recoveryPositionMs = positionForRecovery
        session.freezeForRecovery(playRequested,
            player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE)
        if (session.hasRenderedFirstFrame && positionForRecovery > 0L)
            model.savePlaybackPosition(positionForRecovery, episodeAtCreation, player.duration.coerceAtLeast(0L), session)
        model.recoverPlayback(copy, positionForRecovery, session, failure = failure,
            durationMs = player.duration.coerceAtLeast(0L))
        // The error overlay sits above the player controls and owns focus; clear any
        // panel state so Back follows the error rule instead of closing an invisible panel.
        panel = null
        returnFocus = playFocus
        exitArmed = false
        controlsVisible = true
        player.pause()
        player.stop()
    }
    val handleBack: () -> Unit = {
        when (playerBackStep(panel != null, controlsVisible, error.isNotBlank() || model.failoverBusy, exitArmed)) {
            PlayerBackStep.CLOSE_PANEL -> {
                panel = null; controlsVisible = true; exitArmed = false; interaction++
            }
            PlayerBackStep.SHOW_CONTROLS -> {
                controlsVisible = true; returnFocus = playFocus; interaction++; exitArmed = true
            }
            PlayerBackStep.HIDE_CONTROLS -> { controlsVisible = false; exitArmed = false }
            PlayerBackStep.EXIT -> model.back()
        }
    }
    BackHandler { backPress.reset(); handleBack() }
    LaunchedEffect(error.isNotBlank(), model.failoverBusy, model.playbackRecovery.stage,
        model.playbackRecovery.candidates.size) {
        // The error overlay sits above the player controls; without this request the OK key
        // would still act on the covered play button. It is composed in the same frame as the
        // error state, so retry briefly until its actionable target is attached. Stop as soon
        // as focus is accepted; a later key press then owns focus normally.
        if (error.isNotBlank() || model.failoverBusy) {
            val target = when {
                model.failoverBusy -> errorSourceFocus
                model.playbackRecovery.candidates.isNotEmpty() -> recoveryFirstFocus
                else -> retryFocus
            }
            awaitFocus(target) { error.isNotBlank() || model.failoverBusy }
        }
    }
    val openPanel: (PlayerPanel, FocusRequester) -> Unit = { next, trigger ->
        controlsVisible = true
        returnFocus = trigger
        panel = next
        exitArmed = false
        interaction++
    }

    DisposableEffect(player) {
        var ended = false
        val listener = object : Player.Listener {
            override fun onPlayerError(exception: PlaybackException) {
                error = PlaybackErrorCopy.text(exception.errorCode)
                stallRecoveryTriggered = true
                beginRecovery(error, PlaybackFailureClassifier.classify(exception))
                controlsVisible = true
            }
            override fun onPlaybackStateChanged(state: Int) {
                playerState = state
                isCurrentMediaSeekable = player.isCurrentMediaItemSeekable
                if (state == Player.STATE_ENDED) {
                    ended = true
                    model.playerEnded(player.currentPosition, player.duration.coerceAtLeast(0L), episodeAtCreation, session)
                }
            }
            override fun onEvents(player: Player, events: Player.Events) {
                if (events.contains(Player.EVENT_TIMELINE_CHANGED) ||
                    events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) {
                    isCurrentMediaSeekable = player.isCurrentMediaItemSeekable
                }
            }
            override fun onRenderedFirstFrame() {
                val accepted = model.onPlaybackFirstFrame(session)
                renderedFirstFrame = renderedFirstFrame || accepted || session.hasRenderedFirstFrame
            }
            override fun onIsLoadingChanged(isLoading: Boolean) { loading = isLoading }
            override fun onIsPlayingChanged(playing: Boolean) { isPlaying = playing }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                playRequested = playWhenReady
                session.recordPlayIntent(playWhenReady, player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE)
            }
            override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
                session.recordPlayIntent(player.playWhenReady, playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE)
            }
            override fun onTracksChanged(tracks: Tracks) { tracksVersion++ }
        }
        player.addListener(listener)
        onDispose {
            val finalPosition = player.currentPosition
            val persistedPosition = finalPosition.coerceAtLeast(0L)
            if (!ended && !session.isRecoveryIntentFrozen && session.hasRenderedFirstFrame && finalPosition != C.TIME_UNSET &&
                PlaybackProgressWritePolicy.shouldPersistFinal(persistedPosition, lastSavedPosition.get())) {
                model.savePlaybackPosition(persistedPosition, episodeAtCreation, player.duration.coerceAtLeast(0L), session)
                lastSavedPosition.set(persistedPosition)
            }
            player.removeListener(listener)
            playback.close()
        }
    }
    ObservePlaybackLifecycle(playback)
    LaunchedEffect(session, playerState, renderedFirstFrame, playRequested, error, seekActivityVersion) {
        if (error.isNotBlank()) return@LaunchedEffect
        val shouldWatch = PlaybackStallPolicy.shouldWatch(
            state = playerState,
            stateBuffering = Player.STATE_BUFFERING,
            stateReady = Player.STATE_READY,
            stateEnded = Player.STATE_ENDED,
            wantsPlayback = playRequested,
            hasRenderedFirstFrame = renderedFirstFrame,
            outputSuppressed = player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE,
        )
        if (!shouldWatch) {
            stallRecoveryTriggered = false
            return@LaunchedEffect
        }
        if (stallRecoveryTriggered) return@LaunchedEffect
        delay(PlaybackStallPolicy.timeoutMs(renderedFirstFrame,
            model.playbackRecoveryBudgetRemainingMs(session)))
        if (!isActive || stallRecoveryTriggered || model.failoverBusy || !playRequested ||
            player.playbackState != playerState || session.hasRenderedFirstFrame != renderedFirstFrame) return@LaunchedEffect
        stallRecoveryTriggered = true
        error = if (renderedFirstFrame) "播放暂时停住" else "等待画面时间较长"
        controlsVisible = true
        beginRecovery(error, PlaybackFailureKind.TRANSIENT_NETWORK)
    }
    LaunchedEffect(player) {
        var ticks = 0
        while (isActive) {
            val currentPosition = player.currentPosition
            position.longValue = currentPosition.coerceAtLeast(0L)
            duration.longValue = player.duration.coerceAtLeast(0L)
            if (++ticks % 5 == 0 && session.hasRenderedFirstFrame && currentPosition != C.TIME_UNSET &&
                PlaybackProgressWritePolicy.shouldPersistWhilePlaying(
                    currentPosition, lastSavedPosition.get(), player.isPlaying,
                )) {
                model.savePlaybackPosition(currentPosition.coerceAtLeast(0L), episodeAtCreation,
                    player.duration.coerceAtLeast(0L), session)
                lastSavedPosition.set(currentPosition.coerceAtLeast(0L))
            }
            delay(1000)
        }
    }
    LaunchedEffect(session) { awaitFocus(rootFocus) }
    LaunchedEffect(controlsVisible, panel, interaction, isPlaying) {
        if (controlsVisible && panel == null && isPlaying) {
            delay(6500)
            if (panel == null && isPlaying) { controlsVisible = false; exitArmed = false }
        }
    }
    LaunchedEffect(exitArmed) {
        if (exitArmed) {
            delay(2500)
            exitArmed = false
        }
    }
    LaunchedEffect(controlsVisible, panel, error.isNotBlank(), model.failoverBusy) {
        if (error.isNotBlank() || model.failoverBusy) return@LaunchedEffect
        when {
            panel == PlayerPanel.EPISODES ->
                awaitFocus(activeEpisodeFocus) { error.isBlank() && !model.failoverBusy && panel == PlayerPanel.EPISODES }
            panel != null ->
                awaitFocus(panelFocus) { error.isBlank() && !model.failoverBusy && panel != null }
            !controlsVisible -> awaitFocus(rootFocus) { error.isBlank() && !model.failoverBusy && !controlsVisible }
            else -> awaitFocus(returnFocus) { error.isBlank() && !model.failoverBusy && controlsVisible && panel == null }
        }
    }
    LaunchedEffect(panel, episodeAtCreation) {
        if (panel == PlayerPanel.EPISODES && error.isBlank() && !model.failoverBusy) {
            withFrameNanos { }
            awaitFocus(activeEpisodeFocus) {
                error.isBlank() && !model.failoverBusy && panel == PlayerPanel.EPISODES
            }
        }
    }

    val seek: (Long) -> Unit = { delta ->
        seekActivityVersion++
        if (player.isCurrentMediaItemSeekable) {
            val next = (player.currentPosition + delta).coerceAtLeast(0L)
            val currentDuration = player.duration.coerceAtLeast(0L)
            player.seekTo(if (currentDuration > 0L) next.coerceAtMost(currentDuration) else next)
        }
        controlsVisible = true
        interaction++
    }

    Box(
        Modifier.fillMaxSize().background(Color.Black).testTag("tv-page-player")
            .focusRequester(rootFocus)
            .onPreviewKeyEvent { event ->
                if (event.key == Key.Back) {
                    val native = event.nativeKeyEvent
                    when (native.action) {
                        android.view.KeyEvent.ACTION_DOWN -> backPress.down(native.downTime, native.repeatCount)
                        android.view.KeyEvent.ACTION_UP -> if (PlayerBackOwnership.ownsRelease(
                                backPress.up(native.downTime, native.isCanceled),
                                android.os.SystemClock.uptimeMillis() - composedAt,
                                canceled = native.isCanceled,
                            )) handleBack()
                    }
                    // Consume the entire remote press. Changing routes on key-up
                    // keeps its release out of the newly created browsing view.
                    true
                } else if (playback.handleMediaKey(event.nativeKeyEvent)) {
                    if (event.type == KeyEventType.KeyDown) {
                        controlsVisible = true; returnFocus = playFocus
                        exitArmed = false
                        interaction++
                    }
                    true
                } else if (event.type != KeyEventType.KeyDown || panel != null || controlsVisible) false
                else when (event.key) {
                    Key.DirectionCenter, Key.Enter -> {
                        controlsVisible = true; exitArmed = false; true
                    }
                    Key.DirectionLeft -> { seek(-10000L); exitArmed = false; true }
                    Key.DirectionRight -> { seek(10000L); exitArmed = false; true }
                    Key.DirectionDown, Key.DirectionUp -> { controlsVisible = true; exitArmed = false; true }
                    else -> false
                }
            }.trackTvContentFocus().focusable()
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = false
                    isFocusable = false
                    descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    keepScreenOn = true
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
            },
            update = { it.player = player },
            onRelease = { it.player = null }
        )
        if (controlsVisible && error.isBlank() && !model.failoverBusy) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                listOf(Color(0xA8000000), Color.Transparent, Color.Transparent, Color(0xE6000000))
            )))
            Row(
                modifier = Modifier.align(Alignment.TopStart).fillMaxWidth()
                    .padding(start = 42.dp, end = 42.dp, top = 27.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassAction("← 返回", Modifier.width(115.dp).height(48.dp), icon = CinemaSymbol.Back, onFocus = { interaction++ }) {
                    model.back()
                }
                Spacer(Modifier.width(24.dp))
                Text(model.playbackTitle, color = Ivory, fontSize = 21.sp, maxLines = 1, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(20.dp))
                PlaybackTimeReadout(position, duration)
            }
            CinemaGlassSurface(
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .padding(horizontal = layout.gutter, vertical = 25.dp), radius = 22.dp
            ) {
                Column(Modifier.padding(horizontal = 21.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
                    PlaybackProgressControl(position, duration, session.generation, seek)
                    if (!isCurrentMediaSeekable)
                        Text("当前视频不支持快进或快退", color = Muted, fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                        GlassAction("−10s", Modifier.width(62.dp).height(41.dp), onFocus = { interaction++ }) { seek(-10000) }
                        GlassAction(if (playRequested) "暂停" else "播放", Modifier.focusRequester(playFocus).width(80.dp).height(41.dp),
                            prominent = true, icon = if (playRequested) CinemaSymbol.Pause else CinemaSymbol.Play, onFocus = { interaction++ }) {
                            player.togglePlayPause()
                            interaction++
                        }
                        GlassAction("+10s", Modifier.width(62.dp).height(41.dp), onFocus = { interaction++ }) { seek(10000) }
                        Spacer(Modifier.weight(1f))
                        if (model.playerReturnPage == Page.DETAIL)
                            GlassAction("选集", Modifier.focusRequester(episodesControlFocus).width(74.dp).height(41.dp), onFocus = { interaction++ }) {
                                openPanel(PlayerPanel.EPISODES, episodesControlFocus)
                            }
                        GlassAction("更多", Modifier.focusRequester(moreControlFocus).width(74.dp).height(41.dp), onFocus = { interaction++ }) {
                            openPanel(PlayerPanel.MORE, moreControlFocus)
                        }
                    }
                }
            }
        }

        if (exitArmed && controlsVisible && panel == null) {
            Text("再按一次返回退出", color = Ivory, fontSize = 15.sp,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 88.dp)
                    .background(Color(0xCC090A0D), RoundedCornerShape(12.dp))
                    .padding(horizontal = 16.dp, vertical = 9.dp))
        }

        val showPreparing = !renderedFirstFrame &&
            (loading || playerState == Player.STATE_BUFFERING)
        val showRebuffering = renderedFirstFrame && playerState == Player.STATE_BUFFERING
        if ((showPreparing || showRebuffering) && error.isBlank()) {
            val preparing = showPreparing
            Box(Modifier.align(Alignment.Center).background(Color(0xCC090A0D), RoundedCornerShape(14.dp))
                .padding(horizontal = 22.dp, vertical = 14.dp)) {
                Text(if (preparing) "正在载入首帧…" else "正在缓冲…", color = Ivory, fontSize = 16.sp)
            }
        }

        if (panel != null) {
            val active = panel!!
            val type = when (active) {
                PlayerPanel.MORE, PlayerPanel.EPISODES -> C.TRACK_TYPE_UNKNOWN
                PlayerPanel.QUALITY -> C.TRACK_TYPE_VIDEO
                PlayerPanel.AUDIO -> C.TRACK_TYPE_AUDIO
                PlayerPanel.SUBTITLE -> C.TRACK_TYPE_TEXT
                PlayerPanel.SPEED -> C.TRACK_TYPE_UNKNOWN
            }
            val choices = remember(panel, tracksVersion) {
                if (active == PlayerPanel.SPEED || active == PlayerPanel.MORE || active == PlayerPanel.EPISODES)
                    emptyList() else trackChoices(player, type)
            }
            if (active == PlayerPanel.EPISODES) {
                val detailItem = if (model.playerReturnPage == Page.DETAIL) model.selected else null
                val episodes = detailItem?.episodes.orEmpty()
                val episodeListState = rememberLazyListState(
                    initialFirstVisibleItemIndex = if (episodes.isNotEmpty())
                        (episodeAtCreation + 2).coerceAtMost(episodes.size + 1) else 0,
                )
                LazyColumn(
                    modifier = Modifier.align(Alignment.CenterEnd).padding(end = 48.dp)
                        .width(355.dp).heightIn(max = 470.dp)
                        .background(Color(0xF02A2931), androidx.compose.foundation.shape.RoundedCornerShape(26.dp))
                        .padding(horizontal = 20.dp),
                    state = episodeListState,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(vertical = 20.dp),
                ) {
                    item(key = "episodes-title") { Text("选集", color = Ivory, fontSize = 23.sp) }
                    item(key = "episodes-back") {
                        GlassAction("← 返回播放",
                            Modifier.focusRequester(panelFocus).focusProperties { up = FocusRequester.Cancel }
                                .fillMaxWidth().height(45.dp), icon = CinemaSymbol.Back) {
                            panel = null; interaction++
                        }
                    }
                    if (episodes.isEmpty()) item(key = "episodes-empty") {
                        Text("当前没有可选剧集", color = Muted, fontSize = 15.sp)
                    }
                    if (detailItem != null) itemsIndexed(detailItem.episodes, key = { index, _ -> "episode:$index" }) { index, _ ->
                        GlassAction(model.episodeLabel(index), Modifier.fillMaxWidth().height(43.dp)
                            .then(if (index == episodeAtCreation) Modifier.focusRequester(activeEpisodeFocus) else Modifier),
                            selected = index == episodeAtCreation) {
                            panel = null
                            model.playEpisode(index)
                        }
                    }
                }
            } else Column(
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 48.dp)
                    .width(355.dp).heightIn(max = 470.dp)
                    .background(Color(0xF02A2931), androidx.compose.foundation.shape.RoundedCornerShape(26.dp))
                    .focusGroup()
                    .verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(when (active) {
                    PlayerPanel.MORE -> "更多控制"
                    PlayerPanel.EPISODES -> "选集"
                    PlayerPanel.QUALITY -> "画质"
                    PlayerPanel.AUDIO -> "音轨"
                    PlayerPanel.SUBTITLE -> "字幕"
                    PlayerPanel.SPEED -> "播放速度"
                }, color = Ivory, fontSize = 23.sp)
                GlassAction("← 返回播放",
                    Modifier.focusRequester(panelFocus).focusProperties { up = FocusRequester.Cancel }.fillMaxWidth().height(45.dp), icon = CinemaSymbol.Back) {
                    panel = null; interaction++
                }
                if (active == PlayerPanel.MORE) {
                    if (model.playerReturnPage == Page.DETAIL)
                        GlassAction("选集", Modifier.fillMaxWidth().height(43.dp)) { panel = PlayerPanel.EPISODES }
                    GlassAction("画质", Modifier.fillMaxWidth().height(43.dp)) { panel = PlayerPanel.QUALITY }
                    GlassAction("音轨", Modifier.fillMaxWidth().height(43.dp)) { panel = PlayerPanel.AUDIO }
                    GlassAction("字幕", Modifier.fillMaxWidth().height(43.dp)) { panel = PlayerPanel.SUBTITLE }
                    GlassAction("倍速", Modifier.fillMaxWidth().height(43.dp)) { panel = PlayerPanel.SPEED }
                    if (model.playerReturnPage == Page.DETAIL)
                        GlassAction("返回详情", Modifier.fillMaxWidth().height(43.dp)) { model.back() }
                    if (model.playerReturnPage == Page.DETAIL)
                        GlassAction("返回换源", Modifier.fillMaxWidth().height(43.dp)) { model.returnPlayerToSources() }
                } else if (active == PlayerPanel.SPEED) {
                    listOf(.5f,.75f,1f,1.25f,1.5f,2f).forEachIndexed { index, speed ->
                        GlassAction("${speed}×", Modifier.focusProperties { if (index == 5) down = FocusRequester.Cancel }.fillMaxWidth().height(43.dp),
                            selected = player.playbackParameters.speed == speed) {
                            player.setPlaybackSpeed(speed); panel = null
                        }
                    }
                } else {
                    GlassAction(if (active == PlayerPanel.SUBTITLE) "关闭字幕" else "自动选择",
                        Modifier.focusProperties { if (choices.isEmpty()) down = FocusRequester.Cancel }.fillMaxWidth().height(43.dp)) {
                        applyChoice(player, type, null); panel = null
                    }
                    if (choices.isEmpty()) Text("当前流没有可选轨道", color = Muted, fontSize = 15.sp)
                    choices.forEachIndexed { index, choice ->
                        val selected = choice.group.isTrackSelected(choice.trackIndex)
                        GlassAction(choice.title + if (selected) " ✓" else "",
                            Modifier.focusProperties { if (index == choices.lastIndex) down = FocusRequester.Cancel }.fillMaxWidth().height(43.dp),
                            selected = selected) {
                            applyChoice(player, type, choice); panel = null
                        }
                    }
                }
            }
        }
        if (error.isNotBlank() || model.failoverBusy) {
            Box(Modifier.fillMaxSize().align(Alignment.Center).background(Color(0x99000000)).focusGroup()) {
              Column(
                modifier = Modifier.align(Alignment.Center).fillMaxWidth(.82f).heightIn(max = 700.dp)
                    .background(Color(0xF0292027), androidx.compose.foundation.shape.RoundedCornerShape(18.dp))
                    .padding(25.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(15.dp)
            ) {
                Text(model.failoverMessage.ifBlank { error }, color = Ivory, fontSize = 18.sp)
                if (!model.failoverBusy && model.playbackRecovery.candidates.isNotEmpty()) {
                    LazyColumn(state = recoveryListState, modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        itemsIndexed(model.playbackRecovery.candidates,
                            key = { _, candidate -> "${candidate.versionId}:${candidate.episodeKey}" }) { index, candidate ->
                            val candidateFocusRequester = remember(index, candidate.versionId, candidate.episodeKey) {
                                if (index == 0) recoveryFirstFocus else FocusRequester()
                            }
                            DisposableEffect(index, candidate.versionId, candidate.episodeKey, candidateFocusRequester) {
                                recoveryCandidateFocusers[index] = candidateFocusRequester
                                onDispose {
                                    if (recoveryCandidateFocusers[index] === candidateFocusRequester)
                                        recoveryCandidateFocusers.remove(index)
                                }
                            }
                            val trackCandidateFocus = Modifier.onFocusChanged {
                                if (it.isFocused) recoveryReturnIndex = index
                            }
                            Column(Modifier.fillMaxWidth().background(Color(0x663C333C),
                                androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("${candidate.sourceName} · ${candidate.episodeLabel}", color = Ivory, fontSize = 16.sp)
                                Text(when {
                                    candidate.episodeIndex < 0 -> "只核对到同一作品 · 请打开详情核对剧集"
                                    candidate.identityConfirmed -> "剧集对应已确认"
                                    candidate.canConfirmEpisode -> "剧集名称可核对 · 确认后才会记住对应关系"
                                    else -> "剧集身份未知 · 只能本次试播"
                                }, color = Muted, fontSize = 13.sp)
                                if (candidate.episodeIndex >= 0) Text(if (candidate.endpointAvailable)
                                    "媒体地址有响应 · 解码仍由播放器确认"
                                    else "媒体地址未能确认 · 可手动尝试", color = Muted, fontSize = 12.sp)
                                if (candidate.episodeIndex < 0) {
                                    GlassAction("查看剧集列表", Modifier.fillMaxWidth().height(43.dp)
                                        .focusProperties { if (index == 0) up = FocusRequester.Cancel }
                                        .focusRequester(candidateFocusRequester).then(trackCandidateFocus)
                                        .testTag("recovery-open-detail-${candidate.versionId.takeLast(8)}")) {
                                        model.openRecoveryCandidateDetails(candidate.versionId, candidate.episodeKey)
                                    }
                                } else {
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        GlassAction("仅试播一次", Modifier.weight(1f).height(43.dp)
                                            .focusProperties { if (index == 0) up = FocusRequester.Cancel }
                                            .focusRequester(candidateFocusRequester).then(trackCandidateFocus)
                                            .testTag("recovery-start-${candidate.episodeIndex}")) {
                                            model.choosePlaybackAlternative(candidate.versionId, candidate.episodeIndex,
                                                candidate.episodeKey, confirmSameEpisode = false,
                                                sameTimelineConfirmed = false,
                                                lastPositionMs = recoveryPositionMs,
                                                durationMs = player.duration.coerceAtLeast(0L))
                                        }
                                        if (candidate.canConfirmEpisode) {
                                            GlassAction("确认同集，从头切换", Modifier.weight(1f).height(43.dp)
                                                .focusProperties { if (index == 0) up = FocusRequester.Cancel }
                                                .then(trackCandidateFocus)
                                                .testTag("recovery-confirm-${candidate.episodeIndex}")) {
                                                model.choosePlaybackAlternative(candidate.versionId, candidate.episodeIndex,
                                                    candidate.episodeKey, confirmSameEpisode = true,
                                                    sameTimelineConfirmed = false,
                                                    lastPositionMs = recoveryPositionMs,
                                                    durationMs = player.duration.coerceAtLeast(0L))
                                            }
                                        }
                                    }
                                    if (candidate.canConfirmEpisode && candidate.endpointAvailable &&
                                        (session.hasRenderedFirstFrame || session.resumePositionLocked)) {
                                        GlassAction("确认同一集与时间轴并续播", Modifier.fillMaxWidth().height(43.dp)
                                            .focusProperties { if (index == 0) up = FocusRequester.Cancel }
                                            .then(trackCandidateFocus)
                                            .testTag("recovery-resume-${candidate.episodeIndex}")) {
                                            model.choosePlaybackAlternative(candidate.versionId, candidate.episodeIndex,
                                                candidate.episodeKey, confirmSameEpisode = true,
                                                sameTimelineConfirmed = true,
                                                    lastPositionMs = recoveryPositionMs,
                                                    durationMs = player.duration.coerceAtLeast(0L))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (!model.failoverBusy) GlassAction("重试播放",
                    Modifier.width(145.dp).height(47.dp).focusRequester(retryFocus)
                        .focusProperties {
                            up = FocusRequester.Cancel
                            down = errorSourceFocus
                            left = FocusRequester.Cancel; right = FocusRequester.Cancel
                        }.onPreviewKeyEvent { event ->
                            val candidates = model.playbackRecovery.candidates
                            if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp && candidates.isNotEmpty()) {
                                val targetIndex = recoveryReturnIndex.coerceIn(0, candidates.lastIndex)
                                recoveryFocusScope.launch {
                                    runCatching { recoveryListState.animateScrollToItem(targetIndex) }
                                    repeat(8) {
                                        withFrameNanos { }
                                        val target = recoveryCandidateFocusers[targetIndex]
                                        if (target != null && runCatching { target.requestFocus() }.getOrDefault(false))
                                            return@launch
                                    }
                                }
                                true
                            } else false
                        }) {
                    if (model.beginExplicitPlaybackRetry(session)) {
                        session.unfreezeRecoveryIntent()
                        stallRecoveryTriggered = false
                        player.seekTo(recoveryPositionMs)
                        error = ""; player.prepare(); player.play()
                    }
                }
                GlassAction(if (model.playerReturnPage == Page.DETAIL) "返回详情选片源" else "返回直播页",
                    Modifier.width(180.dp).height(47.dp).focusRequester(errorSourceFocus)
                    .focusProperties {
                        up = if (model.failoverBusy) FocusRequester.Cancel else retryFocus
                        down = FocusRequester.Cancel; left = FocusRequester.Cancel; right = FocusRequester.Cancel
                    }) {
                    if (model.playerReturnPage == Page.DETAIL) model.returnPlayerToSources() else model.back()
                }
            }
            }
        }
    }
}

/** The one-second playback ticker is observed only by the small time readout. */
@Composable
internal fun PlaybackTimeReadout(position: State<Long>, duration: State<Long>) {
    val currentPosition by position
    val currentDuration by duration
    Text(
        if (currentDuration > 0L) "${formatTime(currentPosition)} / ${formatTime(currentDuration)}"
        else formatTime(currentPosition),
        color = Muted, fontSize = 16.sp
    )
}

/** Keeps progress drawing and its accessibility value in a restart scope separate from the player page. */
@Composable
internal fun PlaybackProgressControl(
    position: State<Long>,
    duration: State<Long>,
    sessionKey: Long,
    onSeek: (Long) -> Unit,
) {
    val currentPosition by position
    val currentDuration by duration
    var progressFocused by remember(sessionKey) { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().height(22.dp)
        .border(if (progressFocused) 2.dp else 0.dp,
            if (progressFocused) Ivory else Color.Transparent, RoundedCornerShape(12.dp))
        .padding(horizontal = 5.dp, vertical = 7.dp)
        .semantics {
            contentDescription = "播放进度"
            stateDescription = "${formatTime(currentPosition)} / ${formatTime(currentDuration)}"
        }
        .onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) false else when (event.key) {
                Key.DirectionLeft -> { onSeek(-10000); true }
                Key.DirectionRight -> { onSeek(10000); true }
                else -> false
            }
        }.onFocusChanged { progressFocused = it.isFocused }
        .trackTvContentFocus().focusable(), contentAlignment = Alignment.CenterStart) {
        TvProgressBar(
            progress = if (currentDuration > 0L)
                (currentPosition.toDouble() / currentDuration).toFloat() else 0f,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private fun formatTime(ms: Long): String {
    val seconds = ms / 1000
    return "%02d:%02d:%02d".format(seconds / 3600, (seconds / 60) % 60, seconds % 60)
}
