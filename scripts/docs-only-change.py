#!/usr/bin/env python3
"""Classify a changed-path list as documentation-only.

The required `apk` check must still report on every pull request, so the
workflow cannot skip the job. Instead it keeps the check name and skips the
Gradle/APK steps when every changed path is documentation or reviewed golden
data. Anything else, an empty list, or an unknown event is treated as code.
"""
import sys

DOC_PREFIXES = ("docs/", "design/ui/goldens/")
DOC_SUFFIXES = (".md",)
DOC_CONTRACT_TESTS = frozenset({
    "scripts/tests/test_release_docs.py",
    "scripts/tests/test_readme_assets.py",
})
UPDATE_CHANNEL_TRIGGERS = frozenset({
    "docs/UPDATE_CHANNELS.md",
    "scripts/tests/test_release_docs.py",
})
RELEASE_DOC_FILES = frozenset({
    "README.md",
    "docs/INSTALL.md",
    "docs/RELEASE_CHECKLIST.md",
    "docs/UPDATE_CHANNELS.md",
    "scripts/tests/test_release_docs.py",
})


def normalized_paths(paths):
    return [path.strip().replace("\\", "/") for path in paths if path.strip()]


def is_docs_only(paths):
    changed = normalized_paths(paths)
    if not changed:
        return False
    return all(
        path.startswith(DOC_PREFIXES) or path.endswith(DOC_SUFFIXES) or path in DOC_CONTRACT_TESTS
        for path in changed
    )


def is_update_channel_docs_only(paths):
    changed = normalized_paths(paths)
    if not changed or not UPDATE_CHANNEL_TRIGGERS.intersection(changed):
        return False

    def is_release_evidence(path):
        return (
            path.startswith("docs/evidence/")
            and path.endswith(".md")
            and any(term in path.rsplit("/", 1)[-1].lower() for term in ("release", "candidate"))
        )

    return all(
        path in RELEASE_DOC_FILES
        or (path.startswith("docs/releases/") and path.endswith(".md"))
        or is_release_evidence(path)
        for path in changed
    )


def main():
    args = sys.argv[1:]
    update_channel_mode = bool(args and args[0] == "--update-channels")
    if update_channel_mode:
        args = args[1:]
    paths = args or sys.stdin.read().splitlines()
    classifier = is_update_channel_docs_only if update_channel_mode else is_docs_only
    print("true" if classifier(paths) else "false")


if __name__ == "__main__":
    main()
