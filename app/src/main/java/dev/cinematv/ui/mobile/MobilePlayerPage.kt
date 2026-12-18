package dev.cinematv.ui.mobile

import android.view.ViewGroup
import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import dev.cinematv.ui.typography.CinemaText as Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import dev.cinematv.ui.icons.CinemaSymbol
import dev.cinematv.CinemaViewModel
import dev.cinematv.Page
import dev.cinematv.playback.NativePlaybackSession
import dev.cinematv.playback.PlaybackErrorCopy
import dev.cinematv.playback.ObservePlaybackLifecycle
import dev.cinematv.playback.PlaybackProgressWritePolicy
import dev.cinematv.playback.PlaybackFailureClassifier
import dev.cinematv.playback.PlaybackFailureKind
import dev.cinematv.playback.PlaybackStallPolicy
import dev.cinematv.playback.togglePlayPause
import java.util.concurrent.atomic.AtomicLong
import dev.cinematv.ui.Ink
import dev.cinematv.ui.Ivory
import dev.cinematv.ui.Muted
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * Touch-first playback. Media3 owns video/track selection and controller UI;
 * shared playback lifecycle and resume policy remain consistent with TV.
 */
@Composable
fun MobilePlayerPage(model: CinemaViewModel) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val session = model.playbackSession
    if (session == null) {
        Box(Modifier.fillMaxSize().background(Ink).padding(24.dp).testTag("mobile-player-empty"),
            contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("播放会话未就绪", color = Ivory, fontSize = 22.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                Text("请返回详情页重新选择剧集", color = Muted, fontSize = 14.sp)
                MobileGlassOutlinedButton(onClick = { model.back() },
                    modifier = Modifier.testTag("mobile-player-empty-back")) {
                    MobileIconLabel(CinemaSymbol.Back, "← 返回")
                }
            }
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
    var error by remember(session) { mutableStateOf("") }
    val position = remember(session) { mutableLongStateOf(0L) }
    var playRequested by remember(session) { mutableStateOf(player.playWhenReady) }
    var playerState by remember(session) { mutableIntStateOf(player.playbackState) }
    var renderedFirstFrame by remember(session) { mutableStateOf(session.hasRenderedFirstFrame) }
    var stallRecoveryTriggered by remember(session) { mutableStateOf(false) }
    var seekActivityVersion by remember(session) { mutableIntStateOf(0) }
    val lastSavedPosition = remember(session) { AtomicLong(model.playbackPosition.coerceAtLeast(0L)) }
    var recoveryPositionMs by remember(session) { mutableLongStateOf(model.playbackPosition.coerceAtLeast(0L)) }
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
        player.pause()
        player.stop()
    }
    DisposableEffect(player) {
        var ended = false
        val listener = object : Player.Listener {
            override fun onPlayerError(exception: PlaybackException) {
                error = PlaybackErrorCopy.text(exception.errorCode)
                stallRecoveryTriggered = true
                beginRecovery(error, PlaybackFailureClassifier.classify(exception))
            }
            override fun onPlaybackStateChanged(state: Int) {
                playerState = state
                if (state == Player.STATE_ENDED) {
                    ended = true
                    model.playerEnded(player.currentPosition, player.duration.coerceAtLeast(0L), episodeAtCreation, session)
                }
            }
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) seekActivityVersion++
            }
            override fun onRenderedFirstFrame() {
                val accepted = model.onPlaybackFirstFrame(session)
                renderedFirstFrame = renderedFirstFrame || accepted || session.hasRenderedFirstFrame
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                playRequested = playWhenReady
                session.recordPlayIntent(playWhenReady, player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE)
            }
            override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
                session.recordPlayIntent(player.playWhenReady, playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE)
            }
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
        beginRecovery(error, PlaybackFailureKind.TRANSIENT_NETWORK)
    }
    LaunchedEffect(player) {
        var seconds = 0
        while (isActive) {
            val currentPosition = player.currentPosition
            position.longValue = currentPosition.coerceAtLeast(0L)
            if (++seconds % 5 == 0 && session.hasRenderedFirstFrame && currentPosition != C.TIME_UNSET &&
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
    if (LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            MobileVideoSurface(player, Modifier.fillMaxSize())
            Row(Modifier.align(Alignment.TopStart).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .7f), Color.Transparent)))
                .padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { model.back() }) { MobileIconLabel(CinemaSymbol.Back, "← 返回") }
                Text(model.playbackTitle, color = Ivory, fontSize = 15.sp, maxLines = 1, modifier = Modifier.weight(1f))
                if (model.playerReturnPage == Page.DETAIL) TextButton(onClick = { model.back() }) { Text("选集", color = Ivory) }
            }
            if (error.isNotBlank() || model.failoverBusy) Surface(
                color = Ink.copy(alpha = .95f), shape = RoundedCornerShape(15.dp),
                modifier = Modifier.align(Alignment.Center).padding(20.dp).fillMaxWidth().heightIn(max = 420.dp)) {
                Column(Modifier.padding(18.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(model.failoverMessage.ifBlank { error }, color = Ivory)
                    if (!model.failoverBusy) MobileGlassButton(onClick = {
                        if (model.beginExplicitPlaybackRetry(session)) {
                            session.unfreezeRecoveryIntent()
                            stallRecoveryTriggered = false
                            player.seekTo(recoveryPositionMs)
                            error = ""; player.prepare(); player.play()
                        }
                    }) { Text("重试") }
                    if (!model.failoverBusy && model.playerReturnPage == Page.DETAIL) {
                        model.playbackRecovery.candidates.forEach { candidate ->
                            Text("${candidate.sourceName} · ${candidate.episodeLabel}", color = Ivory, fontSize = 13.sp)
                            Text(when {
                                candidate.episodeIndex < 0 -> "只核对到同一作品，请打开详情核对剧集"
                                candidate.identityConfirmed -> "剧集对应已确认"
                                candidate.canConfirmEpisode -> "剧集名称可核对，确认后才会记住对应关系"
                                else -> "剧集身份未知，只能本次试播"
                            }, color = Muted, fontSize = 12.sp)
                            if (candidate.episodeIndex < 0) {
                                MobileGlassButton(onClick = {
                                    model.openRecoveryCandidateDetails(candidate.versionId, candidate.episodeKey)
                                }) { Text("查看剧集列表") }
                            } else {
                                MobileGlassButton(onClick = {
                                    model.choosePlaybackAlternative(candidate.versionId, candidate.episodeIndex,
                                        candidate.episodeKey, confirmSameEpisode = false,
                                        sameTimelineConfirmed = false,
                                        lastPositionMs = recoveryPositionMs,
                                        durationMs = player.duration.coerceAtLeast(0L))
                                }) { Text("仅试播一次，不记忆") }
                                if (candidate.canConfirmEpisode) MobileGlassOutlinedButton(onClick = {
                                    model.choosePlaybackAlternative(candidate.versionId, candidate.episodeIndex,
                                        candidate.episodeKey, confirmSameEpisode = true,
                                        sameTimelineConfirmed = false, lastPositionMs = recoveryPositionMs,
                                        durationMs = player.duration.coerceAtLeast(0L))
                                }) { Text("确认同一集，从头切换") }
                            }
                            if (candidate.episodeIndex >= 0 &&
                                (session.hasRenderedFirstFrame || session.resumePositionLocked) &&
                                candidate.endpointAvailable && candidate.canConfirmEpisode) {
                                MobileGlassOutlinedButton(onClick = {
                                    model.choosePlaybackAlternative(candidate.versionId, candidate.episodeIndex,
                                        candidate.episodeKey, confirmSameEpisode = true,
                                        sameTimelineConfirmed = true,
                                        lastPositionMs = recoveryPositionMs,
                                        durationMs = player.duration.coerceAtLeast(0L))
                                }) { Text("确认同一集与时间轴并续播") }
                            }
                        }
                    }
                    TextButton(onClick = { if (model.playerReturnPage == Page.DETAIL) model.returnPlayerToSources() else model.back() }) {
                        Text(if (model.playerReturnPage == Page.DETAIL) "返回详情选片源" else "返回直播页", color = Ivory)
                    }
                }
            }
        }
        return
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).background(Ink).padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = { model.back() }) { MobileIconLabel(CinemaSymbol.Back, "← 返回") }
            Text(model.playbackTitle, color = Ivory, fontSize = 18.sp,
                modifier = Modifier.weight(1f), maxLines = 2)
        }
        MobileVideoSurface(player, Modifier.fillMaxWidth().aspectRatio(16f / 9f)
            .background(Color.Black, RoundedCornerShape(12.dp)))
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalAlignment = Alignment.CenterVertically) {
            MobileGlassOutlinedButton(onClick = {
                if (player.isCurrentMediaItemSeekable) player.seekTo((player.currentPosition - 10000L).coerceAtLeast(0L))
            }) { Text("−10秒") }
            MobileGlassButton(onClick = {
                player.togglePlayPause()
            }) { MobileIconLabel(if (playRequested) CinemaSymbol.Pause else CinemaSymbol.Play, if (playRequested) "暂停" else "播放") }
            MobileGlassOutlinedButton(onClick = {
                if (player.isCurrentMediaItemSeekable) player.seekTo(player.currentPosition + 10000L)
            }) { Text("+10秒") }
        }
        MobilePlaybackElapsed(position)
        if (model.playerReturnPage == Page.DETAIL) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MobileGlassOutlinedButton(onClick = { model.back() }) { Text("返回选集 / 换源") }
                val episodes = model.selected?.episodes.orEmpty()
                if (episodeAtCreation + 1 < episodes.size) {
                    MobileGlassButton(onClick = { model.playEpisode(episodeAtCreation + 1) }) { Text("下一集") }
                }
            }
        }
        if (error.isNotBlank() || model.failoverBusy) {
            Surface(color = Color(0xFF382934), shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(model.failoverMessage.ifBlank { error }, color = Ivory, fontSize = 14.sp)
                    if (!model.failoverBusy) {
                        MobileGlassButton(onClick = {
                            if (model.beginExplicitPlaybackRetry(session)) {
                                session.unfreezeRecoveryIntent()
                                stallRecoveryTriggered = false
                                player.seekTo(recoveryPositionMs)
                                error = ""; player.prepare(); player.play()
                            }
                        }) { Text("重试") }
                        if (model.playerReturnPage == Page.DETAIL) {
                            model.playbackRecovery.candidates.forEach { candidate ->
                                Text("${candidate.sourceName} · ${candidate.episodeLabel}", color = Ivory, fontSize = 13.sp)
                                Text(when {
                                    candidate.episodeIndex < 0 -> "只核对到同一作品，请打开详情核对剧集"
                                    candidate.identityConfirmed -> "剧集对应已确认"
                                    candidate.canConfirmEpisode -> "剧集名称可核对，确认后才会记住对应关系"
                                    else -> "剧集身份未知，只能本次试播"
                                }, color = Muted, fontSize = 12.sp)
                                Text(if (candidate.endpointAvailable) "媒体地址有响应，可尝试播放"
                                    else "媒体地址未能确认，可手动尝试", color = Muted, fontSize = 12.sp)
                                if (candidate.episodeIndex < 0) {
                                    MobileGlassButton(onClick = {
                                        model.openRecoveryCandidateDetails(candidate.versionId, candidate.episodeKey)
                                    }) { Text("查看剧集列表") }
                                } else {
                                    MobileGlassButton(onClick = {
                                        model.choosePlaybackAlternative(candidate.versionId, candidate.episodeIndex,
                                            candidate.episodeKey, confirmSameEpisode = false,
                                            sameTimelineConfirmed = false,
                                            lastPositionMs = recoveryPositionMs,
                                                durationMs = player.duration.coerceAtLeast(0L))
                                    }) { Text("仅试播一次，不记忆") }
                                    if (candidate.canConfirmEpisode) MobileGlassOutlinedButton(onClick = {
                                        model.choosePlaybackAlternative(candidate.versionId, candidate.episodeIndex,
                                            candidate.episodeKey, confirmSameEpisode = true,
                                            sameTimelineConfirmed = false,
                                            lastPositionMs = recoveryPositionMs,
                                            durationMs = player.duration.coerceAtLeast(0L))
                                    }) { Text("确认同一集，从头切换") }
                                }
                                if (candidate.episodeIndex >= 0 &&
                                    (session.hasRenderedFirstFrame || session.resumePositionLocked) &&
                                    candidate.endpointAvailable && candidate.canConfirmEpisode) {
                                    MobileGlassOutlinedButton(onClick = {
                                        model.choosePlaybackAlternative(candidate.versionId, candidate.episodeIndex,
                                            candidate.episodeKey, confirmSameEpisode = true,
                                            sameTimelineConfirmed = true,
                                            lastPositionMs = recoveryPositionMs,
                                            durationMs = player.duration.coerceAtLeast(0L))
                                    }) { Text("确认同一集与时间轴并续播") }
                                }
                            }
                        }
                        TextButton(onClick = { if (model.playerReturnPage == Page.DETAIL) model.returnPlayerToSources() else model.back() }) {
                            Text(if (model.playerReturnPage == Page.DETAIL) "返回详情选片源" else "返回直播页", color = Ivory)
                        }
                    }
                }
            }
        }
    }
}

/** Isolated one-second readout; the player shell must not subscribe to the ticker state. */
@Composable
internal fun MobilePlaybackElapsed(position: State<Long>) {
    val ms by position
    Text(
        "播放进度：" + (ms / 1000L) + " 秒",
        color = Muted, fontSize = 13.sp
    )
}

@Composable
private fun MobileVideoSurface(player: Player, modifier: Modifier = Modifier) {
    AndroidView(
        factory = { context -> PlayerView(context).apply {
            this.player = player
            useController = true
            keepScreenOn = true
            isFocusable = true
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        } },
        modifier = modifier.semantics { contentDescription = "视频画面" },
        onRelease = { it.player = null },
        update = { it.player = player }
    )
}
