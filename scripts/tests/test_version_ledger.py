"""Machine checks for the public versionCode ledger and reservations."""
import copy
import importlib.util
import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SCRIPT = ROOT / "scripts/updates/version-ledger.py"
SPEC = importlib.util.spec_from_file_location("version_ledger", SCRIPT)
LEDGER = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(LEDGER)


class VersionLedgerTest(unittest.TestCase):
    def test_repository_ledger_records_published_and_consumed_codes(self):
        data = LEDGER.load(ROOT / "release/version-ledger.json")
        result = LEDGER.validate(data)
        self.assertEqual(result["nextCode"], 31)
        for code in (10, 12, 14, 15, 16, 17, 18, 19, 20, 21, 24, 25, 26, 27, 28):
            self.assertEqual(result["used"][code]["state"], "published")
        self.assertEqual(result["used"][27]["channel"], "dev")
        self.assertEqual(result["used"][27]["versionName"], "0.13.0-dev.3")
        self.assertEqual(result["used"][28]["channel"], "stable")
        self.assertEqual(result["used"][28]["versionName"], "0.12.1")
        for code in (13, 22, 23):
            self.assertEqual(result["used"][code]["state"], "consumed")
        self.assertEqual(result["used"][29]["state"], "published")
        self.assertEqual(result["used"][29]["versionName"], "0.13.0-dev.4")
        self.assertEqual(result["used"][29]["channel"], "dev")
        self.assertEqual(result["reserved"], {})
        self.assertEqual(result["used"][30]["versionName"], "0.13.0")
        self.assertEqual(result["used"][30]["state"], "published")
        with self.assertRaisesRegex(ValueError, "already published"):
            LEDGER.validate_release(data, 29, "0.13.0-dev.4", "dev")

    def test_used_and_unreserved_codes_are_rejected(self):
        data = LEDGER.load(ROOT / "release/version-ledger.json")
        with self.assertRaisesRegex(ValueError, "already published"):
            LEDGER.validate_release(data, 28, "0.12.1", "stable")
        with self.assertRaisesRegex(ValueError, "already consumed"):
            LEDGER.validate_release(data, 22, "0.12.0-dev.1", "dev")
        with self.assertRaisesRegex(ValueError, "not reserved"):
            LEDGER.validate_release(data, 31, "0.13.1", "stable")

    def test_explicit_reservation_is_checked_against_channel_and_name(self):
        data = copy.deepcopy(LEDGER.load(ROOT / "release/version-ledger.json"))
        data["reservations"] = [{"versionCode": 31, "versionName": "0.13.1", "channel": "stable"}]
        self.assertEqual(LEDGER.validate_release(data, 31, "0.13.1", "stable")["nextCode"], 31)
        for code, name, channel, message in (
            (31, "0.13.1", "dev", "channel mismatch"),
            (31, "0.13.2", "stable", "versionName mismatch"),
            (28, "0.12.1", "stable", "already published"),
        ):
            with self.subTest(code=code, name=name, channel=channel), self.assertRaisesRegex(ValueError, message):
                LEDGER.validate_release(data, code, name, channel)

    def test_invalid_ledger_structure_fails_closed(self):
        base = LEDGER.load(ROOT / "release/version-ledger.json")
        bad = copy.deepcopy(base)
        bad["entries"].append(dict(bad["entries"][0]))
        with self.assertRaisesRegex(ValueError, "duplicate versionCode"):
            LEDGER.validate(bad)
        bad = copy.deepcopy(base)
        bad["nextCode"] = 26
        with self.assertRaisesRegex(ValueError, "greater than every recorded code"):
            LEDGER.validate(bad)

    def test_cli_validates_repository_ledger(self):
        result = subprocess.run([sys.executable, str(SCRIPT), "validate"], capture_output=True, text=True, timeout=10)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("nextCode=31", result.stdout)
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / "ledger.json"
            data = LEDGER.load(ROOT / "release/version-ledger.json")
            data["reservations"] = [{"versionCode": 31, "versionName": "0.13.1", "channel": "stable"}]
            path.write_text(json.dumps(data))
            result = subprocess.run(
                [sys.executable, str(SCRIPT), "--ledger", str(path), "validate-release",
                 "--version-code", "31", "--version-name", "0.13.1", "--channel", "stable"],
                capture_output=True, text=True, timeout=10,
            )
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertIn("release reservation OK", result.stdout)


if __name__ == "__main__":
    unittest.main()
