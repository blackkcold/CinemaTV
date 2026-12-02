import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "updates" / "verify-release-provenance.py"


class ReleaseProvenanceTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.repo = Path(self.tmp.name)
        self.git("init", "-q")
        self.git("config", "user.email", "test@example.com")
        self.git("config", "user.name", "Test")
        (self.repo / "app" / "src").mkdir(parents=True)
        (self.repo / "backdrop" / "src").mkdir(parents=True)
        (self.repo / "app" / "src" / "Main.kt").write_text("// main\n")
        (self.repo / "app" / "build.gradle.kts").write_text("// build\n")
        (self.repo / "backdrop" / "src" / "Glass.kt").write_text("// glass\n")
        self.git("add", ".")
        self.git("commit", "-qm", "tested source")
        self.source = self.rev("HEAD")
        self.receipt_path = self.repo / "receipt.json"
        self.write_receipt()

    def tearDown(self):
        self.tmp.cleanup()

    def git(self, *args):
        return subprocess.run(
            ["git", *args],
            cwd=self.repo,
            text=True,
            check=True,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
        ).stdout.strip()

    def rev(self, ref):
        return self.git("rev-parse", ref)

    def receipt(self):
        return {
            "schema": 1,
            "status": "unsigned-not-installable-not-certified",
            "channel": "stable",
            "versionCode": 19,
            "versionName": "0.10.0",
            "sourceCommit": self.source,
            "applicationSourceTree": self.rev("HEAD:app/src"),
            "backdropSourceTree": self.rev("HEAD:backdrop/src"),
            "applicationBuildBlob": self.rev("HEAD:app/build.gradle.kts"),
        }

    def write_receipt(self, **overrides):
        payload = self.receipt()
        payload.update(overrides)
        self.receipt_path.write_text(json.dumps(payload, indent=2) + "\n")

    def annotate(self, tag):
        self.git("tag", "-a", tag, "-m", f"release {tag}")

    def run_check(self, *args):
        return subprocess.run(
            [sys.executable, str(SCRIPT), *args],
            cwd=self.repo,
            text=True,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
        )

    def assert_ok(self, tag):
        result = self.run_check("--tag", tag, "--receipt", str(self.receipt_path))
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("provenance OK", result.stdout)

    def assert_fails(self, tag, message):
        result = self.run_check("--tag", tag, "--receipt", str(self.receipt_path))
        self.assertEqual(result.returncode, 1, result.stdout)
        self.assertIn(message, result.stderr)

    def test_matching_annotated_tag_passes(self):
        self.annotate("v1.0.0")
        self.assert_ok("v1.0.0")

    def test_docs_only_commit_after_tested_source_passes(self):
        (self.repo / "README.md").write_text("docs\n")
        self.git("add", "README.md")
        self.git("commit", "-qm", "docs after the tested source")
        self.annotate("v1.0.1")
        self.assert_ok("v1.0.1")

    def test_app_tree_mismatch_fails(self):
        (self.repo / "app" / "src" / "Main.kt").write_text("// changed after the receipt\n")
        self.git("add", "app/src/Main.kt")
        self.git("commit", "-qm", "product change after the receipt")
        self.annotate("v1.0.2")
        result = self.run_check("--tag", "v1.0.2", "--receipt", str(self.receipt_path))
        self.assertEqual(result.returncode, 1)
        self.assertIn("app/src tree mismatch", result.stderr)
        self.assertIn("receipt:", result.stderr)

    def test_backdrop_tree_mismatch_fails(self):
        (self.repo / "backdrop" / "src" / "Glass.kt").write_text("// changed after the receipt\n")
        self.git("add", "backdrop/src/Glass.kt")
        self.git("commit", "-qm", "glass change after the receipt")
        self.annotate("v1.0.3")
        result = self.run_check("--tag", "v1.0.3", "--receipt", str(self.receipt_path))
        self.assertEqual(result.returncode, 1)
        self.assertIn("backdrop/src tree mismatch", result.stderr)

    def test_build_blob_mismatch_fails(self):
        (self.repo / "app" / "build.gradle.kts").write_text("// build changed after the receipt\n")
        self.git("add", "app/build.gradle.kts")
        self.git("commit", "-qm", "build change after the receipt")
        self.annotate("v1.0.8")
        result = self.run_check("--tag", "v1.0.8", "--receipt", str(self.receipt_path))
        self.assertEqual(result.returncode, 1)
        self.assertIn("app/build.gradle.kts blob mismatch", result.stderr)

    def test_lightweight_tag_fails(self):
        self.git("tag", "v1.0.4")
        self.assert_fails("v1.0.4", "lightweight tag")

    def test_missing_receipt_field_fails(self):
        payload = self.receipt()
        del payload["backdropSourceTree"]
        self.receipt_path.write_text(json.dumps(payload) + "\n")
        self.annotate("v1.0.5")
        self.assert_fails("v1.0.5", "backdropSourceTree")

    def test_unreadable_receipt_fails(self):
        self.receipt_path.write_text("{not json\n")
        self.annotate("v1.0.6")
        self.assert_fails("v1.0.6", "not readable JSON")

    def test_missing_tag_fails(self):
        self.assert_fails("v9.9.9", "tag not found")

    def test_tag_not_descending_from_source_fails(self):
        tree = self.rev("HEAD^{tree}")
        unrelated = self.git("commit-tree", tree, "-m", "unrelated root")
        self.git("tag", "-a", "v2.0.0", "-m", "unrelated", unrelated)
        result = self.run_check("--tag", "v2.0.0", "--receipt", str(self.receipt_path))
        self.assertEqual(result.returncode, 1)
        self.assertIn("not an ancestor", result.stderr)

    def test_json_summary(self):
        self.annotate("v1.0.7")
        result = self.run_check("--tag", "v1.0.7", "--receipt", str(self.receipt_path), "--json")
        self.assertEqual(result.returncode, 0, result.stderr)
        summary = json.loads(result.stdout)
        self.assertEqual(summary["versionCode"], 19)
        self.assertEqual(summary["applicationSourceTree"], self.rev("HEAD:app/src"))


if __name__ == "__main__":
    unittest.main()
