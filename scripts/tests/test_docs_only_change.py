"""The docs-only fast path must never widen to product source or workflows."""
import importlib.util
import subprocess
import sys
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SCRIPTS = ROOT / "scripts"
spec = importlib.util.spec_from_file_location("docs_only_change", SCRIPTS / "docs-only-change.py")
docs = importlib.util.module_from_spec(spec)
spec.loader.exec_module(docs)


class DocsOnlyChangeTest(unittest.TestCase):
    def test_docs_and_golden_data_are_docs_only(self):
        for paths in (
            ["docs/TEST_PLAN.md"],
            ["README.md", "AGENTS.md"],
            ["design/ui/goldens/tv1080/11-settings.png"],
            ["docs/a.md", "design/ui/goldens/tv4k/manifest.json"],
            ["README.md", "docs/images/tv-home.png"],
        ):
            with self.subTest(paths=paths):
                self.assertTrue(docs.is_docs_only(paths))

    def test_code_mixed_and_empty_lists_are_not_docs_only(self):
        for paths in (
            ["app/src/main/java/dev/cinematv/MainActivity.kt"],
            ["docs/a.md", "scripts/qa-device-matrix.py"],
            ["scripts/tests/test_release_docs.py"],
            ["scripts/tests/test_readme_assets.py"],
            ["scripts/tests/test_release_docs.py", ".github/workflows/android.yml"],
            ["app/src/main/assets/README.md"],
            ["scripts/README.md"],
            ["backend/README.md"],
            [".github/workflows/android.yml"],
            ["gradle/wrapper/gradle-wrapper.properties"],
            [],
        ):
            with self.subTest(paths=paths):
                self.assertFalse(docs.is_docs_only(paths))

    def test_update_channel_docs_fast_path_requires_trigger_and_release_whitelist(self):
        for paths in (
            ["docs/UPDATE_CHANNELS.md"],
            ["scripts/tests/test_release_docs.py"],
            ["docs/UPDATE_CHANNELS.md", "scripts/tests/test_release_docs.py"],
            ["docs/UPDATE_CHANNELS.md", "README.md", "docs/INSTALL.md",
             "docs/RELEASE_CHECKLIST.md", "docs/releases/v0.12.0.md",
             "docs/evidence/2026-12-16-release-v0.12.0-candidate.md"],
        ):
            with self.subTest(paths=paths):
                self.assertTrue(docs.is_update_channel_docs_only(paths))
        for paths in (
            [],
            ["README.md", "docs/releases/v0.12.0.md"],
            ["docs/UPDATE_CHANNELS.md", "docs/OTHER.md"],
            ["docs/UPDATE_CHANNELS.md", "docs/evidence/2026-12-16-device-matrix.md"],
            ["docs/UPDATE_CHANNELS.md", ".github/workflows/update-channels.yml"],
            ["docs/UPDATE_CHANNELS.md", "scripts/tests/test_unsigned_candidates.py"],
            ["docs/UPDATE_CHANNELS.md", "app/build.gradle.kts"],
        ):
            with self.subTest(paths=paths):
                self.assertFalse(docs.is_update_channel_docs_only(paths))

    def test_cli_reads_stdin_and_arguments(self):
        result = subprocess.run(
            [sys.executable, str(SCRIPTS / "docs-only-change.py")],
            input="docs/a.md\ndesign/ui/goldens/tv1080/manifest.json\n",
            capture_output=True,
            text=True,
            check=True,
        )
        self.assertEqual(result.stdout, "true\n")
        result = subprocess.run(
            [sys.executable, str(SCRIPTS / "docs-only-change.py"), "docs/a.md", "app/Main.kt"],
            capture_output=True,
            text=True,
            check=True,
        )
        self.assertEqual(result.stdout, "false\n")
        result = subprocess.run(
            [sys.executable, str(SCRIPTS / "docs-only-change.py"), "--update-channels"],
            input="docs/UPDATE_CHANNELS.md\nREADME.md\ndocs/releases/v0.12.0.md\n",
            capture_output=True,
            text=True,
            check=True,
        )
        self.assertEqual(result.stdout, "true\n")


if __name__ == "__main__":
    unittest.main()
