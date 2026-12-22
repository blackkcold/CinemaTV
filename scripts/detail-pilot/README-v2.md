# TV 详情与弹窗验证

本套测试使用真实 TvRootApp、生产光学和遥控输入。数据、图片与视频来自测试 APK 或回环服务。仅在独立 API 34 Google TV AVD 上运行。脚本固定检查 AVD 名称、专用 adb server 5047 和端口 5588。不要将它用于个人设备。

## 构建与运行

在指定生产 SHA 的独立副本中叠加本次 androidTest 与 scripts/detail-pilot 测试文件，分别构建 :app:assembleDebug 和 :app:assembleDebugAndroidTest。保存两个 APK 及其 SHA-256。两版本使用相同的测试源码。启动专用 AVD 时使用 `-gpu host`，检查 SurfaceFlinger 的 GLES 字符串。示例命令中的路径和 SHA 均需替换。

```sh
python3 scripts/detail-pilot/run-v2.py --adb /path/to/adb \
  --source-sha FULL_40_HEX_SHA --app-apk /path/to/app-debug.apk \
  --test-apk /path/to/app-debug-androidTest.apk --renderer 'actual GLES string' \
  --navigation grouped --suite detail --out /path/to/new-detail-directory
```

其他套件为 `dialogs`、`tasks`、`legacy12`、`legacy36`。旧版使用 `--navigation v1`。输出目录必须不存在。脚本保留每次 instrumentation 日志、原始 PNG 和 JSON。失败或跳过不会计入性能汇总。运行 `python3 scripts/detail-pilot/analyze-v2.py /path/to/tasks-directory` 汇总等价的末集任务。使用 `compare-v2.py BASELINE CANDIDATE` 对照末集任务，使用 `compare-legacy12-v2.py BASELINE CANDIDATE` 对照同输入的短剧任务。旧性能测试的 36 集用例会根据分组标签识别 4 列或 8 列，结果中记录实际列数。

12 集正式复验可在两版命令都显式加 `--allow-no-new-material-draw`。默认仍执行严格的窗口内重绘断言。显式协议先证明同一详情页已绘制目标材质且有背景源，再检查稳定策略、正常动效、每次输入对应的焦点绘制和有效帧。窗口内出现材质绘制时仍按严格档位校验。零次只记录为「未观测到新材质绘制」，不能据此认定缓存命中或产生了新的光学绘制。对照工具分别列出各档零次轮数。旧失败批次须保留，不能混入正式汇总。

## 验证范围

- 单片播放、短剧单步与返回、续播收藏、加载取消与失败恢复、无数据、详情换源和更多及片库状态、减动各自按断言验证。
- 分组导航覆盖聚焦即切换、确认不播放、跨组纵移、尾组不满行、跳当前和末集、一次确认播放及返回同组同集。首屏 24/36/101 集图仅用于视觉检查，不作为不同任务计数。
- `shapes` 记录同一 101 集详情的主播放、换源、首集、首组与末组焦点，并分别截取主播放、换源和首集按下中画面。按下截图后先移走焦点，再发送取消释放事件，避免触发操作。
- 弹窗测试复用项目已有原生测试，覆盖观看记录回顾、历史清理确认、发现分页、搜索筛选、手动关联、推荐说明和许可证。部分已有测试通过 RequestFocus 定位控件，不能视为全程纯遥控遍历。
- 诊断面板与清理确认只在隔离空白 AVD 上使用合成日志。仅保存面板和取消首焦截图。页面入口另有不调用 RequestFocus 的方向键轨迹。
- FULL/BLUR 属于相同任务的材质条件。弹窗保持 Basic 契约。测试图片与合成数据不代表线上数据。
- 截图通过 Android shell 的 `screencap -p` 保存原始屏幕 PNG。无窗口模拟器上的 UiAutomation 截图接口可能返回空值。

## 指标边界

末集任务统计从窗口接收按键到匹配焦点语义的 onDraw，包含分开的横向、纵向与跳转样本。FrameMetrics 仅使用测量窗中有效的总耗时和 deadline，超时率以有效帧为分母，记录丢失回调。每轮按键后等待两次 Choreographer 回调。截图等待仅用于功能测试。任务步数差异属于导航设计，不能直接解释为同输入帧性能提升。设备是模拟器，结果不能证明实体电视帧率。源 SHA 表示生产代码版本，测试覆盖层以测试 APK hash 标识。
