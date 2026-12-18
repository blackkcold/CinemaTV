# CinemaTV 开发与测试

## 构建环境

CI 使用 JDK 17、Gradle 8.13、Android SDK 36、Build Tools 36.0.0；本机另验证过 JDK 21 可用，发布/CI 以 JDK 17 为准。TV BFF 测试使用 Node 22.12+。普通构建无需 FFmpeg，测试媒体已随源码提供。通过 `ANDROID_HOME` 或未入库的 `local.properties` 指向本机 Android SDK。

```bash
bash scripts/generate-test-media.sh
gradle --no-daemon :app:testDebugUnitTest :backdrop:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug
npm --prefix backend/tv-bff test
```

调试 APK 输出到 `app/build/outputs/apk/debug/app-debug.apk`。模块、构建变体与本地构建默认值见 [本地构建默认值](LOCAL_BUILD_DEFAULTS.md)。

## 代码边界

- `app/src/main/java/dev/cinematv/ui/tv/`：原生 TV 页面、组件、焦点、动效、设计与玻璃场景；`TvRootApp` 是唯一 TV 路由所有者。
- `ui/mobile/`：手机触控界面与独立触控播放器。
- `data/`：LibreTV 协议、片源身份、本地片库与持久化；provider JSON 解析留在该层。
- `playback/` 与 `ui/TvPlayerPage.kt`：Media3 会话、缓存、进度恢复与播放器生命周期。
- `backend/tv-bff/`：可选元数据与授权目录服务。

整体架构见 [架构](ARCHITECTURE.md)。

## 测试与设备 QA

- JVM 单元与协议测试：`:app:testDebugUnitTest`、`:backdrop:testDebugUnitTest`。
- 文档与脚本契约：`python3 -m unittest discover -s scripts/tests`；脚本改动与文档-only 分类见 `scripts/docs-only-change.py`。
- 设备矩阵与原生 TV 测试：`scripts/qa-device-matrix.py`、`.github/workflows/tv-smoke.yml`。只有 `tvNative` lane 使用 Android TV 系统镜像；宽屏手机镜像只证明几何与渲染，不是电视设备。
- 原生性能：`scripts/native-tv-perf/` 与 `FrameTimingRecorder`；模拟器 E-gate 仅为协议/相对证据，不代表实体电视帧率认证，T-gate 为可选的维护者真机手测。详见 [测试计划](TEST_PLAN.md)。
- 发布前的验收边界、签名、版本码与证据要求见 [验收范围](RELEASE_CHECKLIST.md) 与 [受保护分支](PROTECTED_BRANCHES.md)。

## 提交问题

欢迎提交可复现的问题或改进建议。反馈时请附上版本、设备型号、Android 版本与操作步骤，并移除密码、令牌、私有地址和播放链接。
