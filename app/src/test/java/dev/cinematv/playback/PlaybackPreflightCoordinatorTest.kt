package dev.cinematv.playback

import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class PlaybackPreflightCoordinatorTest {
    @Test fun cancellingBeforeDebouncePreventsAnyNetworkOperation() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val coordinator = PlaybackPreflightCoordinator(scope, debounceMs = 200)
        val calls = AtomicInteger()
        val states = Collections.synchronizedList(mutableListOf<PlaybackAvailabilityUiState>())
        try {
            coordinator.start(episodeIndex = 0, sourceName = "Synthetic", isStillOwner = { true },
                inspect = { _ -> calls.incrementAndGet(); PlaybackAvailabilityUiState(0, PlaybackAvailabilityStage.READY) },
                publish = states::add)
            coordinator.cancel()
            delay(250)
            assertEquals(0, calls.get())
            assertEquals(listOf(PlaybackAvailabilityStage.CHECKING), states.map { it.stage })
        } finally { coordinator.cancel(); scope.cancel() }
    }

    @Test fun responseAfterLeavingDetailCannotReplaceTheOwnedState() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val coordinator = PlaybackPreflightCoordinator(scope, debounceMs = 0)
        val owner = AtomicBoolean(true)
        val entered = CompletableDeferred<Unit>()
        val response = CompletableDeferred<PlaybackAvailabilityUiState>()
        val states = Collections.synchronizedList(mutableListOf<PlaybackAvailabilityUiState>())
        try {
            coordinator.start(episodeIndex = 3, sourceName = "Synthetic", isStillOwner = owner::get,
                inspect = { _ -> entered.complete(Unit); response.await() }, publish = states::add)
            withTimeout(1000) { entered.await() }
            owner.set(false)
            response.complete(PlaybackAvailabilityUiState(3, PlaybackAvailabilityStage.READY, "late response"))
            delay(30)
            assertEquals(listOf(PlaybackAvailabilityStage.CHECKING), states.map { it.stage })
        } finally { coordinator.cancel(); scope.cancel() }
    }
}
