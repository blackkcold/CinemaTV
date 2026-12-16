package dev.cinematv.playback

import dev.cinematv.data.MediaDomainMapper
import dev.cinematv.data.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.ParserException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Provider episode IDs and names are scoped to their listing, never portable between sources. */
object PlaybackRecoveryPolicy {
    /** Check cancellation even if an upstream fetch returns after a non-cancellable operation. */
    suspend fun refreshCurrent(
        session: PlaybackSession,
        guard: PlaybackSessionGuard,
        fetch: suspend (MediaItem) -> MediaItem
    ): MediaItem? {
        currentCoroutineContext().ensureActive()
        if (!guard.isCurrent(session)) return null
        val original = session.item ?: return null
        val refreshed = fetch(original)
        currentCoroutineContext().ensureActive()
        return refreshed.takeIf { guard.isCurrent(session) }
    }

    fun canRetainPosition(
        original: MediaItem,
        originalIndex: Int,
        refreshed: MediaItem,
        refreshedIndex: Int
    ): Boolean {
        if (original.source == null || refreshed.source == null ||
            MediaDomainMapper.entryId(original) != MediaDomainMapper.entryId(refreshed)) return false
        if (!original.mediaTypeKnown || !refreshed.mediaTypeKnown || original.isTv != refreshed.isTv) return false
        if (original.seasonNumber != refreshed.seasonNumber ||
            (original.isTv && original.seasonNumber == null)) return false
        val identity = MediaDomainMapper.episodeIdentity(original, originalIndex) ?: return false
        return identity == MediaDomainMapper.episodeIdentity(refreshed, refreshedIndex)
    }
}

enum class PlaybackFailureKind { TRANSIENT_NETWORK, NOT_FOUND, AUTH_RESTRICTED, RATE_LIMITED, PROTOCOL, DECODER, UNKNOWN }

/** Classifies status before recovery. Error messages and signed URLs are never inspected or exposed. */
@androidx.annotation.OptIn(UnstableApi::class)
object PlaybackFailureClassifier {
    fun classify(error: PlaybackException): PlaybackFailureKind {
        var cause: Throwable? = error
        val seen = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Throwable, Boolean>())
        while (cause != null && seen.add(cause)) {
            when (cause) {
                is HttpDataSource.InvalidResponseCodeException -> return when (cause.responseCode) {
                    401, 403, 407, 451 -> PlaybackFailureKind.AUTH_RESTRICTED
                    429 -> PlaybackFailureKind.RATE_LIMITED
                    404, 410 -> PlaybackFailureKind.NOT_FOUND
                    408, 500, 502, 503, 504 -> PlaybackFailureKind.TRANSIENT_NETWORK
                    else -> PlaybackFailureKind.UNKNOWN
                }
                is HttpDataSource.InvalidContentTypeException, is ParserException -> PlaybackFailureKind.PROTOCOL
            }
            cause = cause.cause
        }
        return when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> PlaybackFailureKind.TRANSIENT_NETWORK
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> PlaybackFailureKind.UNKNOWN
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED -> PlaybackFailureKind.PROTOCOL
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED -> PlaybackFailureKind.DECODER
            else -> PlaybackFailureKind.UNKNOWN
        }
    }
}
