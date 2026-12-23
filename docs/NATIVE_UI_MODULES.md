# 原生 UI 模块接入

| 模块 | 用途 | 项目依赖 |
| --- | --- | --- |
| `:ui-core` | 品牌调色、动作参数、连续角形状 | 无 |
| `:ui-tv` | D-pad 动作和轻量选项格 | ui-core |
| `:ui-mobile` | Material 3 移动按钮 | ui-core |
| `:ui-render-backdrop` | 光学材质与导航镜片 | ui-core、backdrop |

在根项目注册所需模块，在应用的 `dependencies` 中用
`implementation(project(":ui-core"))` 和对应 UI 模块引入。跨仓库使用时先将这些
Android library 作为项目依赖引入；这里尚未配置 Maven 发布。沿用项目的
Compose BOM、JDK 17、API 26 下限。通过 `KitTheme` 覆盖品牌颜色与动作参数。

## 手机：独立按钮

只引入 ui-core、ui-mobile。省略材质槽时使用普通表面，Material 3 负责点击、
无障碍语义和触摸反馈。以下按钮不需要光学模块：

```kotlin
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import dev.nativekit.core.KitTheme
import dev.nativekit.mobile.MobileGlassButton

@Composable
fun SaveSettings(onSave: () -> Unit, reducedMotion: Boolean) {
    KitTheme {
        MobileGlassButton(onClick = onSave, reducedMotion = reducedMotion) {
            BasicText("保存设置")
        }
    }
}
```

## TV：一张玻璃底上的选项格

引入 ui-core、ui-tv、ui-render-backdrop、backdrop。下例由宿主记录独立静态背景，
并在同一 Compose owner 中绘制面板；选项格本身不再采样。实际项目接入可参考
[ProductionGlassScene.kt](../app/src/main/java/dev/cinematv/ui/tv/components/ProductionGlassScene.kt)、
[GlassControlMaterial.kt](../app/src/main/java/dev/cinematv/ui/tv/components/GlassControlMaterial.kt)
和 [EpisodeGroupGlass.kt](../app/src/main/java/dev/cinematv/ui/tv/components/EpisodeGroupGlass.kt)。

```kotlin
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.BackdropFailureState
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberSafeLayerBackdrop
import dev.nativekit.core.KitTheme
import dev.nativekit.render.backdropGlass
import dev.nativekit.tv.LocalTvActionFocused
import dev.nativekit.tv.TvGlassChoice

@Composable
fun OptionsScene(
    keys: List<String>, selected: String?, onSelect: (String) -> Unit,
    opticsAllowed: Boolean, fullAllowed: Boolean, reducedMotion: Boolean,
    still: @Composable () -> Unit
) {
    val failure = remember { BackdropFailureState() }
    val owner = LocalView.current
    val source = if (opticsAllowed && owner.isHardwareAccelerated &&
        Build.VERSION.SDK_INT >= 31 && !failure.failed
    ) rememberSafeLayerBackdrop(failure) else null

    KitTheme {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.matchParentSize().then(
                if (source != null) Modifier.layerBackdrop(source, failureState = failure)
                else Modifier
            )) { still() } // 只绘制静态背景，不能包含下面的面板
            val panel = Modifier.fillMaxWidth().align(Alignment.BottomCenter)
            val surface = if (source != null && !failure.failed) {
                panel.backdropGlass(
                    backdrop = source, failure = failure, radius = 24.dp,
                    emphasis = 0f, press = 0f,
                    full = fullAllowed && Build.VERSION.SDK_INT >= 33,
                    dense = true, navigation = false,
                    safe = { drawRoundRect(Color(0xff233640), cornerRadius = CornerRadius(24.dp.toPx())) }
                )
            } else panel.background(Color(0xff233640), RoundedCornerShape(24.dp))
            Column(surface.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                keys.chunked(4).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { id ->
                            key(id) {
                                TvGlassChoice(
                                    modifier = Modifier.weight(1f), selected = id == selected,
                                    reducedMotion = reducedMotion, onClick = { onSelect(id) }
                                ) {
                                    val focused = LocalTvActionFocused.current
                                    BasicText(id, style = androidx.compose.ui.text.TextStyle(
                                        color = if (focused) Color.Black else Color.White
                                    ))
                                }
                            }
                        }
                        repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}
```

示例用于少量选项。长列表沿用 `LazyColumn` 的稳定行键与选项键，保存逻辑焦点，
返回时先滚动到对应行再请求焦点；不要在每次重组时抢焦点。详情页在
[DetailScreen.kt](../app/src/main/java/dev/cinematv/ui/tv/pages/DetailScreen.kt)
保留原有焦点注册与返回逻辑。动作按钮使用 `TvGlassAction` 的材质和内容槽，
CinemaTV 的兼容入口是 `GlassAction`。每个选项应有清楚的可读标签，选中与焦点
分别表达；验证 D-pad、OK、Back、禁用项及读屏语义。

## 光学和迁移边界

- 宿主负责质量、温控、低内存、减动与同一窗口的检查。仅录制应用自己的静态背景；
  不采样视频、对话框或玻璃消费者。对话框和播放器使用普通表面。
- `backdropGlass` 使用 `KitShapes.rounded(radius)` 的圆角光学几何。不要把自定义连续角 Shape 传给镜片。
  API 31 以下或失败时使用普通表面，完整透镜要求
  API 33 以上且宿主明确允许。失败状态在场景生命周期内保持，避免反复重试。
- 业务数据、导航、焦点注册与恢复留在宿主。移动按钮可省略光学依赖；
  不要将 CinemaTV 的页面或 ViewModel 引入通用模块。

## 验证

运行 `./gradlew :ui-core:testDebugUnitTest :ui-mobile:assembleDebug
:ui-tv:assembleDebug :ui-render-backdrop:assembleDebug`，并用
`./gradlew :ui-mobile:dependencies --configuration debugCompileClasspath` 检查依赖。
运行 `python3 -m unittest discover -s scripts/tests` 检查边界。TV 视觉和输入需要
原生设备测试；性能按实际 APK 哈希、设备、渲染器、材质档位和有效帧样本记录，
模拟器数据不能作为物理电视帧率证明。

## 分页选择与 TV 弹窗

`PagedGrid(count, columns, rowsPerPage)` 提供零起点页码、绝对索引和残页几何。业务方决定阈值与每页尺寸。用 `TvChoiceGridRow` 排列固定列数，传入实际单元格数以保留残行对齐。选项的焦点、状态与业务回调由调用方提供。使用稳定业务键保存选中项，翻页后先恢复页码再请求目标焦点。

`TvDialogPanel` 提供静态光泽，与 Basic 底板共享尺寸及圆角几何。应用通过 `TvDialogSurface` 将其作为铺满底板的装饰层，边缘由 Basic 材质绘制，光泽不重复描边。弹窗内容独立排版，不继承页面的光学场景。确认弹窗默认聚焦取消，移除操作使用危险色。手机分支保持原有窗口。

### 圆角规格

详情播放与返回使用半高胶囊。次动作、弹窗动作、区间和长短剧选项统一使用
`KitSize.SecondaryRadius` 的 16dp 圆角矩形。面板 24dp，弹窗 26dp。
`KitShapes.rounded` 为光学镜片和组件提供相同圆角定义。动作与选项共用
`tvControlContour` 的填充、描边、边距和缩放中心。选中标记固定在控件内，
不随焦点或按压缩放，便于区分持久选中状态与瞬时焦点。
连续角工具保留给不需要光学镜片的其他组件。

详情试点将超过 12 集的片单按 24 集分组，最多显示 8 列、3 行。分组聚焦时切换内容，OK 和下键进入组首集。当前集与末集位于范围条左侧，OK 定位对应集。第一列左键返回当前范围，首范围左键依次到末集和当前集。播放返回时按绝对集索引恢复分组与焦点。短片单保留四列。
