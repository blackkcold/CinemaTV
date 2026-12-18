"""Offline checks for the optional physical-TV receipt helper."""
import json
import os
import subprocess
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SCRIPT = ROOT / "scripts/t-gate-receipt.sh"


class TGateReceiptTest(unittest.TestCase):
    def run_receipt(self, *, tv=True, signer=None):
        identity = json.loads((ROOT / "release/signing-identity.json").read_text())
        expected = identity["certificateSha256"]
        signer = expected if signer is None else signer
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            apk = root / "candidate.apk"
            apk.write_bytes(b"synthetic receipt fixture")
            adb = root / "adb"
            adb.write_text(
                "#!/bin/sh\n"
                'if [ "$1" = "get-state" ]; then echo device; exit 0; fi\n'
                'if [ "$1" = "shell" ] && [ "$2" = "getprop" ]; then\n'
                f'  if [ "$3" = "ro.build.characteristics" ]; then echo "{"tv" if tv else "emulator"}"; exit 0; fi\n'
                '  echo fixture; exit 0\n'
                "fi\n"
                'if [ "$1" = "shell" ] && [ "$2" = "am" ]; then echo "uiMode=type=television"; exit 0; fi\n'
                'if [ "$1" = "shell" ] && [ "$2" = "dumpsys" ]; then echo "mCurrentFocus=Window fixture"; exit 0; fi\n'
                'if [ "$1" = "shell" ] && [ "$2" = "pm" ]; then\n'
                + ('  echo "feature:android.hardware.type.television"\n' if tv else "")
                + "  exit 0\nfi\nexit 0\n"
            )
            signer_script = root / "apksigner"
            signer_script.write_text(
                "#!/bin/sh\necho 'Signer #1 certificate SHA-256 digest: %s'\n" % signer
            )
            for path in (adb, signer_script):
                path.chmod(0o755)
            env = dict(os.environ, ADB=str(adb), APKSIGNER=str(signer_script))
            result = subprocess.run(
                ["bash", str(SCRIPT), str(apk)], cwd=ROOT, env=env,
                capture_output=True, text=True, timeout=10,
            )
            return result, expected

    def test_valid_tv_receipt_matches_identity(self):
        result, expected = self.run_receipt()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn(expected, result.stdout)
        self.assertIn("TV identity | yes", result.stdout)

    def test_non_tv_and_wrong_signer_fail(self):
        for kwargs in ({"tv": False}, {"tv": True, "signer": "b" * 64}):
            with self.subTest(kwargs=kwargs):
                result, _ = self.run_receipt(**kwargs)
                self.assertNotEqual(result.returncode, 0)
                self.assertIn("refused", result.stderr)


if __name__ == "__main__":
    unittest.main()
