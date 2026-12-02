#!/usr/bin/env python3
"""Check that a release tag points at the source the unsigned receipt describes.

The receipt written by ``scripts/updates/build-unsigned-candidate.sh`` records
``applicationSourceTree`` (``HEAD:app/src``) and ``backdropSourceTree``
(``HEAD:backdrop/src``) plus the tested ``sourceCommit``. A release may carry a
docs-only commit after the tested source, so commit SHAs alone cannot prove or
disprove provenance. The trees can: documentation never changes them.

Usage:
    python3 scripts/updates/verify-release-provenance.py \
        --tag v0.10.0 --receipt candidate/unsigned-receipt.json

Exit status is 0 only when the tag is annotated, both trees match the receipt,
and the tested source commit is an ancestor of the tag's peeled commit.
"""

from __future__ import annotations

import argparse
import json
import re
import subprocess
import sys
from pathlib import Path

TREE_RE = re.compile(r"^[0-9a-f]{40}$")
COMMIT_RE = re.compile(r"^[0-9a-f]{40}$")


class ProvenanceError(Exception):
    pass


def git(*args: str, cwd: Path) -> str:
    result = subprocess.run(
        ["git", *args],
        cwd=cwd,
        text=True,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
    )
    if result.returncode != 0:
        detail = result.stderr.strip() or result.stdout.strip() or "no output"
        raise ProvenanceError(f"git {' '.join(args)} failed: {detail}")
    return result.stdout.strip()


def git_status(*args: str, cwd: Path) -> int:
    return subprocess.run(
        ["git", *args],
        cwd=cwd,
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    ).returncode


def load_receipt(path: Path) -> dict:
    if not path.is_file():
        raise ProvenanceError(f"receipt not found: {path}")
    try:
        receipt = json.loads(path.read_text())
    except (OSError, json.JSONDecodeError) as error:
        raise ProvenanceError(f"receipt is not readable JSON: {error}") from error
    if not isinstance(receipt, dict):
        raise ProvenanceError("receipt must be a JSON object")
    if receipt.get("schema") != 1:
        raise ProvenanceError(f"unsupported receipt schema: {receipt.get('schema')!r}")
    if receipt.get("status") != "unsigned-not-installable-not-certified":
        raise ProvenanceError(
            "receipt is not an unsigned candidate receipt "
            f"(status={receipt.get('status')!r})"
        )
    for field in (
        "applicationSourceTree",
        "backdropSourceTree",
        "applicationBuildBlob",
        "sourceCommit",
    ):
        value = receipt.get(field)
        if not isinstance(value, str) or not TREE_RE.match(value):
            raise ProvenanceError(f"receipt field {field} is not a 40-hex object id: {value!r}")
    if not COMMIT_RE.match(receipt["sourceCommit"]):
        raise ProvenanceError("receipt field sourceCommit is not a 40-hex commit id")
    return receipt


def normalize_tag(tag: str) -> str:
    if tag.startswith("refs/tags/"):
        return tag
    return f"refs/tags/{tag}"


def check(tag: str, receipt: dict, cwd: Path) -> dict:
    ref = normalize_tag(tag)
    if git_status("rev-parse", "--verify", "--quiet", ref, cwd=cwd) != 0:
        raise ProvenanceError(f"tag not found: {tag}")

    object_type = git("cat-file", "-t", ref, cwd=cwd)
    if object_type != "tag":
        raise ProvenanceError(
            f"{tag} is a lightweight tag; releases require an annotated tag "
            "so the tag object and its peeled commit are both recorded"
        )

    peeled = git("rev-parse", "--verify", f"{ref}^{{commit}}", cwd=cwd)
    tag_app = git("rev-parse", "--verify", f"{ref}:app/src", cwd=cwd)
    tag_backdrop = git("rev-parse", "--verify", f"{ref}:backdrop/src", cwd=cwd)
    tag_build = git("rev-parse", "--verify", f"{ref}:app/build.gradle.kts", cwd=cwd)

    problems = []
    if tag_app != receipt["applicationSourceTree"]:
        problems.append(
            "app/src tree mismatch\n"
            f"  tag:     {tag_app}\n"
            f"  receipt: {receipt['applicationSourceTree']}"
        )
    if tag_backdrop != receipt["backdropSourceTree"]:
        problems.append(
            "backdrop/src tree mismatch\n"
            f"  tag:     {tag_backdrop}\n"
            f"  receipt: {receipt['backdropSourceTree']}"
        )
    if tag_build != receipt["applicationBuildBlob"]:
        problems.append(
            "app/build.gradle.kts blob mismatch\n"
            f"  tag:     {tag_build}\n"
            f"  receipt: {receipt['applicationBuildBlob']}"
        )
    if git_status("merge-base", "--is-ancestor", receipt["sourceCommit"], peeled, cwd=cwd) != 0:
        problems.append(
            "receipt sourceCommit is not an ancestor of the tag\n"
            f"  source:  {receipt['sourceCommit']}\n"
            f"  tag:     {peeled}"
        )
    if problems:
        raise ProvenanceError("\n".join(problems))

    return {
        "tag": tag,
        "tagObjectType": object_type,
        "peeledCommit": peeled,
        "applicationSourceTree": tag_app,
        "backdropSourceTree": tag_backdrop,
        "applicationBuildBlob": tag_build,
        "sourceCommit": receipt["sourceCommit"],
        "versionCode": receipt.get("versionCode"),
        "versionName": receipt.get("versionName"),
        "channel": receipt.get("channel"),
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--tag", required=True, help="release tag, e.g. v0.10.0")
    parser.add_argument("--receipt", required=True, type=Path, help="unsigned-receipt.json")
    parser.add_argument("--repo-root", default=".", type=Path, help="repository root (default: .)")
    parser.add_argument("--json", action="store_true", help="print the summary as JSON")
    args = parser.parse_args(argv)

    try:
        receipt = load_receipt(args.receipt)
        summary = check(args.tag, receipt, args.repo_root)
    except ProvenanceError as error:
        print(f"provenance check failed: {error}", file=sys.stderr)
        return 1

    if args.json:
        print(json.dumps(summary, indent=2))
    else:
        print(f"tag:          {summary['tag']} (annotated) -> {summary['peeledCommit']}")
        print(
            "receipt:      "
            f"{summary['versionName']} / code {summary['versionCode']} / {summary['channel']} "
            f"from {summary['sourceCommit']}"
        )
        print(f"app/src:      {summary['applicationSourceTree']} == receipt")
        print(f"backdrop/src: {summary['backdropSourceTree']} == receipt")
        print(f"build file:   {summary['applicationBuildBlob']} == receipt")
        print("source:       receipt sourceCommit is an ancestor of the tag")
        print("provenance OK")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
