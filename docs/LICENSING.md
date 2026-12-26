# CinemaTV 许可与第三方

## 项目代码

CinemaTV 原创代码与测试画面采用 [MITNC-1.0](../LICENSE)（`LicenseRef-MITNC-1.0`，源码可用，非 OSI 认可的开源许可）。历史版本保留原有许可，第三方代码、组件、资产、字体及各自的独立许可不受本项目许可变化影响。原创品牌素材位于 [design/branding](../design/branding/)，其使用说明见该目录的 README。

CinemaTV 不复制 DpadTV、FongMi 或 LibreTV 的实现代码，也不内置公共片源、服务器凭据或第三方商业影视海报。

## 上游服务与依赖

- [LibreTV](https://github.com/LibreSpark/LibreTV)：连接的上游服务；本项目与 LibreTV 无隶属关系。
- [AndroidX Media3](https://github.com/androidx/media)、Jetpack Compose：播放与原生界面，采用 Apache-2.0。
- **RankSys 0.4.3**：MPL-2.0；**fastutil 7.0.6** 与 **jOOL 0.9.10**：Apache-2.0（保留 fastutil 附加声明）。APK 内提供完整许可与匹配版本的 RankSys 源码包，详见 [本地推荐集成](RANKSYS_INTEGRATION.md)。
- **AndroidLiquidGlass / Backdrop**：主分支复用部分采用 Apache-2.0，保留 [许可证](../backdrop/LICENSE) 与 [上游及修改声明](../backdrop/NOTICE.md)，不归入 CinemaTV 原创 MITNC-1.0 代码。
- **Noto Sans / Noto Sans CJK**：SIL Open Font License 1.1；离线打包与字形说明见 [字体实现与许可](NOTO_TYPOGRAPHY.md)。
- **TMDB**：可选元数据来源；官方品牌素材与使用说明见 [第三方资产](THIRD_PARTY_ASSETS.md)。

This product uses the TMDB API but is not endorsed or certified by TMDB.

## 使用边界

应用不附带公共片源、账号、豆瓣目录数据或商业影视海报。题名、评分、图片与目录来源的授权责任由部署者与服务运营者承担；相关边界见 [豆瓣获取范围与启用门禁](DOUBAN_ACQUISITION.md) 与 [第三方推荐组件](RANKSYS_INTEGRATION.md)。
