#!/usr/bin/env python3
"""Summarize raw input/focus-draw and FrameMetrics observations by axis."""
import argparse
import json
import math
from pathlib import Path

def distribution(values):
    v = sorted(values)
    if not v:
        return None
    return {'n': len(v), **{f'p{p}': round(v[max(0, math.ceil(p * len(v) / 100) - 1)], 3)
                            for p in (50, 90, 95, 99)}, 'max': round(v[-1], 3)}

def summarize(path):
    d = json.loads(path.read_text())
    frames = d['frames']
    result = {'run': d['runId'], 'sourceSha': d['sourceSha'], 'apkSha256': d['apkSha256'],
              'testApkSha256': d['testApkSha256'], 'requested': d['requested'],
              'actualDrawnTier': d['actualDrawnTier'], 'detailDrawCounts': d['detailDrawCounts'],
              'episodes': d['episodes'], 'refreshHz': d['refreshHz'], 'axes': {}}
    for axis in ('entry', 'horizontal', 'vertical'):
        inputs = [s for s in d['inputs'] if s['axis'] == axis]
        good = [s for s in inputs if s['handled'] and 0 < s['dispatchNs'] <= s['focusDrawNs'] <= s['endNs']]
        selected = [f for f in frames if any(s['dispatchNs'] <= f['vsyncNs'] <= s['endNs'] for s in good)]
        valid = [f for f in selected if f['vsyncNs'] > 0 and f['totalNs'] > 0 and f['deadlineNs'] > 0]
        result['axes'][axis] = {
            'inputs': len(inputs), 'validInputs': len(good),
            'dispatchToFocusDrawMs': distribution([(s['focusDrawNs'] - s['dispatchNs']) / 1e6 for s in good]),
            'validFrames': len(valid), 'invalidFrames': len(selected) - len(valid),
            'totalMs': distribution([f['totalNs'] / 1e6 for f in valid]),
            'deadlineMs': distribution([f['deadlineNs'] / 1e6 for f in valid]),
            'overDeadline': sum(f['totalNs'] > f['deadlineNs'] for f in valid),
            'droppedCallbacks': sum(max(0, f['droppedCallbacks']) for f in selected),
        }
    return result

def main():
    p = argparse.ArgumentParser()
    p.add_argument('directory', type=Path)
    a = p.parse_args()
    manifest = json.loads((a.directory / 'manifest.json').read_text())
    if not manifest['complete']:
        raise SystemExit('Incomplete batch; review raw evidence before comparing')
    runs = []
    for run in manifest['successfulPerformanceRuns']:
        path = a.directory / (run + '.json')
        data = json.loads(path.read_text())
        if any(data[key] != manifest[key] for key in ('sourceSha', 'apkSha256', 'testApkSha256')):
            raise SystemExit('Identity mismatch: ' + run)
        if data['runId'] != run or data['requested'] != data['actualDrawnTier']:
            raise SystemExit('Run or tier mismatch: ' + run)
        runs.append(summarize(path))
    print(json.dumps(runs, ensure_ascii=False, indent=2))

if __name__ == '__main__':
    main()
