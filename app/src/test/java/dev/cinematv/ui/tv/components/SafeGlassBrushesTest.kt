package dev.cinematv.ui.tv.components

import org.junit.Assert.*
import org.junit.Test

class SafeGlassBrushesTest {
    @Test fun eachSurfaceReusesItsOwnBrushesForStableStates() {
        val surface = SafeGlassBrushes()
        val normal = surface.top(false, false)
        val strong = surface.top(false, true)
        val pressed = surface.top(true, true)
        assertSame(normal, surface.top(false, false))
        assertSame(strong, surface.top(false, true))
        assertSame(pressed, surface.top(true, false))
        assertNotSame(normal, strong)
        assertNotSame(normal, SafeGlassBrushes().top(false, false))
        val border = surface.border(0f)
        assertSame(border, surface.border(0f))
        val focused = surface.border(.4f)
        assertNotSame(border, focused)
        assertSame(focused, surface.border(.4f))
    }
}
