package dev.cinematv.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceProbeRequestGateTest {
    @Test fun removedOrSupersededProbeCannotPublishIntoNewSourceState() {
        val gate = SourceProbeRequestGate()
        val oldRequest = gate.begin("source-a")
        gate.invalidate("source-a")
        val replacementRequest = gate.begin("source-a")

        assertFalse(gate.isCurrent("source-a", oldRequest))
        assertTrue(gate.isCurrent("source-a", replacementRequest))
        gate.finish("source-a", oldRequest)
        assertTrue("A late completion must not remove the newer request", gate.isCurrent("source-a", replacementRequest))
        gate.finish("source-a", replacementRequest)
        assertFalse(gate.isCurrent("source-a", replacementRequest))
    }

    @Test fun connectionOrSourceRefreshInvalidatesEveryInFlightProbe() {
        val gate = SourceProbeRequestGate()
        val first = gate.begin("source-a")
        val second = gate.begin("source-b")
        gate.clear()

        assertFalse(gate.isCurrent("source-a", first))
        assertFalse(gate.isCurrent("source-b", second))
    }
}
