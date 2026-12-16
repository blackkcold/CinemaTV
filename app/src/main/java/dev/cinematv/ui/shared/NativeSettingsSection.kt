package dev.cinematv.ui.shared

import dev.cinematv.Page
import dev.cinematv.domain.navigation.SettingsDestination
import dev.cinematv.domain.navigation.SettingsReturnAnchor
import dev.cinematv.domain.navigation.SettingsSection
import dev.cinematv.domain.navigation.SettingsTarget

/** Six first-level groups; concrete, existing tasks stay addressable as typed targets. */
enum class NativeSettingsSection(
    val index: Int,
    val wireName: String,
    val title: String,
    val defaultTarget: SettingsTarget
) {
    CONNECTION(0, "connection", "连接服务", SettingsTarget.SERVER_CONNECTION),
    SOURCES(1, "sources", "片源与直播", SettingsTarget.VOD_SOURCES),
    PLAYBACK(2, "playback", "播放与换源", SettingsTarget.SMART_PLAYBACK),
    DISPLAY(3, "display", "画面与动效", SettingsTarget.DISPLAY_MOTION),
    LIBRARY(4, "library", "片库与推荐", SettingsTarget.LIBRARY_MANAGEMENT),
    HELP(5, "help", "更新与帮助", SettingsTarget.UPDATES);

    val domainSection: SettingsSection
        get() = when (this) {
            CONNECTION -> SettingsSection.CONNECTION
            SOURCES -> SettingsSection.SOURCES
            PLAYBACK -> SettingsSection.PLAYBACK
            DISPLAY -> SettingsSection.DISPLAY
            LIBRARY -> SettingsSection.LIBRARY
            HELP -> SettingsSection.HELP
        }

    fun destination(
        target: SettingsTarget = defaultTarget,
        anchor: SettingsReturnAnchor = SettingsReturnAnchor.HOME
    ): SettingsDestination = SettingsDestination(domainSection, target, anchor)

    companion object {
        fun fromDomain(section: SettingsSection): NativeSettingsSection = when (section) {
            SettingsSection.CONNECTION -> CONNECTION
            SettingsSection.SOURCES -> SOURCES
            SettingsSection.PLAYBACK -> PLAYBACK
            SettingsSection.DISPLAY -> DISPLAY
            SettingsSection.LIBRARY -> LIBRARY
            SettingsSection.HELP -> HELP
        }

        fun fromWireName(name: String): NativeSettingsSection? =
            SettingsDestination.fromWireName(name)?.let { fromDomain(it.section) }

        /** Keeps old deep-link names bound to their original concrete task. */
        fun destinationFromWireName(
            name: String,
            anchor: SettingsReturnAnchor = SettingsReturnAnchor.HOME
        ): SettingsDestination? = SettingsDestination.fromWireName(name, anchor)

        fun fromIndex(index: Int): NativeSettingsSection =
            entries.firstOrNull { it.index == index } ?: CONNECTION

        // Source-compatible aliases for older callers. The actual menu only shows six groups.
        @Deprecated("Use HELP")
        val UPDATES: NativeSettingsSection get() = HELP
        @Deprecated("Use HELP")
        val DEVELOPER: NativeSettingsSection get() = HELP
        @Deprecated("Use LIBRARY")
        val RECOMMENDATIONS: NativeSettingsSection get() = LIBRARY
        @Deprecated("Use SOURCES")
        val SUBSCRIPTIONS: NativeSettingsSection get() = SOURCES
    }
}

fun Page.toSettingsReturnAnchor(): SettingsReturnAnchor = when (this) {
    Page.HOME -> SettingsReturnAnchor.HOME
    Page.EXPLORE -> SettingsReturnAnchor.EXPLORE
    Page.MOVIES -> SettingsReturnAnchor.MOVIES
    Page.SERIES -> SettingsReturnAnchor.SERIES
    Page.SEARCH -> SettingsReturnAnchor.SEARCH
    Page.LIVE -> SettingsReturnAnchor.LIVE
    Page.LIBRARY -> SettingsReturnAnchor.LIBRARY
    Page.DETAIL -> SettingsReturnAnchor.DETAIL
    Page.PLAYER -> SettingsReturnAnchor.PLAYER
    Page.SETTINGS -> SettingsReturnAnchor.HOME
}
