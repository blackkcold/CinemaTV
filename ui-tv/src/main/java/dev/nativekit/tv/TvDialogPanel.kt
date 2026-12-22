package dev.nativekit.tv

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.nativekit.core.ContinuousCornerShape

/** Window-local decoration. Supply a static material behind this panel. */
@Composable
fun TvDialogPanel(
    modifier: Modifier = Modifier, radius: Dp = 26.dp,
    rim: Color = Color.White, content: @Composable BoxScope.() -> Unit,
) {
    val shape = ContinuousCornerShape(radius)
    Box(modifier.drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val path = outline.toPath()
        val sheen = Brush.verticalGradient(
            listOf(rim.copy(alpha = .13f), rim.copy(alpha = .025f), Color.Transparent),
            startY = 0f, endY = size.height.coerceAtLeast(1f)
        )
        val edge = Brush.linearGradient(
            listOf(rim.copy(alpha = .34f), rim.copy(alpha = .09f), rim.copy(alpha = .19f)),
            start = Offset.Zero, end = Offset(size.width, size.height)
        )
        onDrawWithContent {
            drawPath(path, sheen)
            drawContent()
            drawPath(path, edge, style = Stroke(1.dp.toPx()))
        }
    }, content = content)
}
