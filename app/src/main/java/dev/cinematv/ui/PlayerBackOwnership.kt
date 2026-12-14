package dev.cinematv.ui

/**
 * A player Back release that this window did not own (no matching DOWN) is normally a
 * previous route's release and must not advance the new player's ladder. After a short
 * composition grace, a lone UP is a real input from an OEM or injected path and should advance
 * once instead of becoming a dead key.
 */
internal object PlayerBackOwnership {
    const val GRACE_MS = 200L

    fun ownsRelease(owned: Boolean, composedForMs: Long, canceled: Boolean = false): Boolean =
        !canceled && (owned || composedForMs > GRACE_MS)
}
