"""Host-only contracts for the dispatch-only legacy diagnostic."""
import importlib.util
import os
from pathlib import Path
import re
import unittest
from unittest.mock import patch

ROOT = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("legacy_perf", ROOT / "scripts/qa-legacy-perf.py")
perf = importlib.util.module_from_spec(spec)
spec.loader.exec_module(perf)


class LegacyPerfTest(unittest.TestCase):
    def test_percentiles_use_existing_nearest_rank_convention(self):
        self.assertEqual(perf.percentiles([]), {"count": 0, "p50Ms": None, "p95Ms": None})
        self.assertEqual(perf.percentiles([i * 1_000_000 for i in range(1, 9)]),
                         {"count": 8, "p50Ms": 4.0, "p95Ms": 8.0})

    def test_old_api_never_invents_deadlines(self):
        raw = {"sdk": 29, "device": "test", "scope": "window", "refreshHz": 60,
               "inputs": [{"path": "down", "dispatchNs": 10, "matchedDrawNs": 100010,
                           "endNs": 300000, "correctFocus": True, "handled": True}],
               "frames": [{"vsyncNs": 20, "totalNs": 20_000_000, "deadlineNs": -1},
                          {"vsyncNs": 400000, "totalNs": 99_000_000, "deadlineNs": -1}]}
        result = perf.summarize(raw)
        self.assertEqual(result["windowFrameTotal"]["count"], 1)
        self.assertEqual(result["deadlineSamples"], 0)
        self.assertIsNone(result["deadlineMisses"])
        self.assertEqual(result["paths"]["down"]["correctFocus"], 1)
        raw["frames"][0]["deadlineNs"] = 16_000_000
        self.assertEqual(perf.summarize(raw)["deadlineMisses"], 1)

    def test_guard_rejects_unselected_devices_before_adb(self):
        with patch.dict(os.environ, {}, clear=True), patch.object(perf, "command") as cmd:
            with self.assertRaises(ValueError):
                perf.select_emulator()
            cmd.assert_not_called()
        with patch.dict(os.environ, {"GITHUB_ACTIONS": "true"}, clear=True), \
             patch.object(perf, "command", side_effect=[b"List of devices attached\nABC device\n"]):
            with self.assertRaises(ValueError):
                perf.select_emulator()
        with patch.dict(os.environ, {"GITHUB_ACTIONS": "true"}, clear=True), \
             patch.object(perf, "command", side_effect=[
                 b"List of devices attached\nemulator-5554 device\n", b"0\n"]):
            with self.assertRaises(ValueError):
                perf.select_emulator()

    def test_receipts_are_excluded_and_selectors_match(self):
        workflow = (ROOT / ".github/workflows/tv-smoke.yml").read_text()
        self.assertIn("if: ${{ !startsWith(matrix.name, 'legacy') }}", workflow)
        matrix_spec = importlib.util.spec_from_file_location("qa_matrix", ROOT / "scripts/qa-device-matrix.py")
        matrix = importlib.util.module_from_spec(matrix_spec)
        matrix_spec.loader.exec_module(matrix)
        for device in matrix.select("legacyPerf")["include"]:
            self.assertEqual(device["classes"], perf.CLASSES)
            self.assertNotIn(device, matrix.select("all")["include"])

    def test_legacy_selectors_execute_exactly_seven_tests(self):
        selectors = perf.CLASSES.split(",")
        self.assertEqual(selectors[-1], "dev.cinematv.TvHomeDelayedFocusTest")
        count = 0
        for selector in selectors:
            name, _, method = selector.partition("#")
            source = (ROOT / "app/src/androidTest/java" / (name.replace(".", "/") + ".kt")).read_text()
            tests = re.findall(r"@Test\s+fun\s+(\w+)\s*\(", source)
            if method:
                self.assertIn(method, tests)
                count += 1
            else:
                count += len(tests)
        self.assertEqual(count, perf.EXPECTED_TESTS)
        focus = (ROOT / "app/src/androidTest/java/dev/cinematv/TvFocusNavigationPerformanceTest.kt").read_text()
        self.assertIn('args.getString("privateOutput") == "true"', focus)
        self.assertIn("else activity.getExternalFilesDir(null)", focus)

    def test_failure_context_only_keeps_bounded_test_fields(self):
        raw = {"stage": "matched-draw", "target": "hero-to-featured", "pressIndex": 1,
               "exceptionType": "IllegalStateException", "page": "HOME", "windowFocus": True,
               "message": "private text", "expectedFocused": False,
               "stack": [{"method": "press", "line": 199}, {"method": "/private/path", "line": 3}]}
        clean = perf.failure_context(raw)
        self.assertEqual(clean["stack"], [{"method": "press", "line": 199}])
        self.assertNotIn("message", clean)
        self.assertFalse(clean["expectedFocused"])
        self.assertIsNone(perf.failure_context(dict(raw, target="unexpected")))
        self.assertIsNone(perf.failure_context(dict(raw, stage=[])))


if __name__ == "__main__":
    unittest.main()
