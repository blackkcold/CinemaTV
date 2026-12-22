# TV 详情页试点验证

本工具使用真实 `TvRootApp`、生产详情页和生产玻璃。测试专用 Activity、内存片库、回环 HTTP 合成数据及 androidTest 图片不进入正式包。仅在显式传入完整 SHA 时运行。测试覆盖 12/36 集、续播和收藏、换源与更多弹窗、空数据、加载、错误、选第 2 集进入播放器后返回及列表滚动。

## 准备

使用独立干净工作目录检出指定版本，并加入同一份 androidTest 测试及资源。源 SHA 记录生产代码提交，测试 APK 另记 SHA-256。使用 JDK 17、Android SDK 和 Gradle 8.13 构建 `:app:assembleDebug :app:assembleDebugAndroidTest`。离线构建需要预先准备项目锁定的 Noto 字体缓存及 Gradle 依赖。

使用全新隔离的 Google TV API 34 AVD，1920×1080、320 dpi，启动参数包含 `-gpu host`。本脚本只接受名为 `detail-pilot-tv` 的模拟器，并检查硬件 GLES。使用独立 adb server 和独立端口，避免触及其他设备。先确认 AVD 名称、端口与本机实际一致。

## 执行

```sh
python3 scripts/detail-pilot/run.py \
  --adb "$ANDROID_HOME/platform-tools/adb" --server-port 5047 --serial emulator-5588 \
  --source-sha "$SOURCE_SHA" --app-apk "$APP_APK" --test-apk "$TEST_APK" \
  --out "$NEW_OUTPUT_DIRECTORY" --cycles 2 --repeats 3
python3 scripts/detail-pilot/analyze.py "$NEW_OUTPUT_DIRECTORY" > "$SUMMARY_FILE"
```

输出目录必须不存在。脚本为每批生成唯一标识，保存设备信息、包哈希、日志、截图、原始采样和成功运行清单。先用 `--functional-only` 验证截图与导航。正式性能采样时暂停编译和其他模拟器负载。相同设备、画面、动效设置及测试代码下分别运行 FULL 和 BLUR。FULL 显式请求 ENHANCED，BLUR 请求 BACKDROP；测试检查 DETAIL 范围实际绘制、背景源存在及无降档。失败的批次不会生成可比较的完整汇总。

## 指标边界

焦点延迟从窗口收到方向键到窗口绘制回调中观察到目标焦点语义，属于应用侧指标，未测显示器呈现。帧数据来自 Window FrameMetrics，按输入窗口的 vsync 时间筛选，分别统计横移、纵向滚动和入口。纵向从第一行逐行移动至最后一行再返回，横向在首行往返。有效帧须具备正数总耗时、deadline 和时间戳。记录丢失回调，按实际 deadline 计算超时，不能据此推断 FPS。多轮原始数据与设备条件须一同审阅。

截图使用 UiAutomation，来自测试设备实际画面。模拟器结果仅用于协议与相对比较，不能替代物理 TV 验收。
