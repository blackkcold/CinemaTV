package dev.cinematv.domain.navigation

/** Stable settings groups shared by TV and phone navigation. */
enum class SettingsSection {
    CONNECTION, SOURCES, PLAYBACK, DISPLAY, LIBRARY, HELP
}

/** Concrete destinations that currently have a real settings surface. */
enum class SettingsTarget(val section: SettingsSection) {
    OVERVIEW(SettingsSection.CONNECTION),
    SERVER_CONNECTION(SettingsSection.CONNECTION),
    VOD_SOURCES(SettingsSection.SOURCES),
    LIVE_SUBSCRIPTION(SettingsSection.SOURCES),
    SOURCE_LIST_SUBSCRIPTIONS(SettingsSection.SOURCES),
    SMART_PLAYBACK(SettingsSection.PLAYBACK),
    DISPLAY_MOTION(SettingsSection.DISPLAY),
    LIBRARY_MANAGEMENT(SettingsSection.LIBRARY),
    RECOMMENDATIONS(SettingsSection.LIBRARY),
    UPDATES(SettingsSection.HELP),
    DIAGNOSTICS(SettingsSection.HELP)
}

/** App route that opened settings. It contains no focus or UI object references. */
enum class SettingsReturnAnchor {
    HOME, EXPLORE, MOVIES, SERIES, SEARCH, LIVE, LIBRARY, DETAIL, PLAYER
}

/**
 * A typed destination and return route for a settings task. The target must belong to its group,
 * preventing stale integer/wire-name pairs from selecting an unrelated panel.
 */
data class SettingsDestination(
    val section: SettingsSection,
    val target: SettingsTarget,
    val returnAnchor: SettingsReturnAnchor = SettingsReturnAnchor.HOME
) {
    init {
        require(target.section == section) { "设置目标与分组不匹配" }
    }

    companion object {
        fun fromWireName(name: String, anchor: SettingsReturnAnchor = SettingsReturnAnchor.HOME): SettingsDestination? {
            val target = when (name.trim().lowercase()) {
                "connection" -> SettingsTarget.SERVER_CONNECTION
                "sources" -> SettingsTarget.VOD_SOURCES
                "display" -> SettingsTarget.DISPLAY_MOTION
                "updates" -> SettingsTarget.UPDATES
                "developer", "advanced" -> SettingsTarget.DIAGNOSTICS
                "recommendations" -> SettingsTarget.RECOMMENDATIONS
                "library" -> SettingsTarget.LIBRARY_MANAGEMENT
                "subscriptions" -> SettingsTarget.SOURCE_LIST_SUBSCRIPTIONS
                "live", "live-subscription" -> SettingsTarget.LIVE_SUBSCRIPTION
                "playback" -> SettingsTarget.SMART_PLAYBACK
                else -> null
            } ?: return null
            return SettingsDestination(target.section, target, anchor)
        }
    }
}
