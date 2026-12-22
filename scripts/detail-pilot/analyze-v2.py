#!/usr/bin/env python3
"""Summarize only successful, identity-matched pilot task windows."""
import argparse
import hashlib
import json
import math
from pathlib import Path

p = argparse.ArgumentParser()
p.add_argument("directory", type=Path)
p.add_argument("--expected-repeats", type=int, default=3)
a = p.parse_args()
manifest = json.loads((a.directory / "manifest.json").read_text())
if manifest["suite"] != "tasks" or a.expected_repeats < 1:
    raise ValueError("Expected a tasks manifest and positive repetition count")
groups = {}
environment = None
def percentile(xs, pct=0.95):
    return sorted(xs)[max(0, math.ceil(len(xs) * pct) - 1)] if xs else None
for run in manifest["runs"]:
    for name, expected in run.get("artifactSha256", {}).items():
        if hashlib.sha256((a.directory / name).read_bytes()).hexdigest() != expected:
            raise ValueError("Artifact hash mismatch: " + name)
    if run["test"] != "dev.cinematv.TvDetailDesignV2Test#navigateToLastEpisodeTask":
        raise ValueError("Unexpected test in tasks manifest")
    if not run["passed"]:
        continue
    path = a.directory / (run["runId"] + "-task.json")
    if not path.exists() or path.name not in run.get("artifactSha256", {}):
        raise ValueError("Missing task artifact: " + path.name)
    r = json.loads(path.read_text())
    current_environment = {key: r[key] for key in ("device", "sdk", "refreshHz", "renderer")}
    if environment is not None and environment != current_environment:
        raise ValueError("Device or renderer changed during sampling")
    environment = current_environment
    for key in ("sourceSha", "apkSha256", "testApkSha256"):
        if r[key] != manifest[key]:
            raise ValueError("Identity mismatch: " + key)
    opts = run["options"]
    if r["requested"] != opts["quality"] or r["episodes"] != int(opts["episodes"]) or r["navigation"] != manifest["navigation"]:
        raise ValueError("Task mismatch")
    q = r["requested"]
    if q not in ("FULL", "BLUR") or r["episodes"] not in (36, 101):
        raise ValueError("Unexpected task group")
    if r["policyHistory"] != [q + ":false:true"] or r["basicDraws"] or not r["sourcePresent"]:
        raise ValueError("Invalid material window")
    if (q == "FULL" and (not r["fullDraws"] or r["blurDraws"])) or (q == "BLUR" and (not r["blurDraws"] or r["fullDraws"])):
        raise ValueError("Unexpected drawn tier")
    g = groups.setdefault((q, r["episodes"]), {"steps": [], "wall": [], "focus": [], "axis": {},
                                               "frames": [], "misses": 0, "dropped": 0})
    inputs = r["inputs"]
    if not inputs or any(not (0 < s["dispatchNs"] <= s["focusDrawNs"] <= s["endNs"]) for s in inputs):
        raise ValueError("Invalid focus sample")
    g["steps"].append(len(inputs))
    g["wall"].append((r["endNs"] - r["startNs"]) / 1e6)
    for s in inputs:
        ms = (s["focusDrawNs"] - s["dispatchNs"]) / 1e6
        g["focus"].append(ms)
        g["axis"].setdefault(s["axis"], []).append(ms)
    for f in r["frames"]:
        if not r["startNs"] <= f["vsyncNs"] <= r["endNs"] or f["totalNs"] <= 0 or f["deadlineNs"] <= 0:
            continue
        g["frames"].append(f["totalNs"] / 1e6)
        g["misses"] += f["totalNs"] > f["deadlineNs"]
        g["dropped"] += max(0, f["droppedCallbacks"])
summary = {"sourceSha": manifest["sourceSha"], "apkSha256": manifest["apkSha256"],
           "testApkSha256": manifest["testApkSha256"], "navigation": manifest["navigation"],
           "environment": environment,
           "failedRuns": sum(not r["passed"] for r in manifest["runs"]), "groups": []}
expected_groups = {(q, n) for q in ("FULL", "BLUR") for n in (36, 101)}
if groups.keys() != expected_groups or any(len(g["steps"]) != a.expected_repeats for g in groups.values()):
    raise ValueError("Incomplete task groups or repetition counts")
for (quality, episodes), g in sorted(groups.items()):
    if not g["frames"]:
        raise ValueError("No valid deadline samples")
    summary["groups"].append({"quality": quality, "episodes": episodes, "runs": len(g["steps"]),
        "inputsPerRun": g["steps"], "taskWallP95Ms": percentile(g["wall"]),
        "focusSamples": len(g["focus"]), "focusP95Ms": percentile(g["focus"]),
        "axisFocusP95Ms": {k: percentile(v) for k, v in g["axis"].items()},
        "validFrameSamples": len(g["frames"]), "frameTotalP95Ms": percentile(g["frames"]),
        "deadlineMissRate": g["misses"] / len(g["frames"]) if g["frames"] else None,
        "droppedCallbacks": g["dropped"]})
print(json.dumps(summary, ensure_ascii=False, indent=2))
