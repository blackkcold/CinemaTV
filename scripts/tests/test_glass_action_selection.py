"""Host source/palette guardrails, not a replacement for native Compose layout tests."""
from pathlib import Path
import re
import unittest


ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / "app/src/main/java/dev/cinematv/ui/tv/components/GlassAction.kt"
CONTROL = ROOT / "ui-tv/src/main/java/dev/nativekit/tv/TvGlassAction.kt"
DIRECTOR = ROOT / "app/src/main/java/dev/cinematv/ui/tv/components/TvDialogSurface.kt"
POLICY = ROOT / "app/src/main/java/dev/cinematv/ui/tv/design/ProductionGlassPolicy.kt"
PALETTE = ROOT / "app/src/main/java/dev/cinematv/ui/CinemaWidgets.kt"
NATIVE = ROOT / "app/src/androidTest/java/dev/cinematv/GlassActionLayoutTest.kt"


def luminance(argb):
    channels = [(argb >> shift & 255) / 255 for shift in (16, 8, 0)]
    linear = [value / 12.92 if value <= .04045 else ((value + .055) / 1.055) ** 2.4
              for value in channels]
    return sum(value * weight for value, weight in zip(linear, (.2126, .7152, .0722)))


def contrast(a, b):
    return (max(a, b) + .05) / (min(a, b) + .05)


class GlassActionSelectionTest(unittest.TestCase):
    def test_selection_stays_on_the_existing_native_button(self):
        source = CONTROL.read_text().split("fun TvGlassAction(", 1)[1]
        self.assertIn(".semantics { this.selected = selected; if (!enabled) disabled() }", source)
        self.assertIn("role = Role.Button, onClick = onClick", source)
        self.assertIn(".heightIn(min = minHeight)", source)
        self.assertIn("TvActionMotion(focus, press, scale)", source)
        self.assertIn("GraphicsLayerScope.() -> Unit", source)
        self.assertNotIn("label +", source)
        self.assertNotIn("✓", source)

    def test_marker_is_conditional_non_interactive_and_outside_label_measurement(self):
        source = CONTROL.read_text().split("fun TvGlassAction(", 1)[1]
        marker = source.split("if (selected) {", 1)[1]
        self.assertLess(source.index("Row("), source.index("if (selected) {"))
        for required in ("Box(Modifier.matchParentSize())", "Alignment.BottomCenter",
                         "offset(y = (-1).dp)", ".size(width = 16.dp, height = 4.dp)",
                         '.testTag("glass-action-selection-indicator")',
                         ".background(rim, RoundedCornerShape(50))", ".padding(1.dp)",
                         ".background(core, RoundedCornerShape(50))"):
            self.assertIn(required, marker)
        self.assertNotIn("graphicsLayer", marker)
        for forbidden in ("focus =", "press =", "effects.", "animate", "clickable",
                          "focusable", "cinemaGlassMaterial", "saveLayer", "drawBackdrop"):
            self.assertNotIn(forbidden, marker)

    def test_opaque_two_tone_palette_has_contrast_over_any_backdrop_luminance(self):
        source = PALETTE.read_text()
        colors = [int(re.search(r"val " + name + r" = Color\(0x([0-9A-F]+)\)", source)[1], 16)
                  for name in ("Ink", "Ivory")]
        self.assertTrue(all(color >> 24 == 255 for color in colors))
        dark, light = map(luminance, colors)
        self.assertGreater(contrast(dark, light), 15)
        # At least one part of the opaque rim/core pair remains distinguishable
        # even when a Full/Blur scene has any luminance between black and white.
        for background in (index / 1000 for index in range(1001)):
            self.assertGreater(max(contrast(dark, background), contrast(light, background)), 4)

    def test_native_contract_covers_reselection_compact_layout_and_real_dpad(self):
        source = NATIVE.read_text()
        for required in ("fun selectedStatePreservesCompactBoundsLabelsAndIconSemantics()",
                         "fun selectionRemainsIndependentOfNativeFocusPressAndReducedMotion()",
                         "listOf(false, true, false)", "listOf(false, true).forEachIndexed",
                         "SemanticsProperties.Selected, isSelected", "selected.value = false",
                         "selected.value = true", "KeyEvent.KEYCODE_DPAD_CENTER",
                         'selectionIndicator("first").assertDoesNotExist()',
                         'button("icon-only").assertContentDescriptionEquals("打开搜索")',
                         "Selection must not cover label pixels", "Focus/press must not remeasure"):
            self.assertIn(required, source)
        for forbidden in ("captureToImage(", "PixelCopy", "takeScreenshot("):
            self.assertNotIn(forbidden, source)

    def test_focus_outline_uses_shared_geometry_and_two_tone_rims(self):
        source = CONTROL.read_text().split("fun TvGlassAction(", 1)[1]
        contour = (ROOT / "ui-tv/src/main/java/dev/nativekit/tv/TvControlContour.kt").read_text()
        for required in (".tvControlContour(cornerRadius, { focused && enabled }",
                         "graphicsLayer { scaleX = scale; scaleY = scale }",
                         "motion.scale(focus, press, reducedMotion, focusScale)"):
            self.assertIn(required, source)
        for required in ("minOf(radius.toPx(), size.width / 2, size.height / 2)",
                         "val edgeInset = 1.dp.toPx()", "val faceInset = 3.dp.toPx()",
                         "contour(faceInset, focusFace, customFace)",
                         "contour(edgeInset, rim, customEdge, Stroke(4.dp.toPx()))",
                         "contour(edgeInset, core, customEdge, Stroke(2.dp.toPx()))",
                         "drawRoundRect(color", "CornerRadius((r - inset).coerceAtLeast(0f))"):
            self.assertIn(required, contour)
        for forbidden in ("saveLayer", "Offscreen", "drawBackdrop", "animate"):
            self.assertNotIn(forbidden, contour)
        host = SOURCE.read_text()
        self.assertIn("focusScale = LocalTvVisual.current.actionFocusScale", host)
        self.assertIn("layerBlock = layer", host)
        self.assertIn("role = actualRole", host)

    def test_dialog_actions_are_basic_and_cannot_inherit_the_page_scene(self):
        host = SOURCE.read_text()
        for required in ("val dialogStyle = LocalTvDialogStyle.current",
                         "val actualRole = if (dialogStyle) TvGlassRole.DIALOG else role",
                         "level = glassLevelFor(actualRole), role = actualRole, layerBlock = layer",
                         "material = { materialModifier, motion, layer ->"):
            self.assertIn(required, host)
        surface = DIRECTOR.read_text()
        self.assertIn("LocalProductionGlassScene provides null", surface)
        self.assertIn("LocalTvDialogStyle provides true", surface)
        self.assertIn("CinemaGlassSurface(modifier, radius, GlassRenderMode.BASIC)", surface)
        self.assertIn("TvGlassRole.DIALOG, TvGlassRole.PLAYER_OVERLAY -> GlassRenderMode.BASIC", POLICY.read_text())

    def test_dialog_sheen_fills_the_material_without_a_second_outline(self):
        surface = DIRECTOR.read_text()
        panel = (ROOT / "ui-tv/src/main/java/dev/nativekit/tv/TvDialogPanel.kt").read_text()
        self.assertIn("TvDialogPanel(Modifier.matchParentSize(), radius)", surface)
        self.assertIn("content()", surface.split("TvDialogPanel(Modifier.matchParentSize(), radius)", 1)[1])
        self.assertIn("drawRoundRect(sheen", panel)
        self.assertIn("CornerRadius((r - inset).coerceAtLeast(0f))", panel)
        self.assertNotIn("Stroke(", panel)
        self.assertNotIn("ContinuousCornerShape", panel)

    def test_choices_actions_and_optics_share_secondary_radius(self):
        choice = (ROOT / "ui-tv/src/main/java/dev/nativekit/tv/TvGlassChoice.kt").read_text()
        action = CONTROL.read_text()
        shapes = (ROOT / "ui-core/src/main/java/dev/nativekit/core/Design.kt").read_text()
        optics = (ROOT / "ui-render-backdrop/src/main/java/dev/nativekit/render/BackdropGlass.kt").read_text()
        self.assertIn("cornerRadius: Dp = KitSize.SecondaryRadius", choice)
        self.assertIn(".tvControlContour(cornerRadius, { focused && enabled }", choice)
        self.assertIn(".tvControlContour(cornerRadius, { focused && enabled }", action)
        self.assertIn("graphicsLayer { alpha = if (enabled) 1f else .4f", choice)
        self.assertIn("scaleX = scale(); scaleY = scale()", choice)
        self.assertIn("val Secondary = RoundedCornerShape(KitSize.SecondaryRadius)", shapes)
        self.assertIn("shape = { KitShapes.rounded(radius) }", optics)
        self.assertNotIn("ContinuousCornerShape", choice)
        marker = choice.split("if (selected) Box(", 1)[1]
        for required in ("Modifier.matchParentSize()", "Alignment.BottomCenter", "offset(y = (-2).dp)",
                         '.testTag("glass-action-selection-indicator")',
                         ".background(core, RoundedCornerShape(50))"):
            self.assertIn(required, marker)
        for forbidden in ("graphicsLayer", "scale()", "animate", "clickable"):
            self.assertNotIn(forbidden, marker)

    def test_focus_regression_requires_compositor_pixels_and_native_touch_edges(self):
        source = NATIVE.read_text().split("fun nativeFocusRingRemainsVisibleWithReducedMotionAndKeepsTouchBounds()", 1)[1]
        for required in ("TvWindowCapture.capture(compose.activity", "bitmap.getPixel(x, y)", "bitmap.recycle()",
                         "for (reduced in listOf(true, false))", "for (lightScene in listOf(false, true))",
                         "KeyEvent.KEYCODE_DPAD_DOWN", "KeyEvent.KEYCODE_DPAD_UP", "KeyEvent.KEYCODE_DPAD_CENTER",
                         "real bright focus contour", "real dark outer rim", "white fill",
                         "performTouchInput", "targetBounds.right + density", "must not expand the native hit target",
                         'selectionIndicator("ring-target").assertDoesNotExist()',
                         'selectionIndicator("ring-target").assertIsDisplayed()'):
            self.assertIn(required, source)
        for forbidden in ("captureToImage(", "forceRedraw(", "createBitmap(", "createScaledBitmap("):
            self.assertNotIn(forbidden, source)


if __name__ == "__main__":
    unittest.main()
