# 界面截图来源

本目录展示界面模拟器捕获，详情与选集为开发版试点预览；旧 `v0.7.0-preview` 截图已归档到 [archive/v0.7.0-preview](archive/v0.7.0-preview/)。

- 首页、发现、设置与手机截图来自 Dev CI 捕获（run `49297029293` / `49465993926`）；对应电视基线随后集成进 Stable 0.12.0，并非从当前 `main` 重新捕获。详情图来自开发版试点 run `51030951365`，不代表 Stable 画面。
- 四张电视图为 1920×1080 模拟器捕获，与 [golden manifest](../../design/ui/goldens/tv1080/manifest.json) 中对应 screen 的原始捕获字节一致；手机图为同批次 CI `phone` lane 的 1080×1731 竖屏播放器。
- 全部画面使用虚构片名、原创矢量背景与合成媒体；`Synthetic` 是测试评分标识，不代表应用内置影视资源。
- 图片保留原始字节，没有补画、替换文字或后期移除界面元素。

| 图片 | 页面 | 来源运行 | 产物 | 原始尺寸 |
|---|---|---|---|---:|
| [tv-home.png](tv-home.png) | 电视首页 | [49297029293](https://github.com/blackkcold/CinemaTV/actions/runs/49297029293) | [16757502115](https://github.com/blackkcold/CinemaTV/actions/runs/49297029293/artifacts) | 1920×1080 |
| [tv-detail.png](tv-detail.png) | 详情与选集 | [51030951365](https://github.com/blackkcold/CinemaTV/actions/runs/51030951365) | [17537032076](https://github.com/blackkcold/CinemaTV/actions/runs/51030951365/artifacts) | 1920×1080 |
| [tv-discovery.png](tv-discovery.png) | 发现 | [49297029293](https://github.com/blackkcold/CinemaTV/actions/runs/49297029293) | [16757502115](https://github.com/blackkcold/CinemaTV/actions/runs/49297029293/artifacts) | 1920×1080 |
| [tv-settings.png](tv-settings.png) | 设置 | [49465993926](https://github.com/blackkcold/CinemaTV/actions/runs/49465993926) | [16847240069](https://github.com/blackkcold/CinemaTV/actions/runs/49465993926/artifacts) | 1920×1080 |
| [phone-player.png](phone-player.png) | 手机播放器 | [49465993926](https://github.com/blackkcold/CinemaTV/actions/runs/49465993926) | [16845846259](https://github.com/blackkcold/CinemaTV/actions/runs/49465993926/artifacts) | 1080×1731 |

[manifest.json](manifest.json) 保存逐图源提交、Git tree、workflow run、artifact、原始文件字节数与 SHA-256。当前画廊是 UI 预览与回归基线，不是 APK 附件或发布验收证据；模拟器截图也不代表实体电视性能认证。

历史归档见 [archive/v0.7.0-preview](archive/v0.7.0-preview/)，只用于保留旧版本的原始归属。
