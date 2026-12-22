# 原生 UI 模块接入

| 模块 | 用途 | 项目依赖 |
| --- | --- | --- |
| `:ui-core` | 品牌调色、动作参数、连续角形状 | 无 |
| `:ui-tv` | D-pad 动作、焦点、选择状态与材质槽位 | ui-core |
| `:ui-mobile` | Material 3 移动动作，默认使用普通表面 | ui-core |
| `:ui-render-backdrop` | 完整光学绘制与导航镜片 | ui-core、backdrop |

在宿主中通过 `KitTheme(palette, motion)` 设置品牌。TV 使用
`TvGlassAction`，提供材质和内容槽；移动端使用 `MobileGlassButton`，
可以省略材质槽。两者均可传入减动设置。业务状态与焦点恢复由宿主管理。

需要光学时，宿主只记录自身静态场景，并在同一个 Compose owner 内提供
`Backdrop`。由宿主决定质量和失败回退，禁止采样视频、对话框与消费者。
CinemaTV 的 `ProductionGlassProvider` 和 `cinemaGlassMaterial` 保留此策略。
详情选集使用一个组底，列表继续负责虚拟化与焦点恢复。

运行 `./gradlew :ui-core:testDebugUnitTest :ui-mobile:assembleDebug
:ui-tv:assembleDebug :ui-render-backdrop:assembleDebug`，并运行
`python3 -m unittest discover -s scripts/tests` 检查模块边界。
