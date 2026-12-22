#!/usr/bin/env python3
"""Dispatch-only legacy diagnostics. Window observations do not measure display FPS."""
import hashlib
import json
import math
import os
from pathlib import Path
import re
import subprocess
import sys
import uuid

APP = Path("app/build/outputs/apk/debug/app-debug.apk")
TEST = Path("app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk")
EXPECTED_TESTS = 7
FAILURE_STAGES = {"setup", "fixture", "initial-hero", "dispatch", "matched-draw",
                  "semantics", "frame-drain", "result"}
FAILURE_TARGETS = FAILURE_STAGES | {"hero-to-featured", "featured-to-hero"}
CLASSES = ("dev.cinematv.TvLegacyPerformanceTest,dev.cinematv.TvPerformancePreferenceNavigationTest,"
           "dev.cinematv.TvTabFocusNavigationTest,"
           "dev.cinematv.TvRouteBackTest#detailBackReturnsToTheSectionThatOpenedIt,"
           "dev.cinematv.TvPlayerBackLadderTest#backClosesThePanelThenHidesTheControlsThenLeavesThePlayer,"
           "dev.cinematv.TvHomeDelayedFocusTest")


def command(*args, timeout=180):
    return subprocess.run(args, capture_output=True, timeout=timeout, check=True).stdout


def adb_command(*args, timeout=180):
    port = os.environ.get("ADB_SERVER_PORT", "")
    if port and not (port.isdigit() and 1024 <= int(port) <= 65535):
        raise ValueError("Invalid private adb port")
    return command("adb", *(["-P", port] if port else []), *args, timeout=timeout)


def percentiles(values):
    ordered = sorted(values)
    def at(p):
        return round(ordered[math.ceil(p * len(ordered)) - 1] / 1_000_000, 3) if ordered else None
    return {"count": len(ordered), "p50Ms": at(.50), "p95Ms": at(.95)}


def summarize(raw):
    inputs = raw["inputs"]
    frames = raw["frames"]
    paths = {}
    for path in sorted({step["path"] for step in inputs}):
        steps = [s for s in inputs if s["path"] == path]
        latency = [s["matchedDrawNs"] - s["dispatchNs"] for s in steps
                   if "dispatchNs" in s and s.get("matchedDrawNs", -1) >= s["dispatchNs"]]
        paths[path] = {"inputs": len(steps), "correctFocus": sum(bool(s.get("correctFocus")) for s in steps),
                       "handled": sum(bool(s.get("handled")) for s in steps),
                       "dispatchToMatchedWindowDraw": percentiles(latency)}
    # Only frames whose vsync falls inside a measured input interval are included.
    windows = [(s["dispatchNs"], s["endNs"]) for s in inputs if "dispatchNs" in s and "endNs" in s]
    sampled = [f for f in frames if f.get("totalNs", -1) > 0 and
               any(start <= f.get("vsyncNs", -1) <= end for start, end in windows)]
    deadline = [f for f in sampled if f.get("deadlineNs", -1) > 0]
    return {"paths": paths, "windowFrameTotal": percentiles([f["totalNs"] for f in sampled]),
            "deadlineSamples": len(deadline),
            "deadlineMisses": sum(f["totalNs"] > f["deadlineNs"] for f in deadline) if deadline else None,
            "droppedCallbacks": sum(max(0, f.get("droppedCallbacks", 0)) for f in sampled),
            "actualDrawnTier": raw.get("actualDrawnTier"), "drawCounts": raw.get("drawCounts"),
            "sdk": raw["sdk"], "device": raw["device"], "abi": raw.get("abi"), "refreshHz": raw.get("refreshHz"),
            "scope": raw["scope"]}


def failure_context(raw):
    """Keep only bounded test-owned fields. Never include exception messages or arbitrary text."""
    stage, target = raw.get("stage"), raw.get("target")
    if not isinstance(stage, str) or not isinstance(target, str) or stage not in FAILURE_STAGES or target not in FAILURE_TARGETS:
        return None
    result = {"stage": stage, "target": target}
    index = raw.get("pressIndex")
    if type(index) is int and 0 <= index <= 8:
        result["pressIndex"] = index
    name = raw.get("exceptionType", "")
    if isinstance(name, str) and re.fullmatch(r"[A-Za-z][A-Za-z0-9_]{0,79}", name):
        result["exceptionType"] = name
    for key in ("windowFocus", "heroFocused", "expectedFocused", "bookmarkMatches"):
        if type(raw.get(key)) is bool:
            result[key] = raw[key]
    page = raw.get("page", "")
    if isinstance(page, str) and re.fullmatch(r"[A-Z_]{1,32}", page):
        result["page"] = page
    result["stack"] = []
    frames = raw.get("stack", [])
    for frame in (frames[:4] if isinstance(frames, list) else []):
        if not isinstance(frame, dict):
            continue
        method, line = frame.get("method", ""), frame.get("line")
        if isinstance(method, str) and re.fullmatch(r"[A-Za-z0-9_$]{1,120}", method) and type(line) is int and 0 < line < 10000:
            result["stack"].append({"method": method, "line": line})
    return result


def select_emulator():
    """Require Actions or an explicitly selected task-owned emulator and private adb server."""
    local = os.environ.get("CINEMA_LEGACY_ISOLATED_SERIAL", "")
    if os.environ.get("GITHUB_ACTIONS") != "true" and not (local and os.environ.get("ADB_SERVER_PORT")):
        raise ValueError("Requires GitHub Actions or an explicit isolated emulator and private adb server")
    listing = adb_command("devices").decode().splitlines()
    devices = [line.split()[0] for line in listing[1:] if len(line.split()) >= 2 and line.split()[1] == "device"]
    serial = local or (devices[0] if len(devices) == 1 else "")
    local_tcp = bool(local and re.fullmatch(r"127\.0\.0\.1:[0-9]+", local))
    if not (re.fullmatch(r"emulator-[0-9]+", serial) or local_tcp) or serial not in devices:
        raise ValueError("Expected one explicitly identified emulator")
    if adb_command("-s", serial, "shell", "getprop", "ro.kernel.qemu").strip() != b"1":
        raise ValueError("Target does not identify as an emulator")
    return serial


def main():
    if not (len(sys.argv) == 5 and sys.argv[1] in ("legacy26", "legacy29", "legacy30", "legacy31")
            and sys.argv[2:4] == ["1920x1080", "320"] and sys.argv[4] == CLASSES):
        sys.exit("Usage: qa-legacy-perf.py legacy{26,29,31} 1920x1080 320 TEST_CLASSES")
    lane = sys.argv[1]
    out = Path(os.environ.get("CINEMA_LEGACY_OUTPUT_DIR", "qa")
               if os.environ.get("CINEMA_LEGACY_ISOLATED_SERIAL") else "qa")
    out.mkdir(parents=True, exist_ok=True)
    summary_path = out / (lane + "-summary.json")
    result = {"schema": 1, "lane": lane, "status": "failed"}
    try:
        serial = select_emulator()
        def adb(*args, timeout=180):
            return adb_command("-s", serial, *args, timeout=timeout)
        local_sha = os.environ.get("CINEMA_LEGACY_SOURCE_SHA") if os.environ.get("CINEMA_LEGACY_ISOLATED_SERIAL") else None
        result["sourceSha"] = local_sha or command("git", "rev-parse", "HEAD").decode().strip()
        if not re.fullmatch(r"[a-f0-9]{40}", result["sourceSha"]):
            raise ValueError("Invalid source SHA")
        build_root = Path(os.environ.get("CINEMA_LEGACY_BUILD_ROOT", ".")) if local_sha else Path(".")
        app, test = build_root / APP, build_root / TEST
        if local_sha and os.environ.get("CINEMA_LEGACY_TEST_APK"):
            test = Path(os.environ["CINEMA_LEGACY_TEST_APK"])
        result["apkSha256"] = hashlib.sha256(app.read_bytes()).hexdigest()
        result["testApkSha256"] = hashlib.sha256(test.read_bytes()).hexdigest()
        result["runId"] = uuid.uuid4().hex
        sdk = int(adb("shell", "getprop", "ro.build.version.sdk").strip())
        if sdk != int(lane.removeprefix("legacy")):
            raise ValueError("Unexpected device API")
        adb("shell", "wm", "size", "1920x1080")
        adb("shell", "wm", "density", "320")
        adb("shell", "svc", "power", "stayon", "true")
        adb("shell", "wm", "dismiss-keyguard")
        adb("shell", "settings", "put", "secure", "immersive_mode_confirmations", "confirmed")
        adb("install", "-r", "-t", str(app))
        adb("install", "-r", "-t", str(test))
        sf = adb("shell", "dumpsys", "SurfaceFlinger").decode(errors="replace")
        result["renderer"] = next((line.strip()[:500] for line in sf.splitlines()
                                   if re.search(r"\bGLES:", line)), "unavailable")
        output = adb("shell", "am", "instrument", "-w", "-r", "-e", "class", CLASSES,
                     "-e", "legacyRunId", result["runId"], "-e", "sourceSha", result["sourceSha"],
                     "-e", "apkSha256", result["apkSha256"], "-e", "testApkSha256", result["testApkSha256"],
                     "-e", "expectedApi", str(sdk), "dev.cinematv.test/androidx.test.runner.AndroidJUnitRunner",
                     timeout=900).decode(errors="replace")
        try:
            raw = json.loads(adb("exec-out", "run-as", "dev.cinematv", "cat",
                                 "files/legacy-perf-" + result["runId"] + ".json"))
            (out / (lane + "-raw.json")).write_text(json.dumps(raw, indent=2) + "\n")
            result.update(summarize(raw))
        except (ValueError, KeyError, subprocess.SubprocessError):
            raw = None
        match = re.search(r"OK \((\d+) tests?\)", output)
        if not match or int(match.group(1)) != EXPECTED_TESTS or "FAILURES!!!" in output or "INSTRUMENTATION_STATUS_CODE: -" in output:
            try:
                failure = json.loads(adb("exec-out", "run-as", "dev.cinematv", "cat",
                                         "files/legacy-perf-" + result["runId"] + "-failure.json"))
                safe = failure_context(failure)
                if safe:
                    result["failureContext"] = safe
            except (ValueError, KeyError, TypeError, subprocess.SubprocessError):
                pass
            failures = []
            for block in output.split("INSTRUMENTATION_STATUS_CODE: -2")[:-1]:
                tail = block.rsplit("INSTRUMENTATION_STATUS_CODE:", 1)[-1]
                names = dict(re.findall(r"INSTRUMENTATION_STATUS: (class|test)=([A-Za-z0-9_.#$]+)", tail))
                exception = re.search(r"(?:^|\n)(?:INSTRUMENTATION_STATUS: stack=)?([A-Za-z][A-Za-z0-9_.$]*(?:Exception|Error|Failure))", tail)
                locations = re.findall(r"at (dev\.cinematv\.[A-Za-z0-9_.$]+\([A-Za-z0-9_]+\.kt:\d+\))", tail)
                failures.append({"class": names.get("class"), "test": names.get("test"),
                                 "exception": exception.group(1) if exception else None,
                                 "locations": locations[:4]})
            result["testFailures"] = failures
            raise ValueError("Instrumentation failed or skipped tests")
        if raw is None:
            raise ValueError("Missing or invalid raw measurement")
        if len(raw["inputs"]) != 8 or any(not s.get("correctFocus") or not s.get("handled") for s in raw["inputs"]):
            raise ValueError("Incomplete or incorrect input samples")
        if not raw.get("actualDrawnTier") or not result["windowFrameTotal"]["count"]:
            raise ValueError("Missing material or frame samples")
        result["status"] = "passed"
    except (ValueError, KeyError, OSError, subprocess.SubprocessError) as error:
        result["error"] = str(error) if isinstance(error, ValueError) else type(error).__name__
    finally:
        summary_path.write_text(json.dumps(result, indent=2) + "\n")
    print(f"{lane}: {result['status']} ({summary_path})")
    return int(result["status"] != "passed")


if __name__ == "__main__":
    sys.exit(main())
