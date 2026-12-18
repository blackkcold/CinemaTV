package dev.cinematv.playback

import dev.cinematv.data.LibreTvHttpException
import dev.cinematv.data.LibreTvProtocolException
import dev.cinematv.data.MediaDomainMapper
import dev.cinematv.data.MediaEndpointDisposition
import dev.cinematv.data.MediaItem
import dev.cinematv.data.PlaybackIdentityPolicy
import dev.cinematv.data.SourceResolutionPolicy
import dev.cinematv.data.WorkIdentityEvidence
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.coroutineContext

enum class PlaybackRecoveryProgress { CHECKING_CURRENT, CHECKING_ALTERNATIVES, SWITCHING }

sealed interface PlaybackRecoveryResult {
    data class Switched(
        val previous: PlaybackSession,
        val replacement: PlaybackSession,
        val item: MediaItem,
        val url: String,
        val episodeIndex: Int,
        val positionMs: Long,
        val sourceName: String,
        val episodeLabel: String
    ) : PlaybackRecoveryResult

    data class Choices(
        val alternatives: List<ResolvedPlaybackAlternative>,
        val sources: List<ResolvedPlaybackSourceCandidate>,
        val message: String
    ) : PlaybackRecoveryResult

    data class Stopped(val message: String) : PlaybackRecoveryResult
    data object Stale : PlaybackRecoveryResult
}

/**
 * Owns a single playback recovery budget, source/episode identity checks and fallback ordering.
 * UI code only receives bounded status and source/episode choices; media URLs stay internal.
 */
class PlaybackRecoveryCoordinator(
    private val sessions: PlaybackSessionGuard,
    private val refreshCurrent: suspend (MediaItem) -> MediaItem,
    private val probe: suspend (String) -> dev.cinematv.data.MediaEndpointProbe,
    private val resolveAlternatives: suspend (
        MediaItem, Int, Set<String>, (Int, String) -> Unit
    ) -> PlaybackAlternativeResolution
) {
    suspend fun recover(
        session: PlaybackSession,
        failure: PlaybackFailureKind,
        preference: SmartPlaybackPreference,
        lastPositionMs: Long,
        durationMs: Long,
        recoveryBudgetMs: Long = TOTAL_BUDGET_MS,
        isStillOwner: () -> Boolean,
        persistCheckpoint: suspend (PlaybackSession, Long, Long) -> Unit,
        onProgress: (PlaybackRecoveryProgress, Int, String) -> Unit
    ): PlaybackRecoveryResult {
        if (!isStillOwner() || !sessions.isCurrent(session)) return PlaybackRecoveryResult.Stale
        if (recoveryBudgetMs <= 0L) return PlaybackRecoveryResult.Stopped(
            "自动恢复等待时间已用完。当前来源与进度仍保留，可点重试开启新一轮。"
        )
        val effectivePreference = if (session.sourceSelectionLocked && preference == SmartPlaybackPreference.AUTO)
            SmartPlaybackPreference.ASK else preference
        val item = session.item ?: return PlaybackRecoveryResult.Stopped(
            "直播流暂不可用，请返回直播页检查来源或重试。"
        )
        if (effectivePreference == SmartPlaybackPreference.MANUAL) return PlaybackRecoveryResult.Stopped(
            "手动模式已保留当前来源。可重试，或返回详情手动选择其他片源。"
        )
        when (failure) {
            PlaybackFailureKind.AUTH_RESTRICTED -> return PlaybackRecoveryResult.Stopped(
                "来源要求授权或访问受限，不会自动重试其他来源。可重试或返回详情手动选择。"
            )
            PlaybackFailureKind.RATE_LIMITED -> return PlaybackRecoveryResult.Stopped(
                "请求受到限速，不会自动继续请求来源。请稍后重试或手动选择。"
            )
            PlaybackFailureKind.PROTOCOL -> return PlaybackRecoveryResult.Stopped(
                "来源返回的媒体格式无法确认，不会自动切换。可重试或手动选择。"
            )
            PlaybackFailureKind.UNKNOWN -> return PlaybackRecoveryResult.Stopped(
                "无法安全判断失败原因。可重试或返回详情手动选择片源。"
            )
            else -> Unit
        }

        val found = try { withTimeoutOrNull(recoveryBudgetMs.coerceAtMost(TOTAL_BUDGET_MS)) {
            if (failure != PlaybackFailureKind.DECODER && sessions.tryRefresh(session)) {
                onProgress(PlaybackRecoveryProgress.CHECKING_CURRENT, 0, item.source?.name.orEmpty())
                val refreshed = withTimeoutOrNull(CURRENT_SOURCE_TIMEOUT_MS) {
                    try {
                        refreshCurrent(item)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        if (isAccessRestricted(error)) throw StopRecoveryException(
                            "当前来源要求授权或访问受限，已停止自动尝试。可返回详情手动选择。"
                        )
                        if (error is LibreTvProtocolException) throw StopRecoveryException(
                            "当前来源返回的详情格式无法确认，已停止自动切换。"
                        )
                        null
                    }
                }
                coroutineContext.ensureActive()
                if (!isStillOwner() || !sessions.isCurrent(session)) return@withTimeoutOrNull PlaybackRecoveryResult.Stale
                if (refreshed != null) {
                    val episodeIndex = session.episodeIndex
                    val url = refreshed.episodes.getOrNull(episodeIndex)
                    if (PlaybackRecoveryPolicy.canRetainPosition(item, episodeIndex, refreshed, episodeIndex) &&
                        SourceResolutionPolicy.usableUrl(url.orEmpty()) && url != session.url) {
                        val response = withTimeoutOrNull(SOURCE_PROBE_TIMEOUT_MS) {
                            try { probe(url.orEmpty()) } catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { null }
                        }
                        coroutineContext.ensureActive()
                        if (!isStillOwner() || !sessions.isCurrent(session)) return@withTimeoutOrNull PlaybackRecoveryResult.Stale
                        if (response?.disposition == MediaEndpointDisposition.AUTH_RESTRICTED) {
                            throw StopRecoveryException("当前来源要求授权或访问受限，已停止自动尝试。可返回详情手动选择。")
                        }
                        if (response?.disposition == MediaEndpointDisposition.MEDIA_BYTES_AVAILABLE ||
                            response?.disposition == MediaEndpointDisposition.HLS_PLAYLIST_AVAILABLE) {
                            val position = effectivePosition(session, lastPositionMs)
                            if (session.hasRenderedFirstFrame) persistCheckpoint(session, position, durationMs)
                            coroutineContext.ensureActive()
                            if (!isStillOwner() || !sessions.isCurrent(session)) return@withTimeoutOrNull PlaybackRecoveryResult.Stale
                            val replacement = sessions.switchSource(session, refreshed, url.orEmpty(), episodeIndex,
                                initialPositionMs = position,
                                preserveResumePosition = position > 0L)
                            if (replacement != null) return@withTimeoutOrNull PlaybackRecoveryResult.Switched(
                                previous = session, replacement = replacement, item = refreshed, url = url.orEmpty(),
                                episodeIndex = episodeIndex, positionMs = position,
                                sourceName = refreshed.source?.name.orEmpty(),
                                episodeLabel = label(refreshed, episodeIndex)
                            )
                        }
                    }
                }
            }

            if (failure !in setOf(PlaybackFailureKind.TRANSIENT_NETWORK, PlaybackFailureKind.NOT_FOUND,
                    PlaybackFailureKind.DECODER) || !sessions.canRecover(session)) {
                return@withTimeoutOrNull PlaybackRecoveryResult.Stopped(
                    "当前片源仍未恢复。可重试，或返回详情手动选择其他片源。"
                )
            }
            onProgress(PlaybackRecoveryProgress.CHECKING_ALTERNATIVES, 0, "")
            val resolution = try {
                resolveAlternatives(item, session.episodeIndex, sessions.attemptedSourceUrls(session)) { attempt, name ->
                    if (isStillOwner() && sessions.isCurrent(session))
                        onProgress(PlaybackRecoveryProgress.CHECKING_ALTERNATIVES, attempt, name)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (isAccessRestricted(error)) throw StopRecoveryException(
                    "来源搜索要求授权或访问受限，已停止自动查找。可返回详情手动选择。"
                )
                if (error is LibreTvProtocolException) return@withTimeoutOrNull PlaybackRecoveryResult.Stopped(
                    "来源返回的详情格式无法确认，请手动选择片源。"
                )
                PlaybackAlternativeResolution(emptyList(), emptyList())
            }
            coroutineContext.ensureActive()
            if (!isStillOwner() || !sessions.isCurrent(session)) return@withTimeoutOrNull PlaybackRecoveryResult.Stale

            val offered = resolution.episodeChoices.filter { alternative ->
                alternative.item.source?.url?.let { sessions.canTrySource(session, it) } == true
            }.distinctBy { it.versionId to it.episodeKey }
            val candidateSources = resolution.sourceCandidates.filter { candidate ->
                candidate.item.source?.url?.let { sessions.canTrySource(session, it) } == true
            }.distinctBy { it.versionId }
            val needSameTimeline = session.hasRenderedFirstFrame || session.resumePositionLocked
            val mayAutoSwitch = effectivePreference == SmartPlaybackPreference.AUTO && failure != PlaybackFailureKind.DECODER
            val automatic = offered.firstOrNull { alternative ->
                mayAutoSwitch && if (needSameTimeline) alternative.canAutoSwitchDuringPlayback
                    else alternative.canAutoSwitchBeforeFirstFrame
            }
            if (automatic != null) {
                val sourceUrl = automatic.item.source?.url ?: return@withTimeoutOrNull PlaybackRecoveryResult.Stopped(
                    "备用来源已变化，请返回详情重新选择。"
                )
                if (sessions.trySource(session, sourceUrl)) {
                    onProgress(PlaybackRecoveryProgress.SWITCHING, 0, automatic.item.source.name)
                    val position = if (needSameTimeline) effectivePosition(session, lastPositionMs) else 0L
                    if (session.hasRenderedFirstFrame) persistCheckpoint(session, position, durationMs)
                    coroutineContext.ensureActive()
                    if (!isStillOwner() || !sessions.isCurrent(session)) return@withTimeoutOrNull PlaybackRecoveryResult.Stale
                    val replacement = sessions.switchSource(session, automatic.item, automatic.episodeUrl,
                        automatic.episodeIndex, initialPositionMs = position,
                        preserveResumePosition = needSameTimeline && position > 0L)
                    if (replacement != null) return@withTimeoutOrNull PlaybackRecoveryResult.Switched(
                        previous = session, replacement = replacement, item = automatic.item,
                        url = automatic.episodeUrl, episodeIndex = automatic.episodeIndex, positionMs = position,
                        sourceName = automatic.item.source?.name.orEmpty(),
                        episodeLabel = label(automatic.item, automatic.episodeIndex)
                    )
                }
            }
            PlaybackRecoveryResult.Choices(
                offered.take(MAX_VISIBLE_CHOICES),
                candidateSources,
                when {
                    offered.isNotEmpty() || candidateSources.isNotEmpty() -> "找到可核对的来源。请选择片源与剧集；未确认时间轴会从头播放。"
                    failure == PlaybackFailureKind.DECODER -> "播放器无法读取当前格式。请返回详情手动选择其他片源。"
                    else -> "无法确认同一集的备用链接。请核对片源与剧集；未确认时间轴会从头播放。"
                }
            )
        } } catch (stopped: StopRecoveryException) {
            return PlaybackRecoveryResult.Stopped(stopped.message ?: "已停止自动查找")
        }
        return found ?: PlaybackRecoveryResult.Stopped("查找超时。当前片源与进度已保留，可重试或返回详情手动选择。")
    }

    private fun effectivePosition(session: PlaybackSession, lastPositionMs: Long): Long =
        if (session.hasRenderedFirstFrame) lastPositionMs.coerceAtLeast(0L)
        else session.initialPositionMs.coerceAtLeast(0L)

    private fun isAccessRestricted(error: Throwable): Boolean {
        var current: Throwable? = error
        val seen = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Throwable, Boolean>())
        while (current != null && seen.add(current)) {
            when (current) {
                is LibreTvHttpException -> if (current.status in setOf(401, 403, 407, 429, 451) ||
                    SourceResolutionPolicy.accessDenied(current.serverMessage)) return true
                else -> if (SourceResolutionPolicy.accessDenied(current.message.orEmpty())) return true
            }
            current = current.cause
        }
        return false
    }

    private fun label(item: MediaItem, index: Int): String =
        item.episodeNames.getOrNull(index)?.takeIf(String::isNotBlank)
            ?: if (item.episodes.size > 1) "第 ${index + 1} 集" else "播放"

    private class StopRecoveryException(message: String) : IOException(message)

    companion object {
        const val TOTAL_BUDGET_MS = PlaybackSessionGuard.RECOVERY_BUDGET_MS
        const val CURRENT_SOURCE_TIMEOUT_MS = 7_000L
        const val SOURCE_PROBE_TIMEOUT_MS = 5_500L
        const val MAX_VISIBLE_CHOICES = 6
    }
}
