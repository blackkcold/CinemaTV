package dev.cinematv.ui.tv.focus

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * UI-thread state for remote-driven tab previews. Focus alone never arms a switch.
 * A horizontal key must move focus and be released before the settle timer starts.
 */
internal class TvTabFocusSwitch {
    var focused: Int? = null
        private set
    var pending: Int? = null
        private set
    private var direction = 0
    private var origin: Int? = null
    private var moved: Int? = null
    private var backLatched = false
    var generation = 0L
        private set
    val hasPendingInput: Boolean get() = pending != null || direction != 0

    fun backDown() {
        if (hasPendingInput) {
            cancel()
            backLatched = true
        }
    }

    fun consumeBack(): Boolean {
        if (!backLatched && !hasPendingInput) return false
        backLatched = false
        cancel()
        return true
    }

    fun cancel() {
        backLatched = false
        pending = null
        direction = 0
        origin = null
        moved = null
        generation++
    }

    fun keyDown(index: Int?, delta: Int) {
        // Repeats keep the original key held until its release.
        if (direction == delta && origin != null) {
            pending = null
            generation++
            return
        }
        cancel()
        if (index != null) {
            origin = index
            direction = delta
        }
    }

    fun focus(index: Int) {
        focused = index
        val from = origin
        if (from != null && (index - from) * direction > 0) moved = index
        else if (from != null && index == from) moved = null
        else if (pending != null && pending != index) cancel()
    }

    fun blur() {
        focused = null
        cancel()
    }

    fun keyUp(index: Int?, delta: Int, selected: Int) {
        if (direction != delta) return
        val target = moved?.takeIf { it == index && it != selected }
        cancel()
        pending = target
    }

    fun take(generation: Long, index: Int?, selected: Int): Int? {
        if (generation != this.generation) return null
        val target = pending?.takeIf { it == index && it != selected }
        cancel()
        return target
    }
}

internal val LocalTvTabFocusSwitch = staticCompositionLocalOf<TvTabFocusSwitch?> { null }

/** A deferred navigation entry expires on a newer horizontal input, even if
 * focus has stayed within the navigation row throughout. */
internal data class TvNavigationEntryLease(val acquisition: Long, val tabGeneration: Long?) {
    fun isCurrent(currentAcquisition: Long, currentGeneration: Long?): Boolean =
        acquisition == currentAcquisition && (tabGeneration == null || tabGeneration == currentGeneration)
}
