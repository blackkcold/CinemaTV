#!/usr/bin/env python3
"""Run opt-in native instrumentation on the named isolated pilot AVD only."""
import argparse
import hashlib
import json
import pathlib
import shlex
import subprocess
import uuid

p = argparse.ArgumentParser()
p.add_argument("--adb", required=True)
p.add_argument("--source-sha", required=True)
p.add_argument("--app-apk", required=True, type=pathlib.Path)
p.add_argument("--test-apk", required=True, type=pathlib.Path)
p.add_argument("--out", required=True, type=pathlib.Path)
p.add_argument("--navigation", choices=["v1", "grouped"], required=True)
p.add_argument("--suite", choices=["detail", "dialogs", "tasks", "legacy12", "legacy36"], required=True)
p.add_argument("--renderer", required=True)
p.add_argument("--repeats", type=int, default=3)
p.add_argument("--allow-no-new-material-draw", action="store_true",
               help="Opt in to the legacy12 protocol that records zero new material draws separately")
p.add_argument("--only", action="append", help="Select jobs by scenario, method or episode count; repeat to include more")
a = p.parse_args()
assert len(a.source_sha) == 40 and all(c in "0123456789abcdef" for c in a.source_sha)
assert 1 <= a.repeats <= 10
if a.allow_no_new_material_draw and a.suite != "legacy12":
    p.error("--allow-no-new-material-draw is only valid for legacy12")
adb = [a.adb, "-P", "5047", "-s", "emulator-5588"]
def call(args, binary=False):
    return subprocess.check_output(adb + args, text=not binary)
def shell(*args):
    return call(["shell", shlex.join(args)])
if "detail-pilot-tv" not in call(["emu", "avd", "name"]).splitlines():
    raise SystemExit("Refusing to operate on an unrecognized AVD")
if shell("getprop", "sys.boot_completed").strip() != "1":
    raise SystemExit("AVD not booted")
def sha(path):
    digest = hashlib.sha256()
    with path.open("rb") as f:
        for block in iter(lambda: f.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest()
appsha, testsha = sha(a.app_apk), sha(a.test_apk)
a.out.mkdir(parents=True, exist_ok=False)
for apk in [a.app_apk, a.test_apk]:
    call(["install", "-r", "-t", str(apk)])
for package, expected in [("dev.cinematv", appsha), ("dev.cinematv.test", testsha)]:
    paths = shell("pm", "path", package).strip().splitlines()
    if len(paths) != 1 or not paths[0].startswith("package:"):
        raise SystemExit("Unexpected installed package path")
    if shell("sha256sum", paths[0][8:]).split()[0] != expected:
        raise SystemExit("Installed package hash mismatch: " + package)
manifest = {"sourceSha": a.source_sha, "apkSha256": appsha, "testApkSha256": testsha,
            "renderer": a.renderer, "navigation": a.navigation, "suite": a.suite,
            "avd": "detail-pilot-tv", "runs": []}
if a.suite == "detail":
    scenarios = ["film", "short", "resume-favorite", "loading-retry", "empty", "detail-dialogs", "reduced-motion", "first-screens"]
    scenarios += ["last-screens"]
    if a.navigation == "grouped":
        scenarios += ["long-title", "groups", "tail-boundary", "last", "current", "watched", "notice", "shapes"]
    jobs = [("dev.cinematv.TvDetailDesignV2Test#detailIntent", {"scenario": s, "quality": q, "navigation": a.navigation})
            for s in scenarios for q in ["FULL", "BLUR"]]
elif a.suite == "dialogs":
    jobs = [(cls + "#" + method, {"pilotEvidence": "true"}) for cls, method in [
        ("dev.cinematv.TvLibraryCatalogControlsTest", "discoveryPagingPreservesCoverflowAndRemoteReturn"),
        ("dev.cinematv.TvLibraryCatalogControlsTest", "cleanupCancelBackConfirmAndStatusRemoval"),
        ("dev.cinematv.TvManualWorkAssociationTest", "explicitEvidenceCancelBackSpecialsUnknownUnlinkUndo"),
        ("dev.cinematv.TvRecommendationDashboardTest", "showsLiveSnapshotAndReturnsDpadFocus"),
        ("dev.cinematv.TvSharedDialogPilotTest", "libraryReviewPreservesUnmatchedCheckpoint"),
        ("dev.cinematv.TvSharedDialogPilotTest", "searchFiltersPreserveQueryAndClearOnlyFilters"),
        ("dev.cinematv.TvSharedDialogPilotTest", "pageEntryRemoteFocusTrace"),
        ("dev.cinematv.TvDiagnosticsUiTest", "remoteTogglesLoggingAndReturnsFocusToTheEntry"),
        ("dev.cinematv.TvDiagnosticsConfirmFocusTest", "clearingLogsDefaultsFocusToCancelAndKeepsTheLogs")]]
elif a.suite == "tasks":
    jobs = [("dev.cinematv.TvDetailDesignV2Test#navigateToLastEpisodeTask",
             {"quality": q, "episodes": str(n), "navigation": a.navigation})
            for q in ["FULL", "BLUR"] for n in [36, 101] for _ in range(a.repeats)]
else:
    jobs = [("dev.cinematv.TvDetailDesignPilotTest#inputToFocusedDrawAndFrameDeadlines",
             {"quality": q, "episodes": "12" if a.suite == "legacy12" else "36", "cycles": "2",
              **({"allowNoNewMaterialDraw": "true"} if a.allow_no_new_material_draw else {})})
            for q in ["FULL", "BLUR"] for _ in range(a.repeats)]
if a.only:
    jobs = [(cls, opts) for cls, opts in jobs if any(
        term in cls or any(term in str(value) for value in opts.values()) for term in a.only)]
    if not jobs:
        raise SystemExit("No matching jobs")
for cls, opts in jobs:
    run = uuid.uuid4().hex
    extras = {"sourceSha": a.source_sha, "apkSha256": appsha, "testApkSha256": testsha,
              "runId": run, "renderer": a.renderer, **opts}
    args = ["am", "instrument", "-w", "-r", "-e", "class", cls]
    for key, value in extras.items():
        args += ["-e", key, value]
    args += ["dev.cinematv.test/androidx.test.runner.AndroidJUnitRunner"]
    try:
        log = subprocess.check_output(adb + ["shell", shlex.join(args)], text=True,
                                      stderr=subprocess.STDOUT, timeout=600)
    except subprocess.TimeoutExpired as e:
        log = (e.output or b"").decode(errors="replace") + "\nInstrumentation timed out.\n"
    except subprocess.CalledProcessError as e:
        log = e.output or "adb command failed"
    (a.out / (run + ".log")).write_text(log)
    passed = "OK (1 test)" in log and "FAILURES!!!" not in log
    folder = "/sdcard/Android/data/dev.cinematv/files/detail-pilot-v2"
    if "TvDetailDesignPilotTest#" in cls:
        folder = "/sdcard/Android/data/dev.cinematv/files/detail-pilot"
    try:
        names = shell("ls", "-1", folder).splitlines()
    except subprocess.CalledProcessError:
        names = []
    artifacts = {}
    logname = run + ".log"
    artifacts[logname] = sha(a.out / logname)
    for name in names:
        if name.startswith(run + "-") or name == run + ".json":
            (a.out / name).write_bytes(call(["exec-out", "cat", folder + "/" + name], binary=True))
            artifacts[name] = sha(a.out / name)
    manifest["runs"].append({"runId": run, "test": cls, "options": opts, "passed": passed,
                             "artifactSha256": artifacts})
    (a.out / "manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2))
    print(cls, opts, "PASS" if passed else "FAIL", flush=True)
if not all(r["passed"] for r in manifest["runs"]):
    raise SystemExit(1)
