#!/usr/bin/env python3
"""Run existing smoke tests on the already installed isolated pilot APKs."""
import argparse
import json
import re
import shlex
import subprocess
from pathlib import Path
from run import digest

def main():
    p = argparse.ArgumentParser()
    p.add_argument('--adb', required=True)
    p.add_argument('--serial', default='emulator-5588')
    p.add_argument('--server-port', type=int, default=5047)
    p.add_argument('--source-sha', required=True)
    p.add_argument('--app-apk', type=Path, required=True)
    p.add_argument('--test-apk', type=Path, required=True)
    p.add_argument('--out', type=Path, required=True)
    a = p.parse_args()
    if not re.fullmatch(r'emulator-\d+', a.serial) or not re.fullmatch('[0-9a-f]{40}', a.source_sha):
        p.error('Explicit emulator and full SHA required')
    def adb(*args):
        return subprocess.check_output([a.adb, '-P', str(a.server_port), '-s', a.serial, *args], text=True,
                                       stderr=subprocess.STDOUT)
    def shell(*args):
        return adb('shell', shlex.join(args))
    if adb('emu', 'avd', 'name').splitlines()[0].strip() != 'detail-pilot-tv':
        raise SystemExit('Refusing non-pilot device')
    hashes = [digest(a.app_apk), digest(a.test_apk)]
    for package, expected in zip(('dev.cinematv', 'dev.cinematv.test'), hashes):
        paths = shell('pm', 'path', package).strip().splitlines()
        if len(paths) != 1 or not paths[0].startswith('package:'):
            raise SystemExit('Unexpected installed package: ' + package)
        actual = shell('sha256sum', paths[0][8:]).split()[0]
        if actual != expected:
            raise SystemExit('Installed APK differs: ' + package)
    a.out.mkdir(parents=True, exist_ok=False)
    results = []
    for cls, method in (
        ('MainActivityPathSmokeTest', 'firstRunSettingsBackReturnsToHomeThenHomeBackLeavesTheApp'),
        ('TvPlayerBackLadderTest', 'backClosesThePanelThenHidesTheControlsThenLeavesThePlayer'),
        ('TvPlayerBackLadderTest', 'playbackErrorKeepsFocusInRecoveryAndReturnsToSourceSearch'),
    ):
        name = cls + '#' + method
        log = shell('am', 'instrument', '-w', '-r', '-e', 'class', 'dev.cinematv.' + name,
                    'dev.cinematv.test/androidx.test.runner.AndroidJUnitRunner')
        (a.out / (cls + '-' + method + '.log')).write_text(log)
        results.append({'test': name, 'passed': 'OK (1 test)' in log and 'FAILURES!!!' not in log
                        and 'INSTRUMENTATION_STATUS_CODE: -3' not in log})
    (a.out / 'results.json').write_text(json.dumps({'sourceSha': a.source_sha, 'apkSha256': hashes[0],
        'testApkSha256': hashes[1], 'tests': results}, indent=2))
    if not all(r['passed'] for r in results):
        raise SystemExit('One or more existing smoke tests failed or skipped')

if __name__ == '__main__':
    main()
