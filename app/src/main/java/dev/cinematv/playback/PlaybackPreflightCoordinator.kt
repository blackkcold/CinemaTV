package dev.cinematv.playback

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.coroutineContext

/** Owns only debounce, cancellation and stale-owner suppression for an explicit detail check. */
class PlaybackPreflightCoordinator(
    private val scope: CoroutineScope,
    private val debounceMs: Long = 350L
) {
    private var generation = 0L
    private var job: Job? = null

    fun start(
        episodeIndex: Int,
        sourceName: String,
        isStillOwner: () -> Boolean,
        inspect: suspend (publishPartial: (PlaybackAvailabilityUiState) -> Unit) -> PlaybackAvailabilityUiState,
        publish: (PlaybackAvailabilityUiState) -> Unit
    ) {
        cancel()
        val request = ++generation
        publish(PlaybackAvailabilityUiState(
            episodeIndex = episodeIndex,
            stage = PlaybackAvailabilityStage.CHECKING,
            label = "正在检查第 ${episodeIndex + 1} 集",
            isChecking = true,
            sourceName = sourceName
        ))
        job = scope.launch {
            var latest = PlaybackAvailabilityUiState(
                episodeIndex = episodeIndex,
                stage = PlaybackAvailabilityStage.CHECKING,
                label = "正在检查第 ${episodeIndex + 1} 集",
                isChecking = true,
                sourceName = sourceName
            )
            val publishPartial: (PlaybackAvailabilityUiState) -> Unit = { state ->
                if (request == generation && isStillOwner()) {
                    latest = state.copy(isChecking = true)
                    publish(latest)
                }
            }
            try {
                delay(debounceMs)
                if (request != generation || !isStillOwner()) return@launch
                val result = withTimeout(CHECK_TIMEOUT_MS) { inspect(publishPartial) }
                coroutineContext.ensureActive()
                if (request == generation && isStillOwner()) publish(result.copy(isChecking = false))
            } catch (_: TimeoutCancellationException) {
                if (request == generation && isStillOwner()) publish(latest.copy(
                    stage = PlaybackAvailabilityStage.UNKNOWN,
                    label = "检查超时 · 可直接播放或手动选择",
                    isChecking = false
                ))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (request == generation && isStillOwner()) {
                    publish(PlaybackAvailabilityUiState(
                        episodeIndex = episodeIndex,
                        stage = PlaybackAvailabilityStage.UNKNOWN,
                        label = "检查未完成，可直接播放或手动选择片源",
                        sourceName = sourceName
                    ))
                }
            } finally {
                if (request == generation) job = null
            }
        }
    }

    fun cancel() {
        generation++
        job?.cancel()
        job = null
    }

    companion object { const val CHECK_TIMEOUT_MS = 8_000L }
}
