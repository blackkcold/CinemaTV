import unittest

from analyze import percentiles, summarize


class AnalyzerTest(unittest.TestCase):
    def test_percentiles_use_nearest_rank(self):
        self.assertEqual(percentiles([1_000_000, 2_000_000, 3_000_000]),
                         {"count": 3, "p50Ms": 2.0, "p95Ms": 3.0})
        self.assertIsNone(percentiles([])["p95Ms"])

    def test_missing_events_and_deadlines_are_preserved(self):
        trace = {"schema": 2, "sourceSha": "a", "apkSha256": "b", "device": "tv",
                 "renderer": "gpu", "refreshHz": 60, "actualDrawnTier": "BLUR", "scope": "proxy",
                 "inputs": [{"path": "down", "expected": "A", "dispatchNs": 10, "endNs": 100,
                             "correctFocus": True},
                            {"path": "up", "expected": "B", "dispatchNs": 110, "endNs": 200,
                             "correctFocus": False}],
                 "focusEvents": [{"observedNs": 30, "drawNs": 20, "text": "A", "path": "down"}], "windowDrawNs": [20],
                 "frames": [{"vsyncNs": 15, "totalNs": 12, "deadlineNs": 10, "droppedCallbacks": 1}]}
        paths = summarize(trace)["paths"]
        self.assertEqual(paths["down"]["deadlineMisses"], 1)
        self.assertEqual(paths["down"]["droppedCallbacks"], 1)
        self.assertEqual(paths["up"]["missingFocusEvent"], 1)
        self.assertEqual(paths["up"]["wrongFocus"], 1)
        self.assertEqual(paths["up"]["nextWindowDraw"]["count"], 0)


if __name__ == "__main__":
    unittest.main()
