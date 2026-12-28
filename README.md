<div align="center">

<img src="app/src/main/res/drawable-nodpi/ic_launcher_legacy.png" width="112" alt="CinemaTV A1 标志">

# CinemaTV

**连接自建 LibreTV 的原生 Android TV / Google TV 影视客户端**

电视端遥控器 / D-pad · Android 手机触屏 · 原生 Compose / Media3 播放

Native LibreTV client for Android TV, Google TV and Android phones; browse, search and play through your own authorized sources.

[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)](docs/INSTALL.md)
[![Stable](https://img.shields.io/github/v/release/blackkcold/CinemaTV?label=stable)](https://github.com/blackkcold/CinemaTV/releases)
[![License: MITNC-1.0](https://img.shields.io/badge/project%20license-MITNC--1.0-blue.svg)](docs/LICENSING.md)

[下载 Stable APK / Download](https://github.com/blackkcold/CinemaTV/releases/latest) · [安装 / Install](#安装) · [配置](#配置) · [更多文档](#更多文档)

</div>

CinemaTV 连接你自建的 [LibreTV](https://github.com/LibreSpark/LibreTV)，把浏览、搜索、选集、播放和本地片库放在同一个应用里。电视与手机使用各自的原生 Compose 界面，Media3 负责播放。

应用不附带公共片源、账号或影视内容。使用前需要配置自己的服务和有权访问的内容来源。本项目与 LibreTV、DpadTV 及所列第三方服务均无隶属关系。

## 使用场景 / Use cases

- **客厅电视：** 在 Android TV / Google TV 用方向键、OK 和返回键搜索自建 LibreTV 媒体，查看详情、选集和续播，无需在电视上操作网页界面。
- **手机触屏：** 同一 APK 在 Android 手机上提供独立触控界面，使用自己的媒体目录；本地片库和观看进度不跨设备同步。
- **自有订阅与片库：** 只添加有权访问的 Apple CMS JSON API 或 M3U 订阅，XMLTV 节目单可选，本地推荐基于设备上的偏好与进度。

For a self-hosted LibreTV setup, install the same APK on Android TV or a phone (Android 8.0+), connect your server and use your authorized sources. Native Media3 playback supports source/episode selection and resume; M3U live TV and optional XMLTV are for subscriptions you have rights to use. CinemaTV ships no public streams, media, service account or hosted video library.

[Download the latest stable APK](https://github.com/blackkcold/CinemaTV/releases/latest) · [Setup and upgrade guide](docs/INSTALL.md) · [Configuration](docs/CONFIGURATION.md)

## 界面

<table>
<tr>
<td width="50%"><img src="docs/images/tv-home.png" alt="CinemaTV 电视首页：全屏场景、悬浮导航与内容轨道"><br><sub>电视首页</sub></td>
<td width="50%"><img src="docs/images/tv-detail.png" alt="CinemaTV 电视详情开发版预览：作品信息、操作、来源与分集"><br><sub>详情与选集 · 开发版预览</sub></td>
</tr>
<tr>
<td><img src="docs/images/tv-discovery.png" alt="CinemaTV 发现页：居中探索视廊与当前选中作品"><br><sub>发现</sub></td>
<td><img src="docs/images/tv-settings.png" alt="CinemaTV 设置：连接服务、片源、播放与画面选项"><br><sub>设置</sub></td>
</tr>
</table>

<p align="center">
<img src="docs/images/phone-player.png" width="250" alt="CinemaTV 手机播放器：竖屏播放、进度和选集入口"><br>
<sub>手机播放器</sub>
</p>

以上截图来自 Dev CI 模拟器捕获与视觉回归基线。详情与选集为开发版试点预览，其余电视图对应已集成进 Stable 的基线，使用虚构片名、原创背景与合成媒体，不代表应用内置影视资源；来源与哈希见[截图说明](docs/images/README.md)。

## 功能

- **浏览与搜索**：全屏首页、电影 / 剧集 / 发现、横向内容轨道与分类筛选；渐进搜索支持别名、演员、类型与年份。
- **片库与续播**：收藏、想看、在看、看过、弃剧与逐集进度保存在本机；按作品、季与来源管理，支持手动关联、冲突检查与撤销。
- **播放与直播**：Media3 播放、选集、来源切换、播放预检与换源策略、倍速、可用音轨 / 字幕、后台暂停与逐集续播；直播支持 M3U 订阅、频道分组及 XMLTV 当前、接续与后续节目单。
- **本地推荐**：基于本机偏好与观看进度为目录候选排序；使用 RankSys 余弦相似度与 MMR 并加入数值保护，推荐看板展示实际排序依据，不使用推荐网络服务。
- **双端适配**：电视遥控器与手机触控分别设计，支持焦点恢复、分层玻璃材质与降级、减少动态效果及离线 Noto 字体。

## 安装

最低要求 **Android 8.0 / API 26**。同一 APK 支持 Android TV / Google TV 与 Android 手机，包名 `dev.cinematv`。

1. 从 [最新 Stable Release](https://github.com/blackkcold/CinemaTV/releases/latest) 下载正式 APK；Dev 测试版本见 [全部发布](https://github.com/blackkcold/CinemaTV/releases)。
2. 打开「设置 → 连接服务」，填写自建 LibreTV 地址并按需登录。
3. 在「片源与直播」使用服务端已配置的来源，或添加自己有权访问的 Apple CMS JSON API / M3U 订阅。

如遇签名冲突，不要直接卸载旧版本：卸载会清除本机设置、片库和观看进度。完整步骤、升级边界与设备范围见[安装指南](docs/INSTALL.md)。

## 配置

- **LibreTV**：自建服务地址（公网建议 HTTPS）与账号；连接后可使用服务端已配置的片源。
- **片源与直播**：添加自己有权访问的 Apple CMS JSON API；直播使用 M3U 订阅，XMLTV 节目单可选。
- **可选元数据与目录**：可部署 [TV BFF](backend/tv-bff/README.md) 接入授权目录，并按需配置 TMDB 元数据匹配；播放链接不会发送给 TMDB。
- **本机数据**：片库、设置、播放链接与推荐偏好保存在本机，不进入系统云备份或设备迁移；卸载会删除本地数据，目前没有跨设备同步或导出恢复。

更多配置、授权边界与隐私说明见[配置说明](docs/CONFIGURATION.md)、[本地片库与隐私](docs/LOCAL_LIBRARY.md)。

## 更多文档

- 安装与维护：[安装指南](docs/INSTALL.md) · [更新通道](docs/UPDATE_CHANNELS.md) · [发布记录](https://github.com/blackkcold/CinemaTV/releases)
- 配置与数据：[配置说明](docs/CONFIGURATION.md) · [TV BFF](backend/tv-bff/README.md) · [本地片库与隐私](docs/LOCAL_LIBRARY.md) · [本地推荐](docs/RANKSYS_INTEGRATION.md)
- 实现与视觉：[架构](docs/ARCHITECTURE.md) · [电视玻璃](docs/GLASS_PRODUCTION.md) · [动效](docs/MOTION_PRODUCTION.md) · [字体](docs/NOTO_TYPOGRAPHY.md)
- 开发与验收：[开发](docs/DEVELOPMENT.md) · [测试计划](docs/TEST_PLAN.md) · [验收边界](docs/RELEASE_CHECKLIST.md) · [受保护分支](docs/PROTECTED_BRANCHES.md)
- 来源与合规：[豆瓣公开访问](docs/DOUBAN_PUBLIC_ACCESS.md) · [豆瓣获取边界](docs/DOUBAN_ACQUISITION.md) · [许可与第三方](docs/LICENSING.md) · [第三方资产](docs/THIRD_PARTY_ASSETS.md)
- 截图：[截图说明](docs/images/README.md)

本仓库原创项目内容采用 [MITNC-1.0](LICENSE)（`LicenseRef-MITNC-1.0`），属于源码可用（source-available），并非 OSI 认可的开源许可。历史版本保留其原有许可；第三方组件和独立授权材料继续适用其原许可。 第三方组件与字体许可见[许可与第三方](docs/LICENSING.md)。
