package dev.cinematv.domain.navigation

/** Routes safe to remember across Activity recreation. PLAYER is intentionally not a route. */
enum class RestorableRoute {
    HOME, EXPLORE, MOVIES, SERIES, SEARCH, LIVE, LIBRARY, SETTINGS, DETAIL
}

/**
 * Minimal process-restoration data. It contains only route enums and a locally generated library
 * entry key. It must never grow to include query text, passwords, service addresses, media URLs,
 * or playback position.
 */
data class RouteRestorationState(
    val route: RestorableRoute,
    val entryId: String? = null,
    val detailReturnRoute: RestorableRoute? = null,
    val settingsSection: SettingsSection? = null,
    val settingsTarget: SettingsTarget? = null,
    val settingsReturnAnchor: SettingsReturnAnchor? = null
)

/** Sanitizes saved state before applying it to the live route owner. */
object RouteRestorationPolicy {
    private const val VERSION = "1"
    private const val VERSION_KEY = "cinematv.route.version"
    private const val ROUTE_KEY = "cinematv.route.page"
    private const val ENTRY_KEY = "cinematv.route.entry"
    private const val DETAIL_RETURN_KEY = "cinematv.route.detail_return"
    private const val SETTINGS_SECTION_KEY = "cinematv.route.settings_section"
    private const val SETTINGS_TARGET_KEY = "cinematv.route.settings_target"
    private const val SETTINGS_ANCHOR_KEY = "cinematv.route.settings_anchor"
    val bundleKeys: Set<String> = setOf(VERSION_KEY, ROUTE_KEY, ENTRY_KEY, DETAIL_RETURN_KEY,
        SETTINGS_SECTION_KEY, SETTINGS_TARGET_KEY, SETTINGS_ANCHOR_KEY)
    private val entryIdPattern = Regex("entry:[0-9a-f]{64}")

    fun isSafeEntryId(value: String?): Boolean = value != null && entryIdPattern.matches(value)

    /** A null result means this Activity state did not contain our route payload. */
    fun decode(values: Map<String, String>): RouteRestorationState? {
        if (values[VERSION_KEY] == null) return null
        if (values[VERSION_KEY] != VERSION) return RouteRestorationState(RestorableRoute.HOME)
        val route = values[ROUTE_KEY]?.let { runCatching { RestorableRoute.valueOf(it) }.getOrNull() }
            ?: return RouteRestorationState(RestorableRoute.HOME)
        val entryId = values[ENTRY_KEY]
        if (entryId != null && !isSafeEntryId(entryId)) return RouteRestorationState(RestorableRoute.HOME)
        val section = values[SETTINGS_SECTION_KEY]?.let { runCatching { SettingsSection.valueOf(it) }.getOrNull() }
        val target = values[SETTINGS_TARGET_KEY]?.let { runCatching { SettingsTarget.valueOf(it) }.getOrNull() }
        val anchor = values[SETTINGS_ANCHOR_KEY]?.let { runCatching { SettingsReturnAnchor.valueOf(it) }.getOrNull() }
        val detailReturn = values[DETAIL_RETURN_KEY]?.let { runCatching { RestorableRoute.valueOf(it) }.getOrNull() }
        return RouteRestorationState(route, entryId, detailReturn, section, target, anchor)
    }

    /** Only these fields are serialized into the Activity's saved-state Bundle. */
    fun encode(state: RouteRestorationState): Map<String, String> = buildMap {
        put(VERSION_KEY, VERSION)
        put(ROUTE_KEY, state.route.name)
        state.entryId?.takeIf(::isSafeEntryId)?.let { put(ENTRY_KEY, it) }
        state.detailReturnRoute?.let { put(DETAIL_RETURN_KEY, it.name) }
        state.settingsSection?.let { put(SETTINGS_SECTION_KEY, it.name) }
        state.settingsTarget?.let { put(SETTINGS_TARGET_KEY, it.name) }
        state.settingsReturnAnchor?.let { put(SETTINGS_ANCHOR_KEY, it.name) }
    }

    /**
     * Detail and player routes require a matching local entry. A settings screen that used to
     * return to DETAIL is retained only when that entry still exists; PLAYER is always reduced to
     * a safe detail return and can never auto-start playback.
     */
    fun normalize(state: RouteRestorationState?, hasLocalEntry: Boolean): RouteRestorationState? {
        state ?: return null
        val entryIsAvailable = isSafeEntryId(state.entryId) && hasLocalEntry
        return when (state.route) {
            RestorableRoute.DETAIL -> if (entryIsAvailable) state.copy(
                detailReturnRoute = safeBrowseRoute(state.detailReturnRoute),
                settingsSection = null,
                settingsTarget = null,
                settingsReturnAnchor = null
            ) else RouteRestorationState(RestorableRoute.HOME)
            RestorableRoute.SETTINGS -> {
                val section = state.settingsSection ?: return RouteRestorationState(RestorableRoute.HOME)
                val target = state.settingsTarget ?: return RouteRestorationState(RestorableRoute.HOME)
                if (target.section != section) return RouteRestorationState(RestorableRoute.HOME)
                val requestedAnchor = state.settingsReturnAnchor ?: SettingsReturnAnchor.HOME
                val needsDetail = requestedAnchor == SettingsReturnAnchor.DETAIL ||
                    requestedAnchor == SettingsReturnAnchor.PLAYER
                val anchor = if (needsDetail && entryIsAvailable) SettingsReturnAnchor.DETAIL
                    else if (needsDetail) SettingsReturnAnchor.HOME else requestedAnchor
                state.copy(
                    entryId = state.entryId.takeIf { needsDetail && entryIsAvailable },
                    detailReturnRoute = if (needsDetail && entryIsAvailable)
                        safeBrowseRoute(state.detailReturnRoute) else null,
                    settingsSection = section,
                    settingsTarget = target,
                    settingsReturnAnchor = anchor
                )
            }
            else -> RouteRestorationState(state.route)
        }
    }

    private fun safeBrowseRoute(route: RestorableRoute?): RestorableRoute = when (route) {
        RestorableRoute.EXPLORE, RestorableRoute.MOVIES, RestorableRoute.SERIES,
        RestorableRoute.SEARCH, RestorableRoute.LIVE, RestorableRoute.LIBRARY -> route
        else -> RestorableRoute.HOME
    }
}
