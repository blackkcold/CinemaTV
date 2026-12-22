#!/usr/bin/env python3
"""Compare equivalent end-of-series tasks without conflating key types."""
import argparse
import json
import subprocess
import sys
from pathlib import Path

p = argparse.ArgumentParser()
p.add_argument("baseline", type=Path)
p.add_argument("candidate", type=Path)
a = p.parse_args()
analyzer = Path(__file__).with_name("analyze-v2.py")
def summary(path):
    return json.loads(subprocess.check_output([sys.executable, str(analyzer), str(path)], text=True))
b, c = summary(a.baseline), summary(a.candidate)
if b["navigation"] != "v1" or c["navigation"] != "grouped":
    raise SystemExit("Expected flat baseline and grouped candidate")
if b["failedRuns"] or c["failedRuns"]:
    raise SystemExit("Incomplete task runs; review manifests before comparing")
bm = json.loads((a.baseline / "manifest.json").read_text())
cm = json.loads((a.candidate / "manifest.json").read_text())
for key in ("renderer", "avd"):
    if bm[key] != cm[key]:
        raise SystemExit("Environment mismatch: " + key)
if b["environment"] != c["environment"]:
    raise SystemExit("Measured device or refresh mismatch")
def group_map(report):
    return {(x["quality"], x["episodes"]): x for x in report["groups"]}
bg, cg = group_map(b), group_map(c)
if not bg or bg.keys() != cg.keys():
    raise SystemExit("Task groups differ or are empty")
out = []
for key in sorted(bg):
    x, y = bg[key], cg[key]
    if x["runs"] != y["runs"]:
        raise SystemExit("Unequal repetitions")
    out.append({"quality": key[0], "episodes": key[1], "baseline": x, "candidate": y})
print(json.dumps({"baselineSource": b["sourceSha"], "candidateSource": c["sourceSha"],
    "renderer": bm["renderer"], "avd": bm["avd"], "groups": out,
    "interpretation": "Equivalent end-of-series task; input counts and axes differ. Focus and frame percentiles are not same-input comparisons."},
    ensure_ascii=False, indent=2))
