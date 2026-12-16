package dev.cinematv.ui.tv.focus

/**
 * Resolve one directional step while a lazy coverflow target may still be composing.
 * A pending target is the logical anchor until focus actually transfers; this makes a
 * quick opposite key cancel the queued destination instead of jumping from the stale card.
 */
internal fun nextCoverflowFocusTarget(
    itemKeys: List<String>,
    focusedKey: String,
    pendingKey: String?,
    direction: Int,
): String? {
    if (itemKeys.isEmpty() || direction !in -1..1 || direction == 0) return null
    val fromIndex = pendingKey?.let(itemKeys::indexOf)?.takeIf { it >= 0 }
        ?: itemKeys.indexOf(focusedKey).takeIf { it >= 0 }
        ?: return null
    val nextIndex = (fromIndex + direction).coerceIn(0, itemKeys.lastIndex)
    return itemKeys.getOrNull(nextIndex)?.takeIf { nextIndex != fromIndex }
}
