#!/usr/bin/env python3
"""Summarize TV focus traces. Window draws are observations, not display presentation."""
import argparse
import json
import math
from collections import defaultdict
from pathlib import Path


def percentiles(values):
    ordered = sorted(values)
    if not ordered:
        return {"count": 0, "p50Ms": None, "p95Ms": None}
    def at(p):
        return round(ordered[max(0, math.ceil(p * len(ordered)) - 1)] / 1_000_000, 3)
    return {"count": len(ordered), "p50Ms": at(.50), "p95Ms": at(.95)}


def summarize(trace):
    if trace.get("schema") != 1:
        raise ValueError("Unsupported trace schema")
    groups = defaultdict(lambda: {"inputs": 0, "wrongFocus": 0, "missingDispatch": 0,
                                  "missingFocusEvent": 0, "missingDraw": 0,
                                  "focusNs": [], "drawNs": [], "frameNs": [], "deadlineNs": [],
                                  "deadlineMisses": 0, "droppedCallbacks": 0})
    events = sorted(trace["focusEvents"], key=lambda e: e["observedNs"])
    draws = sorted(trace["windowDrawNs"])
    frames = sorted(trace["frames"], key=lambda f: f["vsyncNs"])
    for step in trace["inputs"]:
        group = groups[step["path"]]
        group["inputs"] += 1
        if not step.get("correctFocus"):
            group["wrongFocus"] += 1
        start, end = step.get("dispatchNs"), step.get("endNs", step.get("startNs"))
        if start is None:
            group["missingDispatch"] += 1
            continue
        # Require the expected label in the accessibility event. A focus event from
        # another control cannot be attributed to this key. Never fill missing pairs.
        expected = step["expected"]
        event = next((e for e in events if start <= e["observedNs"] <= end
                      and expected in (e.get("text", "") + " " + e.get("description", ""))), None)
        if event is None:
            group["missingFocusEvent"] += 1
        else:
            focus = event["observedNs"]
            if step.get("correctFocus"):
                group["focusNs"].append(focus - start)
            draw = next((d for d in draws if focus <= d <= end), None)
            if draw is None:
                group["missingDraw"] += 1
            elif step.get("correctFocus"):
                group["drawNs"].append(draw - start)
        for frame in frames:
            if start <= frame["vsyncNs"] <= end:
                total, deadline = frame.get("totalNs", -1), frame.get("deadlineNs", -1)
                group["droppedCallbacks"] += frame.get("droppedCallbacks", 0)
                if total > 0:
                    group["frameNs"].append(total)
                    if deadline > 0:
                        group["deadlineNs"].append(deadline)
                        group["deadlineMisses"] += int(total > deadline)
    result = {}
    for name, group in groups.items():
        result[name] = {k: v for k, v in group.items() if not k.endswith("Ns")}
        result[name].update(focusObservation=percentiles(group["focusNs"]),
                            nextWindowDraw=percentiles(group["drawNs"]),
                            frameDuration=percentiles(group["frameNs"]),
                            deadlineSamples=len(group["deadlineNs"]))
    return {"sourceSha": trace["sourceSha"], "apkSha256": trace["apkSha256"],
            "device": trace["device"], "renderer": trace["renderer"],
            "refreshHz": trace["refreshHz"], "actualDrawnTier": trace["actualDrawnTier"],
            "scope": trace["scope"], "paths": result}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("traces", nargs="+", type=Path)
    args = parser.parse_args()
    print(json.dumps([summarize(json.loads(path.read_text())) for path in args.traces],
                     ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
