package dev.cinematv.playback

import dev.cinematv.data.MediaDomainMapper
import dev.cinematv.data.MediaItem

/** Immutable identity captured by a player and by every asynchronous playback operation. */
class PlaybackSession internal constructor(
    val generation: Long,
    val item: MediaItem?,
    val url: String,
    val episodeIndex: Int,
    val autoPlay: Boolean = true,
    val initialPositionMs: Long = 0L,
    val sourceSelectionLocked: Boolean = false,
    recoveryReplacement: Boolean = false,
) {
    @Volatile internal var hasRenderedFirstFrame: Boolean = false
        private set
    /** A saved resume offset is a promise; never discard it before a frame or verified timeline. */
    val resumePositionLocked: Boolean = initialPositionMs > 0L
    internal var isRecoveryReplacement: Boolean = recoveryReplacement
        private set

    internal fun markRenderedFirstFrame(): Boolean {
        if (hasRenderedFirstFrame) return false
        hasRenderedFirstFrame = true
        return true
    }

    internal fun completeRecoveryReplacement() { isRecoveryReplacement = false }

    internal var resumeOnReplacement: Boolean = autoPlay
        private set
    @Volatile private var recoveryIntentFrozen: Boolean = false
    val isRecoveryIntentFrozen: Boolean get() = recoveryIntentFrozen

    /** Preserve the user's intent before stopping a stalled decoder; engine callbacks may say paused. */
    internal fun freezeForRecovery(playWhenReady: Boolean, outputSuppressed: Boolean) {
        resumeOnReplacement = playWhenReady && !outputSuppressed
        recoveryIntentFrozen = true
    }

    internal fun unfreezeRecoveryIntent() { recoveryIntentFrozen = false }

    /** Mutable output intent belongs to this identity, never to a newer player's callbacks. */
    internal fun recordPlayIntent(playWhenReady: Boolean, outputSuppressed: Boolean) {
        if (recoveryIntentFrozen) return
        resumeOnReplacement = playWhenReady && !outputSuppressed
    }
    val mediaKey: String? = item?.let(MediaDomainMapper::entryId)
    // Use the same source/season/episode identity as persistence, never the mutable playlist ordinal.
    val checkpointKey: String? = item?.takeIf {
        MediaDomainMapper.episodeIdentity(it, episodeIndex) != null
    }?.let { MediaDomainMapper.episodeId(it, episodeIndex) }
}

/** Main-thread owner of playback generations and the two-alternative failover budget. */
class PlaybackSessionGuard(private val monotonicNowMs: () -> Long = {
    android.os.SystemClock.elapsedRealtime()
}) {
    private var generation = 0L
    private var current: PlaybackSession? = null
    private var returnedDetail: PlaybackSession? = null
    private val checkpointOwners = linkedMapOf<String, Long>()
    private val attemptedSources = mutableSetOf<String>()
    private var remainingAlternatives = 0
    private var refreshAttempted = false
    /** Shared across same-source refreshes and automatic replacement sessions until a frame plays. */
    private var recoveryDeadlineMs: Long? = null

    fun start(item: MediaItem?, url: String, episodeIndex: Int = 0, initialPositionMs: Long = 0L,
        sourceSelectionLocked: Boolean = false): PlaybackSession {
        returnedDetail = null
        attemptedSources.clear()
        refreshAttempted = false
        recoveryDeadlineMs = null
        item?.source?.url?.let(attemptedSources::add)
        remainingAlternatives = if (item == null) 0 else 2
        return activate(item, url, episodeIndex, initialPositionMs = initialPositionMs,
            sourceSelectionLocked = sourceSelectionLocked)
    }

    fun invalidate(returningToDetail: Boolean = false) {
        generation++
        returnedDetail = if (returningToDetail) current else null
        current = null
        attemptedSources.clear()
        refreshAttempted = false
        recoveryDeadlineMs = null
        remainingAlternatives = 0
    }

    fun isCurrent(session: PlaybackSession): Boolean = current === session

    /** Starts or reads the one deadline shared by this pre-first-frame recovery chain. */
    fun remainingRecoveryBudgetMs(session: PlaybackSession,
        totalBudgetMs: Long = RECOVERY_BUDGET_MS): Long? {
        if (!isCurrent(session) || totalBudgetMs <= 0L) return null
        val now = monotonicNowMs()
        val deadline = recoveryDeadlineMs ?: (now + totalBudgetMs).also { recoveryDeadlineMs = it }
        return (deadline - now).coerceIn(0L, totalBudgetMs)
    }

    /** Reads a started chain's remaining time without starting one for ordinary playback. */
    fun existingRecoveryBudgetMs(session: PlaybackSession): Long? {
        if (!isCurrent(session)) return null
        val deadline = recoveryDeadlineMs ?: return null
        return (deadline - monotonicNowMs()).coerceAtLeast(0L)
    }

    /** An explicit Retry is a fresh, user-owned attempt with a new bounded budget. */
    fun beginExplicitRecoveryRetry(session: PlaybackSession,
        totalBudgetMs: Long = RECOVERY_BUDGET_MS): Boolean {
        if (!isCurrent(session) || totalBudgetMs <= 0L) return false
        recoveryDeadlineMs = monotonicNowMs() + totalBudgetMs
        attemptedSources.clear()
        session.item?.source?.url?.let(attemptedSources::add)
        refreshAttempted = false
        remainingAlternatives = if (session.item == null) 0 else MAX_ALTERNATIVES
        return true
    }

    /** A rendered replacement frame closes the previous recovery chain. */
    fun onRenderedFirstFrame(session: PlaybackSession): Boolean {
        if (!isCurrent(session) || !session.markRenderedFirstFrame()) return false
        if (session.isRecoveryReplacement) {
            recoveryDeadlineMs = null
            attemptedSources.clear()
            session.item?.source?.url?.let(attemptedSources::add)
            refreshAttempted = false
            remainingAlternatives = if (session.item == null) 0 else MAX_ALTERNATIVES
            session.completeRecoveryReplacement()
        }
        return true
    }

    /** Only the player just dismissed with Back may refresh its returned detail checkpoint. */
    fun canUpdateReturnedDetail(session: PlaybackSession): Boolean =
        current == null && returnedDetail === session && session.item != null

    /** Final saves survive navigation unless that source episode restarted. Unknown identity cannot save. */
    fun canPersistCheckpoint(session: PlaybackSession): Boolean = session.checkpointKey?.let {
        checkpointOwners[it] == session.generation
    } == true

    /** A restarted session cannot replace the old checkpoint until Media3 renders its first frame. */
    fun canPersistStartedCheckpoint(session: PlaybackSession): Boolean =
        session.hasRenderedFirstFrame && canPersistCheckpoint(session)

    fun canRecover(session: PlaybackSession): Boolean =
        isCurrent(session) && session.item != null && remainingAlternatives > 0

    fun canTrySource(session: PlaybackSession, sourceUrl: String): Boolean =
        canRecover(session) && sourceUrl !in attemptedSources

    /** In-memory source origins already consumed by this route; callers must never log or display them. */
    fun attemptedSourceUrls(session: PlaybackSession): Set<String> =
        if (isCurrent(session)) attemptedSources.toSet() else emptySet()

    /** At most one own-source refresh across replacement generations; stale jobs cannot consume it. */
    fun tryRefresh(session: PlaybackSession): Boolean {
        if (!isCurrent(session) || session.item?.source == null || refreshAttempted) return false
        refreshAttempted = true
        return true
    }

    /** A suspended older recovery cannot consume the next player's retry budget. */
    fun trySource(session: PlaybackSession, sourceUrl: String): Boolean {
        if (!canTrySource(session, sourceUrl)) return false
        attemptedSources.add(sourceUrl)
        remainingAlternatives--
        return true
    }

    /** Invalidate callbacks from the failed player while retaining this session's retry budget. */
    fun switchSource(session: PlaybackSession, item: MediaItem, url: String,
        episodeIndex: Int = session.episodeIndex,
        initialPositionMs: Long = 0L,
        preserveResumePosition: Boolean = session.resumePositionLocked,
        sourceSelectionLocked: Boolean = session.sourceSelectionLocked): PlaybackSession? {
        if (!isCurrent(session)) return null
        if (episodeIndex !in item.episodes.indices) return null
        val startAt = initialPositionMs.coerceAtLeast(0L)
        val lockedPosition = if (preserveResumePosition) startAt else 0L
        return activate(item, url, episodeIndex, autoPlay = session.resumeOnReplacement,
            initialPositionMs = lockedPosition, sourceSelectionLocked = sourceSelectionLocked,
            recoveryReplacement = true)
    }

    private fun activate(item: MediaItem?, url: String, episodeIndex: Int, autoPlay: Boolean = true,
        initialPositionMs: Long = 0L, sourceSelectionLocked: Boolean = false,
        recoveryReplacement: Boolean = false): PlaybackSession =
        PlaybackSession(++generation, item, url, episodeIndex, autoPlay, initialPositionMs.coerceAtLeast(0L),
            sourceSelectionLocked, recoveryReplacement).also { session ->
            current = session
            session.checkpointKey?.let { checkpointOwners[it] = session.generation }
            trimCheckpointOwners(session)
        }

    private fun trimCheckpointOwners(active: PlaybackSession) {
        if (checkpointOwners.size <= MAX_CHECKPOINT_OWNERS) return
        val keep = setOfNotNull(active.checkpointKey, returnedDetail?.checkpointKey)
        val iterator = checkpointOwners.keys.iterator()
        while (checkpointOwners.size > MAX_CHECKPOINT_OWNERS && iterator.hasNext()) {
            val key = iterator.next()
            if (key !in keep) iterator.remove()
        }
    }

    companion object {
        const val MAX_ALTERNATIVES = 2
        const val RECOVERY_BUDGET_MS = 30_000L
        private const val MAX_CHECKPOINT_OWNERS = 512
    }
}
