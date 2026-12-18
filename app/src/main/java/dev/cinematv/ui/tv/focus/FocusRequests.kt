package dev.cinematv.ui.tv.focus

import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester

/**
 * Retry a focus request across composition frames until it is actually accepted.
 *
 * Dialog windows and lazy lists can attach their focus targets after the caller's effect
 * starts. Checking the returned Boolean (not just absence of an exception) lets the retry
 * continue when a real target is not available yet. A missing target never crashes and
 * never steals focus after [isCurrent] becomes false.
 */
internal suspend fun awaitFocus(
    requester: FocusRequester,
    maxFrames: Int = 6,
    isCurrent: () -> Boolean = { true },
): Boolean {
    repeat(maxFrames) {
        if (!isCurrent()) return false
        if (runCatching { requester.requestFocus() }.getOrDefault(false)) return true
        withFrameNanos { }
    }
    return isCurrent() && runCatching { requester.requestFocus() }.getOrDefault(false)
}
