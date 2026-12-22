#!/usr/bin/env python3
"""Run only on the explicitly named, isolated detail-pilot TV AVD."""
import argparse
import hashlib
import json
import re
import shlex
import uuid
import subprocess
from pathlib import Path

def digest(path):
    h = hashlib.sha256()
    with open(path, 'rb') as f:
        for block in iter(lambda: f.read(1048576), b''):
            h.update(block)
    return h.hexdigest()

def main():
    p = argparse.ArgumentParser()
    p.add_argument('--adb', required=True)
    p.add_argument('--serial', default='emulator-5588')
    p.add_argument('--server-port', type=int, default=5047)
    p.add_argument('--source-sha', required=True)
    p.add_argument('--app-apk', required=True, type=Path)
    p.add_argument('--test-apk', required=True, type=Path)
    p.add_argument('--out', required=True, type=Path)
    p.add_argument('--cycles', type=int, default=2)
    p.add_argument('--repeats', type=int, default=3)
    p.add_argument('--functional-only', action='store_true')
    p.add_argument('--performance-only', action='store_true')
    p.add_argument('--check-bounds', action='store_true')
    p.add_argument('--quality', choices=('FULL', 'BLUR'), help='Restrict performance runs')
    p.add_argument('--episodes', type=int, choices=(12, 36), help='Restrict performance runs')
    a = p.parse_args()
    if a.functional_only and a.performance_only:
        p.error('Choose at most one run mode')
    if not re.fullmatch('[0-9a-f]{40}', a.source_sha) or not re.fullmatch(r'emulator-\d+', a.serial):
        p.error('Full source SHA and emulator serial required')
    if not 1 <= a.cycles <= 10 or not 1 <= a.repeats <= 10:
        p.error('Cycles and repeats must be 1–10')
    def adb(*args, binary=False):
        args = list(map(str, args))
        # adb shell otherwise joins arguments without preserving remote quoting.
        if args and args[0] == 'shell':
            args = ['shell', shlex.join(args[1:])]
        cmd = [a.adb, '-P', str(a.server_port), '-s', a.serial, *args]
        return subprocess.check_output(cmd, text=not binary, stderr=subprocess.STDOUT)
    name = adb('emu', 'avd', 'name').splitlines()[0].strip()
    if name != 'detail-pilot-tv':
        raise SystemExit('Refusing device other than detail-pilot-tv')
    if adb('shell', 'getprop', 'sys.boot_completed').strip() != '1':
        raise SystemExit('AVD not booted')
    sf = adb('shell', 'dumpsys', 'SurfaceFlinger')
    renderer = next((line.strip() for line in sf.splitlines() if 'GLES:' in line), '')
    if not renderer or any(x in renderer.lower() for x in ('swiftshader', 'llvmpipe', 'software rasterizer')):
        raise SystemExit('Hardware GLES renderer required: ' + renderer)
    a.out.mkdir(parents=True, exist_ok=False)
    batch = a.source_sha[:12] + '-' + uuid.uuid4().hex[:8]
    app_hash, test_hash = digest(a.app_apk), digest(a.test_apk)
    meta = dict(sourceSha=a.source_sha, apkSha256=app_hash, testApkSha256=test_hash,
                avd=name, serial=a.serial, renderer=renderer,
                device=adb('shell', 'getprop', 'ro.product.model').strip(),
                sdk=adb('shell', 'getprop', 'ro.build.version.sdk').strip(),
                abi=adb('shell', 'getprop', 'ro.product.cpu.abi').strip(),
                size=adb('shell', 'wm', 'size').strip(), density=adb('shell', 'wm', 'density').strip(),
                display=adb('shell', 'dumpsys', 'display'))
    (a.out / 'device.json').write_text(json.dumps(meta, ensure_ascii=False, indent=2))
    for apk in (a.app_apk, a.test_apk):
        result = adb('install', '-r', '-t', apk)
        if 'Success' not in result:
            raise SystemExit(result)
    def instrument(class_method, run_id, quality='FULL', episodes=36):
        args = ['shell', 'am', 'instrument', '-w', '-r', '-e', 'class', class_method,
                '-e', 'sourceSha', a.source_sha, '-e', 'apkSha256', app_hash,
                '-e', 'testApkSha256', test_hash, '-e', 'renderer', renderer.replace(' ', '_'),
                '-e', 'runId', run_id, '-e', 'quality', quality, '-e', 'episodes', str(episodes),
                '-e', 'cycles', str(a.cycles), '-e', 'checkBounds', str(a.check_bounds).lower(),
                'dev.cinematv.test/androidx.test.runner.AndroidJUnitRunner']
        log = adb(*args)
        (a.out / (run_id + '.log')).write_text(log)
        if 'OK (' not in log or 'FAILURES!!!' in log or 'INSTRUMENTATION_FAILED' in log:
            collect(run_id)
            raise SystemExit('Instrumentation failed: ' + run_id + ' (see log)')
        return log
    folder = '/sdcard/Android/data/dev.cinematv/files/detail-pilot'
    def collect(prefix):
        listing = adb('shell', 'ls', folder)
        for filename in listing.splitlines():
            filename = filename.strip()
            if (filename.startswith(prefix + '-') and filename.endswith(('.png', '.jsonl'))) or filename == prefix + '.json':
                if not re.fullmatch(r'[A-Za-z0-9_.:-]+', filename):
                    continue
                data = adb('exec-out', 'cat', folder + '/' + filename, binary=True)
                (a.out / filename).write_bytes(data)
    manifest = dict(batch=batch, sourceSha=a.source_sha, apkSha256=app_hash, testApkSha256=test_hash,
                    successfulPerformanceRuns=[], complete=False)
    def save_manifest():
        (a.out / 'manifest.json').write_text(json.dumps(manifest, indent=2))
    save_manifest()
    if not a.performance_only:
        for quality in ('FULL', 'BLUR'):
            run_id = batch + '-functional-' + quality.lower()
            instrument('dev.cinematv.TvDetailDesignPilotTest#detailStatesAndDialogs', run_id, quality)
            collect(run_id)
    if a.functional_only:
        manifest['complete'] = True
        save_manifest()
        return
    for quality in ((a.quality,) if a.quality else ('FULL', 'BLUR')):
        for episodes in ((a.episodes,) if a.episodes else (12, 36)):
            for repeat in range(a.repeats):
                run_id = f'{batch}-{quality.lower()}-{episodes}-r{repeat+1}'
                instrument('dev.cinematv.TvDetailDesignPilotTest#inputToFocusedDrawAndFrameDeadlines',
                           run_id, quality, episodes)
                collect(run_id)
                result = json.loads((a.out / (run_id + '.json')).read_text())
                if (result['sourceSha'], result['apkSha256'], result['testApkSha256'],
                    result['requested'], result['actualDrawnTier'], result['episodes']) != (
                    a.source_sha, app_hash, test_hash, quality, quality, episodes):
                    raise SystemExit('Performance evidence identity or tier mismatch: ' + run_id)
                manifest['successfulPerformanceRuns'].append(run_id)
                save_manifest()
    manifest['complete'] = True
    save_manifest()

if __name__ == '__main__':
    main()
