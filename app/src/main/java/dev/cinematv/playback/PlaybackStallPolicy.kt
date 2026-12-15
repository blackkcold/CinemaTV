package dev.cinematv.playback

/** Distinguishes a slow first frame from a stall after playback has already started. */
object PlaybackStallPolicy {
    const val FIRST_FRAME_TIMEOUT_MS = 18_000L
    const val REBUFFER_TIMEOUT_MS = 12_000L

    fun shouldWatch(
        state: Int,
        stateBuffering: Int,
        stateReady: Int,
        stateEnded: Int,
        wantsPlayback: Boolean,
        hasRenderedFirstFrame: Boolean,
        outputSuppressed: Boolean = false,
    ): Boolean {
        if (!wantsPlayback || outputSuppressed || state == stateEnded) return false
        if (hasRenderedFirstFrame) return state == stateBuffering
        // Before the first rendered frame, remain bounded even if Media3 briefly reaches READY.
        return state == stateBuffering || state == stateReady
    }

    fun timeoutMs(hasRenderedFirstFrame: Boolean, recoveryBudgetRemainingMs: Long? = null): Long {
        val stallTimeout = if (hasRenderedFirstFrame) REBUFFER_TIMEOUT_MS else FIRST_FRAME_TIMEOUT_MS
        return recoveryBudgetRemainingMs?.let { minOf(stallTimeout, it.coerceAtLeast(0L)) } ?: stallTimeout
    }
}
