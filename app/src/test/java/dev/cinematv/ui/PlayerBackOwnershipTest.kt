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

    @Test
    fun aCanceledOrphanReleaseNeverAdvancesAfterTheGrace() {
        assertFalse(PlayerBackOwnership.ownsRelease(owned = false, composedForMs = 500, canceled = true))
    }

    @Test
    fun aCanceledOwnedReleaseNeverAdvances() {
        assertFalse(PlayerBackOwnership.ownsRelease(owned = true, composedForMs = 0, canceled = true))
    }
}
