"""The weekly schedule must keep full coverage until main has not changed."""
import importlib.util
import subprocess
import sys
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SCRIPTS = ROOT / "scripts"
spec = importlib.util.spec_from_file_location(
    "scheduled_matrix_target", SCRIPTS / "scheduled-matrix-target.py")
target = importlib.util.module_from_spec(spec)
spec.loader.exec_module(target)


class ScheduledMatrixTargetTest(unittest.TestCase):
    def test_unchanged_schedule_uses_the_canary(self):
        self.assertEqual(target.target_for("abc123", "abc123"), "canary")

    def test_changed_or_unknown_schedule_runs_the_full_matrix(self):
        self.assertEqual(target.target_for("abc123", "def456"), "all")
        self.assertEqual(target.target_for("abc123", ""), "all")
        self.assertEqual(target.target_for("", ""), "all")

    def test_manual_target_is_never_replaced(self):
        self.assertEqual(target.target_for("abc123", "abc123", "tv29"), "tv29")
        self.assertEqual(target.target_for("abc123", "def456", "all"), "all")

    def test_cli(self):
        result = subprocess.run(
            [sys.executable, str(SCRIPTS / "scheduled-matrix-target.py"), "abc123", "abc123"],
            capture_output=True,
            text=True,
            check=True,
        )
        self.assertEqual(result.stdout, "canary\n")
        result = subprocess.run(
            [sys.executable, str(SCRIPTS / "scheduled-matrix-target.py"), "abc123", "def456"],
            capture_output=True,
            text=True,
            check=True,
        )
        self.assertEqual(result.stdout, "all\n")


if __name__ == "__main__":
    unittest.main()
