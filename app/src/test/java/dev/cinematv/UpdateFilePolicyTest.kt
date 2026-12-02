package dev.cinematv

import dev.cinematv.data.update.UpdateFilePolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateFilePolicyTest {
    @Test
    fun keepsTheFileWhileTheInstallerOwnsIt() {
        assertFalse(UpdateFilePolicy.discardOnCleared(awaitingSystem = true))
    }

    @Test
    fun discardsWhenNoInstallerIsPending() {
        assertTrue(UpdateFilePolicy.discardOnCleared(awaitingSystem = false))
    }
}
