#!/usr/bin/env python3
"""Compare identical 12-episode input sequences, preserving axis boundaries."""
import argparse
import hashlib
import json
import math
from pathlib import Path

p = argparse.ArgumentParser()
p.add_argument("baseline", type=Path)
p.add_argument("candidate", type=Path)
p.add_argument("--expected-repeats", type=int, default=3)
a = p.parse_args()
def p95(xs):
    return sorted(xs)[math.ceil(len(xs) * .95) - 1] if xs else None
def read(directory):
    m = json.loads((directory / "manifest.json").read_text())
    if m["suite"] != "legacy12" or not m["runs"] or any(not r["passed"] for r in m["runs"]):
        raise SystemExit("Incomplete legacy12 run")
    groups, env = {}, None
    for run in m["runs"]:
        if run["test"] != "dev.cinematv.TvDetailDesignPilotTest#inputToFocusedDrawAndFrameDeadlines":
            raise SystemExit("Unexpected legacy12 test")
        artifacts = run.get("artifactSha256", {})
        for name, expected in artifacts.items():
            if hashlib.sha256((directory / name).read_bytes()).hexdigest() != expected:
                raise SystemExit("Artifact hash mismatch: " + name)
        path = directory / (run["runId"] + ".json")
        if not path.exists() or path.name not in artifacts:
            raise SystemExit("Missing legacy12 artifact: " + path.name)
        d = json.loads(path.read_text())
        for k in ("sourceSha", "apkSha256", "testApkSha256"):
            if d[k] != m[k]: raise SystemExit("Identity mismatch: " + k)
        tier = run["options"]["quality"]
        if tier not in ("FULL", "BLUR") or run["options"].get("episodes") != "12":
            raise SystemExit("Unexpected legacy12 options")
        counts = d["detailDrawCounts"]
        if (d["requested"] != tier or d["actualDrawnTier"] != tier or d["episodes"] != 12
            or d["columns"] != 4 or d["policyFailed"] or counts["basic"] or counts["sourcePresent"] <= 0
            or any(x != tier + ":false:true" for x in d["policyHistory"])):
            raise SystemExit("Invalid 12-episode material or layout")
        if (tier == "FULL" and (not counts["full"] or counts["blur"])) or (
            tier == "BLUR" and (not counts["blur"] or counts["full"])):
            raise SystemExit("Drawn tier mismatch")
        e = tuple(d[k] for k in ("device", "sdk", "abi", "renderer", "refreshHz", "widthPx", "heightPx"))
        if env is not None and e != env: raise SystemExit("Environment changed")
        env = e
        for axis in ("entry", "horizontal", "vertical"):
            g = groups.setdefault((tier, axis), {"runs": 0, "focus": [], "frames": [], "miss": 0, "dropped": 0})
            g["runs"] += 1
            inputs = [s for s in d["inputs"] if s["axis"] == axis]
            if any(not s["handled"] or not 0 < s["dispatchNs"] <= s["focusDrawNs"] <= s["endNs"] for s in inputs):
                raise SystemExit("Invalid input")
            g["focus"].extend((s["focusDrawNs"] - s["dispatchNs"]) / 1e6 for s in inputs)
            for f in d["frames"]:
                if not any(s["dispatchNs"] <= f["vsyncNs"] <= s["endNs"] for s in inputs): continue
                g["dropped"] += max(0, f["droppedCallbacks"])
                if f["totalNs"] <= 0 or f["deadlineNs"] <= 0: continue
                g["frames"].append(f["totalNs"] / 1e6)
                g["miss"] += f["totalNs"] > f["deadlineNs"]
    expected_groups = {(q, axis) for q in ("FULL", "BLUR") for axis in ("entry", "horizontal", "vertical")}
    if a.expected_repeats < 1 or groups.keys() != expected_groups or any(
        g["runs"] != a.expected_repeats for g in groups.values()
    ):
        raise SystemExit("Incomplete legacy12 groups or repetitions")
    return m, env, groups
bm, be, bg = read(a.baseline)
cm, ce, cg = read(a.candidate)
if be != ce or bm["renderer"] != cm["renderer"] or bg.keys() != cg.keys():
    raise SystemExit("Environment or protocol mismatch")
def metrics(g):
    if not g["focus"] or not g["frames"]: raise SystemExit("No valid samples")
    return {"runs": g["runs"], "focusSamples": len(g["focus"]), "focusP95Ms": p95(g["focus"]),
            "validFrames": len(g["frames"]), "frameTotalP95Ms": p95(g["frames"]),
            "deadlineMissRate": g["miss"] / len(g["frames"]), "droppedCallbacks": g["dropped"]}
rows = []
for key in sorted(bg):
    x, y = metrics(bg[key]), metrics(cg[key])
    if (x["runs"], x["focusSamples"]) != (y["runs"], y["focusSamples"]):
        raise SystemExit("Input count mismatch")
    rows.append({"quality": key[0], "axis": key[1], "baseline": x, "candidate": y})
print(json.dumps({"baselineSource": bm["sourceSha"], "candidateSource": cm["sourceSha"],
                  "environment": be, "groups": rows}, ensure_ascii=False, indent=2))
