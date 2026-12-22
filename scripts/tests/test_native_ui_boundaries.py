"""Reusable UI modules must not acquire application or optical dependencies accidentally."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]


class NativeUiBoundaries(unittest.TestCase):
    def test_module_dependencies(self):
        allowed = {
            "ui-core": set(),
            "ui-mobile": {"ui-core"},
            "ui-tv": {"ui-core"},
            "ui-render-backdrop": {"ui-core", "backdrop"},
        }
        for module, permitted in allowed.items():
            build = (ROOT / module / "build.gradle.kts").read_text()
            import re
            dependencies = set(re.findall(r'project\(":(.*?)"\)', build))
            self.assertEqual(set(), dependencies - permitted, module)
            for source in (ROOT / module / "src/main").rglob("*.kt"):
                text = source.read_text()
                self.assertNotIn("dev.cinematv.", text, str(source))
                if module != "ui-render-backdrop":
                    self.assertNotIn("com.kyant.backdrop", text, str(source))

    def test_optical_implementation_has_one_owner(self):
        renderer = ROOT / "ui-render-backdrop/src/main"
        self.assertTrue(any("drawBackdrop(" in p.read_text() for p in renderer.rglob("*.kt")))
        app_material = (ROOT / "app/src/main/java/dev/cinematv/ui/tv/components/GlassControlMaterial.kt").read_text()
        self.assertNotIn("drawBackdrop(", app_material)
        self.assertIn(".backdropGlass(", app_material)
        self.assertIn("navigationGlass(", app_material)


if __name__ == "__main__":
    unittest.main()
