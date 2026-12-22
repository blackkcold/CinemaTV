#!/usr/bin/env python3
"""Same-emulator, debug-only ABBA comparison. Never used by the acceptance matrix."""
import hashlib
import importlib.util
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import uuid

spec = importlib.util.spec_from_file_location("legacy_perf", Path(__file__).with_name("qa-legacy-perf.py"))
perf = importlib.util.module_from_spec(spec)
spec.loader.exec_module(perf)
BASE = "4ea8a213277cdb9894a9db6f8f1a00ef6c42e5bc"
FINAL = "27cfcc8fee90c87b1e0303d2871ddc600a8c9ec4"
SELECTOR = "dev.cinematv.TvLegacyPerformanceTest#realRemoteRoundTrips"
ORDER = "ABBAABBA"


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def main():
    if (os.environ.get("GITHUB_ACTIONS") != "true" or
        os.environ.get("GITHUB_EVENT_NAME") != "workflow_dispatch" or
        os.environ.get("GITHUB_REF_NAME") != "codex/legacy-tv-same-emulator-lab" or len(sys.argv) != 5):
        raise SystemExit("GitHub Actions diagnostic arguments required")
    lane, size, density, _ = sys.argv[1:]
    if lane not in ("legacy26", "legacy29", "legacy31") or (size, density) != ("1920x1080", "320"):
        raise SystemExit("Unexpected diagnostic lane")
    out = Path("qa") / "abba" / lane
    out.mkdir(parents=True, exist_ok=True)
    apps = {"A": Path(os.environ["CINEMA_ABBA_BASELINE_APK"]), "B": perf.APP}
    test = perf.TEST
    result = {"schema": 1, "lane": lane, "order": ORDER, "status": "failed",
              "testSourceSha": FINAL, "testApkSha256": sha(test),
              "production": {key: {"sourceSha": BASE if key == "A" else FINAL,
                                    "apkSha256": sha(path)} for key, path in apps.items()},
              "runs": []}
    try:
        serial = perf.select_emulator()
        def adb(*args, timeout=180):
            return perf.adb_command("-s", serial, *args, timeout=timeout)
        sdk = int(adb("shell", "getprop", "ro.build.version.sdk").strip())
        if sdk != int(lane.removeprefix("legacy")):
            raise ValueError("Unexpected API")
        for args in (("shell", "wm", "size", size), ("shell", "wm", "density", density),
                     ("shell", "svc", "power", "stayon", "true"),
                     ("shell", "wm", "dismiss-keyguard"),
                     ("shell", "settings", "put", "secure", "immersive_mode_confirmations", "confirmed")):
            adb(*args)
        sf = adb("shell", "dumpsys", "SurfaceFlinger").decode(errors="replace")
        result["renderer"] = next((line.strip()[:500] for line in sf.splitlines()
                                   if re.search(r"\bGLES:", line)), "unavailable")
        adb("install", "-r", "-t", str(apps["A"]))
        adb("install", "-r", "-t", str(test))
        for index, variant in enumerate(ORDER, 1):
            run_id = uuid.uuid4().hex
            entry = {"index": index, "variant": variant, "runId": run_id, "status": "failed"}
            result["runs"].append(entry)
            folder = out / f"{index:02d}-{variant}"
            folder.mkdir()
            try:
                adb("shell", "am", "force-stop", "dev.cinematv")
                adb("install", "-r", "-t", str(apps[variant]))
                if adb("shell", "pm", "clear", "dev.cinematv").strip() != b"Success":
                    raise ValueError("Unable to reset application state")
                provenance = result["production"][variant]
                output = adb("shell", "am", "instrument", "-w", "-r", "-e", "class", SELECTOR,
                             "-e", "legacyRunId", run_id, "-e", "sourceSha", provenance["sourceSha"],
                             "-e", "apkSha256", provenance["apkSha256"],
                             "-e", "testApkSha256", result["testApkSha256"],
                             "-e", "expectedApi", str(sdk),
                             "dev.cinematv.test/androidx.test.runner.AndroidJUnitRunner",
                             timeout=150).decode(errors="replace")
                try:
                    raw = json.loads(adb("exec-out", "run-as", "dev.cinematv", "cat",
                                         f"files/legacy-perf-{run_id}.json"))
                    (folder / "raw.json").write_text(json.dumps(raw, indent=2) + "\n")
                    entry["summary"] = perf.summarize(raw)
                    if (raw.get("sourceSha") != provenance["sourceSha"] or
                        raw.get("apkSha256") != provenance["apkSha256"] or
                        raw.get("testApkSha256") != result["testApkSha256"] or
                        raw.get("runId") != run_id or len(raw["inputs"]) != 8 or
                        any(not s.get("correctFocus") or not s.get("handled") for s in raw["inputs"]) or
                        not raw.get("actualDrawnTier") or not entry["summary"]["windowFrameTotal"]["count"]):
                        raise ValueError("Invalid measurement")
                except (subprocess.SubprocessError, KeyError, json.JSONDecodeError):
                    raise ValueError("Missing or invalid measurement") from None
                if (not re.search(r"OK \(1 test\)", output) or "FAILURES!!!" in output or
                    "INSTRUMENTATION_STATUS_CODE: -" in output):
                    raise ValueError("Instrumentation failed")
                entry["status"] = "passed"
            except (ValueError, KeyError, OSError, subprocess.SubprocessError) as exc:
                entry["error"] = str(exc) if isinstance(exc, ValueError) else type(exc).__name__
                try:
                    failure = json.loads(adb("exec-out", "run-as", "dev.cinematv", "cat",
                                             f"files/legacy-perf-{run_id}-failure.json"))
                    entry["failureContext"] = perf.failure_context(failure)
                except (ValueError, KeyError, TypeError, subprocess.SubprocessError):
                    pass
            finally:
                (folder / "summary.json").write_text(json.dumps(entry, indent=2) + "\n")
                (out / "summary.json").write_text(json.dumps(result, indent=2) + "\n")
        if all(run["status"] == "passed" for run in result["runs"]):
            result["status"] = "passed"
    except (ValueError, KeyError, OSError, subprocess.SubprocessError) as exc:
        result["error"] = str(exc) if isinstance(exc, ValueError) else type(exc).__name__
    finally:
        (out / "summary.json").write_text(json.dumps(result, indent=2) + "\n")
    print(f"{lane}: {result['status']}")
    return int(result["status"] != "passed")


if __name__ == "__main__":
    sys.exit(main())
