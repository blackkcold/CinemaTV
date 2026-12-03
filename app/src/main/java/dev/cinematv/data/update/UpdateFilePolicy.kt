package dev.cinematv.data.update

/**
 * The system installer holds a content URI to the verified APK. Clearing the ViewModel while
 * the installer is in front must not delete the bytes it is about to read; the next
 * check/download pass replaces or removes the file.
 */
object UpdateFilePolicy {
    fun discardOnCleared(awaitingSystem: Boolean): Boolean = !awaitingSystem
}
