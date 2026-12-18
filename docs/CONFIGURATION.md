# CinemaTV 配置说明

本文汇总客户端连接、片源、直播、可选元数据与本机数据边界。完整安装步骤见 [安装指南](INSTALL.md)。

## 连接 LibreTV

1. 打开「设置 → 连接服务」。
2. 填写自建 LibreTV 地址；公网访问建议使用 HTTPS。
3. 如服务需要密码，完成登录；会话 Cookie 与令牌保存在进程内存，应用重启后可能需要重新认证。

客户端不内置服务器凭据、公共片源或媒体内容。连接后优先使用服务端已配置的来源。

## 片源与直播

- **点播来源**：使用服务端已配置的片源，或在「片源与直播」添加自己有权访问的 Apple CMS JSON API。
- **直播**：使用 M3U 订阅并支持频道分组；可另行配置 XMLTV 节目单，显示当前、接续与后续节目。
- 只有可访问的订阅与媒体流才可播放；客户端不绕过来源授权或网络限制。
- 上游 LibreTV 协议与匹配规则见 [LibreTV 协议](LIBRETV_PROTOCOL.md)。

## 可选目录与元数据

`backend/tv-bff` 是独立部署的可选 BFF，不代理任意 URL；旧版 LibreTV 代理路由（`/v1/home`、`/v1/search`、`/v1/title/:id`、`/v1/live/channels`）默认关闭并返回 404，只有运营者显式设置 `BFF_LEGACY_ROUTES_ENABLED=true` 才启用兼容路由。当前客户端使用元数据与目录端点，不依赖这些旧路由。

```bash
export LIBRETV_URL=https://your-libretv.example
export LIBRETV_PASSWORD=your-server-password
export BFF_ACCESS_TOKEN=$(openssl rand -hex 24)
# 默认只监听本机回环地址；如需可信局域网访问，显式设置 BFF_HOST=0.0.0.0
export BFF_HOST=127.0.0.1
node server.mjs
```

- 在 BFF 环境设置 `TMDB_READ_ACCESS_TOKEN`，再在客户端「连接服务」填写 BFF 地址与访问令牌。访问令牌至少 16 字符；只放置在可信网络或带身份认证的反向代理后，不要写进公开分发的 APK。Android 客户端自动允许 HTTPS 与本机回环 HTTP；其他明文 HTTP origin 需要一次显式确认后才会发送令牌（优先使用 HTTPS）。`BFF_HOST` 默认 `127.0.0.1`；容器镜像为了端口映射会设置 `BFF_HOST=0.0.0.0`，此时必须只发布到可信网络或带认证的反向代理。
- 元数据匹配按片名、年份与类型保守进行；歧义结果会被拒绝。只有片名、年份与类型会发送给 TMDB，播放链接不会发送给 TMDB。
- 授权目录（`LICENSED_CATALOG_ENABLED=true`）与可选直接豆瓣 Top250 采集（`DOUBAN_ACQUISITION_ENABLED=true` 且需权利声明）都默认关闭；需运营者确认元数据、评分、榜单、图片与署名的使用权后，按 BFF 文档配置。客户端不会把 TMDB 或 LibreTV 评分改标为豆瓣评分。
- 配置契约、环境变量与测试见 [TV BFF 文档](../backend/tv-bff/README.md)。

## 本机数据、隐私与推荐

- 片库、设置、播放链接与推荐偏好保存在本机；不进入 Android 云备份或设备迁移，也不上传偏好或推荐历史。
- 当前没有跨设备同步、扫码配对、导出恢复或额外播放内核；卸载应用会删除本地数据。
- 本地推荐只在本机计算，使用 RankSys 余弦相似度与 MMR 并加入 CinemaTV 数值保护；排序必须展示实际依据，推荐分数不是作品评分或喜欢概率。详见 [本地推荐实现](RANKSYS_INTEGRATION.md)。
- 本地片库、迁移、搜索与隐私边界见 [本地片库与隐私](LOCAL_LIBRARY.md)。
- 豆瓣公开页面通道与授权边界见 [豆瓣公开访问（无账号通道）](DOUBAN_PUBLIC_ACCESS.md) 与 [豆瓣获取范围与启用门禁](DOUBAN_ACQUISITION.md)。

## 更新通道

自动更新与手动下载版本由 Stable / Dev 通道分别发布，安装前以对应 Release 的说明为准。通道切换、版本码与签名边界见 [更新通道](UPDATE_CHANNELS.md)。
