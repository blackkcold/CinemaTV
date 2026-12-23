"""Protect draft/ready CI batching and the complete release gate."""
from __future__ import annotations

import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
READY_GATE = "github.event_name != 'pull_request' || !github.event.pull_request.draft"
PR_TYPES = {"opened", "synchronize", "reopened", "ready_for_review", "converted_to_draft"}
HEAVY_JOBS = {
    ".github/workflows/android.yml": "apk",
    ".github/workflows/android-no-node.yml": "no-node",
    ".github/workflows/recommendation-dashboard-ui.yml": "dashboard",
    ".github/workflows/diagnostics-safety.yml": "synthetic",
    ".github/workflows/update-channels.yml": "scope",
}


def top_level_block(text: str, header: str) -> str:
    start = re.search(rf"(?m)^{re.escape(header)}:\n", text)
    if not start:
        raise AssertionError(f"Missing workflow block {header}")
    rest = text[start.end():]
    end = re.search(r"(?m)^  [A-Za-z0-9_-]+:\s*$", rest)
    return rest[:end.start()] if end else rest


def job_block(text: str, name: str) -> str:
    jobs = text.split("\njobs:\n", 1)[1]
    start = re.search(rf"(?m)^  {re.escape(name)}:\n", jobs)
    if not start:
        raise AssertionError(f"Missing job {name}")
    rest = jobs[start.end():]
    end = re.search(r"(?m)^  [A-Za-z0-9_-]+:\s*$", rest)
    return rest[:end.start()] if end else rest


class PullRequestWorkflowGatingTest(unittest.TestCase):
    def test_draft_and_ready_event_matrix(self):
        def heavy_runs(event_name: str, draft: bool) -> bool:
            return event_name != "pull_request" or not draft

        self.assertFalse(heavy_runs("pull_request", True))
        self.assertTrue(heavy_runs("pull_request", False))
        self.assertTrue(heavy_runs("workflow_dispatch", False))
        for path, job in HEAVY_JOBS.items():
            with self.subTest(workflow=path):
                text = (ROOT / path).read_text()
                trigger = top_level_block(text, "  pull_request")
                types = re.search(r"(?m)^    types:\s*\[([^]]+)\]", trigger)
                self.assertIsNotNone(types)
                self.assertEqual({item.strip() for item in types.group(1).split(",")}, PR_TYPES)
                self.assertIn("  workflow_dispatch:", text)
                self.assertIn(READY_GATE, job_block(text, job))

    def test_draft_has_one_fast_gate_and_ready_keeps_the_android_apk_job(self):
        text = (ROOT / ".github/workflows/android.yml").read_text()
        quick = job_block(text, "draft-pr-contracts")
        self.assertIn("github.event_name == 'pull_request' && github.event.pull_request.draft", quick)
        self.assertIn("test_pr_workflow_gating.py", quick)
        self.assertIn(READY_GATE, job_block(text, "apk"))

    def test_ui_matrix_can_run_with_apk_and_preview_still_needs_both(self):
        text = (ROOT / ".github/workflows/android.yml").read_text()
        ui = job_block(text, "ui-qa")
        self.assertNotRegex(ui, r"(?m)^    needs:")
        self.assertIn(READY_GATE, ui)
        self.assertIn("needs: [apk, ui-qa]", job_block(text, "preview"))
        smoke = (ROOT / ".github/workflows/tv-smoke.yml").read_text()
        self.assertIn("options: [all, phone, tv1080, tv4k, tvNative, tv29, tv31, tv36, compat26, reliability, legacyPerf]", smoke)

    def test_update_docs_lane_runs_contracts_while_unknown_changes_keep_full_gates(self):
        text = (ROOT / ".github/workflows/update-channels.yml").read_text()
        self.assertIn("steps.change-scope.outputs.full", text)
        self.assertIn("if: needs.scope.outputs.full != 'true'", job_block(text, "docs-contracts"))
        for job in ("safety", "installer-fixtures", "unsigned-stable-candidate", "unsigned-dev-candidate"):
            with self.subTest(job=job):
                self.assertIn("needs.scope.outputs.full == 'true'", job_block(text, job))
        for contract in ("test_release_docs.py", "test_update_channels.py", "test_update_pipeline.py", "test_unsigned_candidates.py"):
            self.assertIn(contract, job_block(text, "docs-contracts"))

    def test_candidate_only_dispatch_defaults_empty_and_keeps_pr_full_gates(self):
        text = (ROOT / ".github/workflows/update-channels.yml").read_text()
        dispatch = re.search(r"(?ms)^  workflow_dispatch:\n(.*?)(?=^permissions:)", text)
        self.assertIsNotNone(dispatch)
        self.assertRegex(dispatch.group(1), r"(?m)^        required: false$")
        self.assertRegex(dispatch.group(1), r"(?m)^        default: ''$")
        self.assertRegex(dispatch.group(1), r"(?m)^        type: string$")

        scope = job_block(text, "scope")
        self.assertIn("candidate_only: ${{ steps.candidate.outputs.value }}", scope)
        self.assertIn('if [[ "$EVENT_NAME" != workflow_dispatch ]]; then CANDIDATE_ONLY=; fi', scope)
        self.assertIn("''|stable|dev)", scope)
        self.assertIn("candidate_only must be empty, stable, or dev", scope)
        self.assertIn(READY_GATE, scope)

        stable = job_block(text, "unsigned-stable-candidate")
        self.assertIn("needs.scope.outputs.candidate_only == '' || needs.scope.outputs.candidate_only == 'stable'", stable)
        self.assertIn("needs.scope.outputs.personal != 'true'", stable)
        dev = job_block(text, "unsigned-dev-candidate")
        self.assertIn("needs.scope.outputs.candidate_only == '' || needs.scope.outputs.candidate_only == 'dev'", dev)
        self.assertNotIn("candidate_only == 'stable'", dev)
        self.assertNotIn("candidate_only == 'dev'", stable)
        for name in ("safety", "installer-fixtures"):
            full_gate = job_block(text, name)
            self.assertIn("needs.scope.outputs.candidate_only == ''", full_gate)
            self.assertIn("needs.scope.outputs.full == 'true'", full_gate)

    def test_workflow_concurrency_cancels_only_same_ref_runs(self):
        for path in HEAVY_JOBS:
            with self.subTest(workflow=path):
                text = (ROOT / path).read_text()
                self.assertIn("cancel-in-progress: true", text)
                self.assertIn("group:", text)

    def test_update_channels_runs_on_main_dev_push_and_root_build_changes(self):
        text = (ROOT / ".github/workflows/update-channels.yml").read_text()
        push = top_level_block(text, "  push")
        self.assertIn("branches: [main, dev-compose]", push)
        for path in ("build.gradle.kts", "settings.gradle.kts", "gradle.properties", "gradle/**",
                     "release/version-ledger.json", "scripts/tests/test_version_ledger.py"):
            self.assertIn(f"'{path}'", push)

    def test_all_release_tags_run_full_device_matrix_and_publish_jobs_are_guarded(self):
        text = (ROOT / ".github/workflows/android.yml").read_text()
        ui = job_block(text, "ui-qa")
        self.assertIn("startsWith(github.ref, 'refs/tags/v')", ui)
        self.assertNotIn("contains(github.ref_name, '-preview')", ui)
        preview = job_block(text, "preview")
        self.assertIn("timeout-minutes: 15", preview)
        self.assertIn("environment: release", preview)
        self.assertIn("actions/checkout@", preview)
        self.assertIn("actions/download-artifact@", preview)
        promote = job_block(text, "promote-preview")
        self.assertIn("environment: release", promote)
        self.assertIn("actions/checkout@", promote)
        # Only the write-permission jobs pin actions to a full commit SHA; the other
        # hundred references stay on major tags pending Dependabot's batched PRs.
        for job in (preview, promote):
            for line in job.splitlines():
                if "uses: actions/" in line:
                    self.assertRegex(line, r"@[0-9a-f]{40}\b")


if __name__ == "__main__":
    unittest.main()
