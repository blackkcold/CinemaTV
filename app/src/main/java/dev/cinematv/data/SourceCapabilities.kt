package dev.cinematv.data

/** Bounded source capability summary; never exposes a source URL or provider payload. */
data class SourceCapabilities(
    val connected: Boolean,
    val authorized: Boolean,
    val enabledVodCount: Int,
    val enabledLiveCount: Int
) {
    val canSearchVod: Boolean get() = connected && authorized && enabledVodCount > 0
    val canOpenLive: Boolean get() = connected && authorized && enabledLiveCount > 0
    val needsVodSource: Boolean get() = connected && authorized && enabledVodCount == 0
}
