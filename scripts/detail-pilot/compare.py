#!/usr/bin/env python3
"""Compare complete, identity-checked batches using the same input protocol."""
import argparse
import json
import sys
from pathlib import Path
sys.dont_write_bytecode = True
from analyze import distribution

def read_batch(path):
    manifest = json.loads((path / 'manifest.json').read_text())
    if not manifest['complete'] or not manifest['successfulPerformanceRuns']:
        raise SystemExit('Incomplete or empty performance batch: ' + str(path))
    device = json.loads((path / 'device.json').read_text())
    groups = {}
    for name in manifest['successfulPerformanceRuns']:
        d = json.loads((path / (name + '.json')).read_text())
        if any(d[k] != manifest[k] for k in ('sourceSha', 'apkSha256', 'testApkSha256')):
            raise SystemExit('Identity mismatch: ' + name)
        if d['runId'] != name or d['requested'] != d['actualDrawnTier'] or d['policyFailed']:
            raise SystemExit('Tier mismatch: ' + name)
        counts = d['detailDrawCounts']
        tier = d['requested']
        if counts['basic'] or counts['sourcePresent'] <= 0 or (
            tier == 'FULL' and (counts['full'] <= 0 or counts['blur']) or
            tier == 'BLUR' and (counts['blur'] <= 0 or counts['full'])):
            raise SystemExit('Invalid DETAIL draw evidence: ' + name)
        if any(p != tier + ':false:true' for p in d['policyHistory']):
            raise SystemExit('Policy changed during measurement: ' + name)
        for axis in ('entry', 'horizontal', 'vertical'):
            g = groups.setdefault((tier, d['episodes'], d['cycles'], axis),
                                  dict(runs=0, inputs=[], total=[], deadlines=[], dropped=0, invalid=0))
            g['runs'] += 1
            inputs = [s for s in d['inputs'] if s['axis'] == axis]
            for s in inputs:
                if not s['handled'] or not 0 < s['dispatchNs'] <= s['focusDrawNs'] <= s['endNs']:
                    raise SystemExit('Invalid input: ' + name)
                g['inputs'].append((s['focusDrawNs'] - s['dispatchNs']) / 1e6)
            for f in d['frames']:
                if not any(s['dispatchNs'] <= f['vsyncNs'] <= s['endNs'] for s in inputs):
                    continue
                g['dropped'] += max(0, f['droppedCallbacks'])
                if f['vsyncNs'] <= 0 or f['totalNs'] <= 0 or f['deadlineNs'] <= 0:
                    g['invalid'] += 1
                    continue
                g['total'].append(f['totalNs'] / 1e6)
                g['deadlines'].append(f['deadlineNs'] / 1e6)
    return manifest, device, groups

def metrics(g):
    if not g['inputs'] or not g['total']:
        raise SystemExit('No valid samples')
    over = sum(t > d for t, d in zip(g['total'], g['deadlines']))
    return dict(runs=g['runs'], focusDrawMs=distribution(g['inputs']), totalMs=distribution(g['total']),
                deadlineMs=distribution(g['deadlines']), overDeadline=over,
                overDeadlineRate=round(over / len(g['total']), 4),
                droppedCallbacks=g['dropped'], invalidFrames=g['invalid'])

def main():
    p = argparse.ArgumentParser()
    p.add_argument('baseline', type=Path)
    p.add_argument('candidate', type=Path)
    a = p.parse_args()
    bm, bd, bg = read_batch(a.baseline)
    cm, cd, cg = read_batch(a.candidate)
    for key in ('avd', 'device', 'sdk', 'abi', 'renderer', 'size', 'density'):
        if bd[key] != cd[key]:
            raise SystemExit('Device mismatch: ' + key)
    if bg.keys() != cg.keys():
        raise SystemExit('Protocol groups differ')
    rows = []
    for key in sorted(bg):
        b, c = metrics(bg[key]), metrics(cg[key])
        if b['runs'] != c['runs'] or b['focusDrawMs']['n'] != c['focusDrawMs']['n']:
            raise SystemExit('Input protocol differs: ' + str(key))
        rows.append(dict(tier=key[0], episodes=key[1], cycles=key[2], axis=key[3], baseline=b, candidate=c))
    print(json.dumps(dict(baseline=bm, candidate=cm, groups=rows), ensure_ascii=False, indent=2))

if __name__ == '__main__':
    main()
