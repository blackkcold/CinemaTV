package dev.cinematv.ui.tv

/** A deterministic, saveable LRU window for detail-page UI snapshots. */
internal data class DetailRouteWindow(
    val retained: List<String>,
    val evicted: List<String>,
)

internal fun retainRecentDetailRoute(
    previous: List<String>,
    currentRoute: String,
    maximum: Int = 2,
): DetailRouteWindow {
    require(maximum > 0) { "At least the active detail route must be retained" }
    val ordered = previous.asSequence()
        .filter { it.startsWith("DETAIL:") && it.length > "DETAIL:".length }
        .distinct()
        .toMutableList()
    if (currentRoute.startsWith("DETAIL:") && currentRoute.length > "DETAIL:".length) {
        ordered.remove(currentRoute)
        ordered.add(currentRoute)
    }
    val evicted = if (ordered.size > maximum) ordered.take(ordered.size - maximum) else emptyList()
    return DetailRouteWindow(ordered.drop(evicted.size), evicted)
}
