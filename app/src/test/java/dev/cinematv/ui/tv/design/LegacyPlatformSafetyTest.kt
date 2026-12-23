package dev.cinematv.ui.tv.design

import dev.cinematv.ui.shared.readPlatformHint
import org.junit.Assert.*
import org.junit.Test

class LegacyPlatformSafetyTest {
    @Test fun missingOrFailingServiceUsesFallbackWithoutSwallowingErrors() {
        assertEquals(42, readPlatformHint(0) { 42 })
        assertEquals(0, readPlatformHint(0) { throw SecurityException() })
        assertEquals(0, readPlatformHint(0) { throw IllegalStateException() })
        val propagated = try {
            readPlatformHint(0) { throw AssertionError("fatal") }
            false
        } catch (_: AssertionError) {
            true
        }
        assertTrue(propagated)
    }

    @Test fun absentCommitOrWindowOwnershipKeepsOpticsBasic() {
        val capable = GlassEnvironment(api = 31, lowRam = false, memoryClassMb = 256,
            hardwareAccelerated = true)
        for (listening in listOf(false, true)) for (committed in listOf(false, true))
            for (attached in listOf(false, true)) for (focused in listOf(false, true)) {
                val ready = glassFrameReady(listening, committed, attached, focused)
                val mode = resolveProductionGlass(GlassQuality.BACKDROP, capable.copy(windowReady = ready)).mode
                assertEquals(if (listening && committed && attached && focused)
                    GlassRenderMode.BLUR else GlassRenderMode.BASIC, mode)
            }
    }

    @Test fun failedInvalidationDisarmsAndUnregistersEvenWhenCleanupThrows() {
        val events = mutableListOf<String>()
        val dispose = installGlassFrameCommit(
            register = { events += "register" },
            invalidate = { events += "invalidate"; throw IllegalStateException() },
            unregister = { events += "unregister"; throw SecurityException() },
            deactivate = { events += "deactivate" },
        )
        assertNull(dispose)
        assertEquals(listOf("register", "invalidate", "deactivate", "unregister"), events)
    }

    @Test fun failedRegistrationAndRepeatedDisposalCannotLeaveAnActiveCallback() {
        val events = mutableListOf<String>()
        val failed = installGlassFrameCommit(
            register = { throw IllegalStateException() },
            invalidate = { events += "invalidate" },
            unregister = { events += "unregister" },
            deactivate = { events += "deactivate" },
        )
        assertNull(failed)
        assertEquals(listOf("deactivate", "unregister"), events)
        events.clear()
        val dispose = installGlassFrameCommit(
            register = { events += "register" }, invalidate = { events += "invalidate" },
            unregister = { events += "unregister"; throw IllegalStateException() },
            deactivate = { events += "deactivate" },
        )
        assertNotNull(dispose)
        dispose!!()
        dispose()
        assertEquals(listOf("register", "invalidate", "deactivate", "unregister"), events)
    }
}
