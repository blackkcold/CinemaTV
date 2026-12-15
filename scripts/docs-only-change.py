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
DOC_CONTRACT_TESTS = frozenset({"scripts/tests/test_release_docs.py"})
UPDATE_CHANNEL_DOCS_ONLY = frozenset({
    "docs/UPDATE_CHANNELS.md",
    "scripts/tests/test_release_docs.py",
})


def is_docs_only(paths):
    changed = [path.strip() for path in paths if path.strip()]
    if not changed:
        return False
    return all(
        path.startswith(DOC_PREFIXES) or path.endswith(DOC_SUFFIXES) or path in DOC_CONTRACT_TESTS
        for path in changed
    )


def is_update_channel_docs_only(paths):
    changed = [path.strip().replace("\\", "/") for path in paths if path.strip()]
    return bool(changed) and set(changed).issubset(UPDATE_CHANNEL_DOCS_ONLY)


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
