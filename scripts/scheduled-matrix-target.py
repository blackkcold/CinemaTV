#!/usr/bin/env python3
"""Choose the device matrix target for a scheduled run.

A scheduled full matrix is only useful when the branch changed since the last
successful scheduled run. When the SHA is unchanged, keep one cheap
compatibility lane as an environment canary. Manual dispatches and reusable
workflow calls always use the requested target.
"""
import sys


def target_for(current_sha, last_success_sha, requested="all"):
    if requested != "all":
        return requested
    if current_sha and current_sha == last_success_sha:
        return "canary"
    return "all"


if __name__ == "__main__":
    if len(sys.argv) not in (3, 4):
        sys.exit("Usage: scheduled-matrix-target.py CURRENT_SHA LAST_SUCCESS_SHA [REQUESTED]")
    current, last = sys.argv[1], sys.argv[2]
    requested = sys.argv[3] if len(sys.argv) == 4 else "all"
    print(target_for(current, last, requested))
