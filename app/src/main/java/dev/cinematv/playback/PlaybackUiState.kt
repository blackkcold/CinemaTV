package dev.cinematv.playback

/** User preference for what to do after a verified playback failure. */
enum class SmartPlaybackPreference { AUTO, ASK, MANUAL }

enum class PlaybackAvailabilityStage { IDLE, CHECKING, READY, UNKNOWN, UNAVAILABLE }
enum class PlaybackMatchConfidence { CONFIRMED, NEEDS_CONFIRMATION, UNKNOWN }

data class PlaybackAvailabilityAlternativeUi(
    val versionId: String,
    val episodeKey: String,
    val sourceName: String,
    val episodeLabel: String,
    val confidence: PlaybackMatchConfidence,
    val endpointAvailable: Boolean,
    val endpointUnknown: Boolean
)

/** UI-safe status for one explicitly selected episode; contains no playback URL. */
data class PlaybackAvailabilityUiState(
    val episodeIndex: Int? = null,
    val stage: PlaybackAvailabilityStage = PlaybackAvailabilityStage.IDLE,
    val label: String = "",
    val isChecking: Boolean = false,
    val sourceName: String = "",
    val alternatives: List<PlaybackAvailabilityAlternativeUi> = emptyList()
)

enum class PlaybackRecoveryStage {
    IDLE, CHECKING_CURRENT, CHECKING_ALTERNATIVES, AWAITING_CHOICE, SWITCHING, FAILED
}

/** UI-safe recovery state; candidate IDs are opaque version digests, never arbitrary URLs. */
data class PlaybackRecoveryUiState(
    val stage: PlaybackRecoveryStage = PlaybackRecoveryStage.IDLE,
    val attempt: Int = 0,
    val limit: Int = 0,
    val sourceName: String = "",
    val message: String = "",
    val canCancel: Boolean = false,
    val needsChoice: Boolean = false,
    val candidates: List<PlaybackAlternativeUi> = emptyList()
)

data class PlaybackAlternativeUi(
    val versionId: String,
    val episodeKey: String,
    val sourceName: String,
    val episodeLabel: String,
    val episodeIndex: Int,
    val identityConfirmed: Boolean,
    /** The user can confirm this exact, non-generic episode candidate before switching. */
    val canConfirmEpisode: Boolean,
    val sameTimelineConfirmed: Boolean,
    val endpointAvailable: Boolean
)
