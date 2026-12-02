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


def is_docs_only(paths):
    changed = [path.strip() for path in paths if path.strip()]
    if not changed:
        return False
    return all(path.startswith(DOC_PREFIXES) or path.endswith(DOC_SUFFIXES) for path in changed)


def main():
    paths = sys.argv[1:] or sys.stdin.read().splitlines()
    print("true" if is_docs_only(paths) else "false")


if __name__ == "__main__":
    main()
