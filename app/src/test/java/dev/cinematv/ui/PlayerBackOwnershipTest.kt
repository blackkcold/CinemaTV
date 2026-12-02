package dev.cinematv.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerBackOwnershipTest {
    @Test
    fun anOwnedReleaseAlwaysAdvances() {
        assertTrue(PlayerBackOwnership.ownsRelease(owned = true, composedForMs = 0))
    }

    @Test
    fun aFreshUnrelatedReleaseIsRejected() {
        assertFalse(PlayerBackOwnership.ownsRelease(owned = false, composedForMs = 199))
    }

    @Test
    fun anOrphanReleaseAfterTheGraceAdvancesOnceInsteadOfGoingDead() {
        assertTrue(PlayerBackOwnership.ownsRelease(owned = false, composedForMs = 201))
    }
}
