#!/usr/bin/env python3
"""Create a local review index linking original, unmodified native screenshots."""
import argparse
import html
import json
import os
from pathlib import Path

p = argparse.ArgumentParser()
p.add_argument("output", type=Path)
p.add_argument("--baseline", type=Path, nargs="+", required=True, help="Explicit baseline run directories")
p.add_argument("--candidate", type=Path, nargs="+", required=True, help="Explicit candidate run directories")
a = p.parse_args()
pairs = {}
for side, directory in [(side, path) for side, paths in
        (("baseline", a.baseline), ("candidate", a.candidate)) for path in paths]:
    manifest = directory / "manifest.json"
    m = json.loads(manifest.read_text())
    for run in m["runs"]:
        rid, opts = run["runId"], run["options"]
        scenario = opts.get("scenario", run["test"].split("#")[-1])
        quality = opts.get("quality", "AUTO")
        for image in sorted(manifest.parent.glob(rid + "-*.png")):
            stage = image.name[len(rid) + 1:-4]
            key = (scenario, quality, stage)
            entry = pairs.setdefault(key, {})
            if side in entry:
                raise SystemExit("Duplicate screenshot key: " + str((key, side)))
            entry[side] = (image, run["passed"], m["sourceSha"])
def esc(s):
    return html.escape(str(s), quote=True)
def href(path):
    return esc(os.path.relpath(path, a.output.parent))
labels = {"film": "单片播放", "short": "短剧单步与返回", "resume-favorite": "续播与收藏",
          "loading-retry": "加载与失败恢复", "empty": "无播放地址", "detail-dialogs": "详情弹窗",
          "reduced-motion": "减动", "long-title": "长标题", "first-screens": "首屏布局",
          "groups": "分组与跨组", "tail-boundary": "尾组边界", "last": "跳末集与播放返回",
          "current": "跳当前集", "watched": "观看状态",
          "discoveryPagingPreservesCoverflowAndRemoteReturn": "发现分页",
          "cleanupCancelBackConfirmAndStatusRemoval": "历史清理与状态",
          "explicitEvidenceCancelBackSpecialsUnknownUnlinkUndo": "手动关联",
          "showsLiveSnapshotAndReturnsDpadFocus": "推荐说明与许可证",
          "libraryReviewPreservesUnmatchedCheckpoint": "观看记录回顾",
          "searchFiltersPreserveQueryAndClearOnlyFilters": "搜索筛选",
          "remoteTogglesLoggingAndReturnsFocusToTheEntry": "诊断面板",
          "clearingLogsDefaultsFocusToCancelAndKeepsTheLogs": "诊断安全取消"}
parts = ['''<!doctype html><html lang="zh-CN"><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>TV 原生截图审阅</title><style>
*{box-sizing:border-box}body{margin:0;background:#111820;color:#e6edf4;font:16px system-ui,sans-serif}
main{max-width:1800px;margin:auto;padding:24px}h1{margin:0 0 8px}p,small{color:#aab8c7}
section{margin:24px 0;padding:16px;background:#1c2732;border:1px solid #344454;border-radius:14px}
.grid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:16px}img{display:block;width:100%;border-radius:8px}
figure{margin:0}figcaption{margin:8px 0;color:#b9c8d7}a{color:#87cfff}code{overflow-wrap:anywhere}
@media(max-width:800px){.grid{grid-template-columns:1fr}}
</style><main><h1>TV 原生截图审阅</h1><p>隔离 API 34 Google TV 模拟器的原始屏幕截图。点击图片打开原尺寸。模拟器结果不代表实体电视认证。失败测试的截图仅供排查。</p>''']
for key, sides in sorted(pairs.items()):
    title = " · ".join([labels.get(key[0], key[0]), key[1], key[2]])
    parts.append("<section><h2>" + esc(title) + '</h2><div class="grid">')
    for side in ("baseline", "candidate"):
        if side not in sides:
            parts.append("<figure><figcaption>" + esc(side) + " · 无对应截图</figcaption></figure>")
            continue
        image, passed, sha = sides[side]
        parts.append('<figure><figcaption>' + esc(side) + (" · 通过" if passed else " · 未通过") +
                     ' · <code>' + esc(sha[:12]) + '</code></figcaption><a href="' + href(image) +
                     '"><img loading="lazy" src="' + href(image) + '" alt="' + esc(key[2]) + '"></a></figure>')
    parts.append("</div></section>")
parts.append("</main></html>")
a.output.write_text("\n".join(parts))
