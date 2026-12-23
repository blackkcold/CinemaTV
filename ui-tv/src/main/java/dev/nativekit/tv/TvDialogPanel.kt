package dev.nativekit.tv

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.nativekit.core.KitSize

/** Window-local sheen. The underlying Basic material owns the outline. */
@Composable
fun TvDialogPanel(
    modifier: Modifier = Modifier, radius: Dp = KitSize.DialogRadius,
    rim: Color = Color.White,
) {
    Box(modifier.drawWithCache {
        val r = minOf(radius.toPx(), size.width / 2, size.height / 2)
        val inset = 1.dp.toPx().coerceAtMost(minOf(size.width, size.height) / 2)
        val sheen = Brush.verticalGradient(
            listOf(rim.copy(alpha = .13f), rim.copy(alpha = .025f), Color.Transparent),
            startY = 0f, endY = size.height.coerceAtLeast(1f)
        )
        onDrawBehind {
            drawRoundRect(sheen, topLeft = Offset(inset, inset),
                size = Size((size.width - 2 * inset).coerceAtLeast(0f),
                    (size.height - 2 * inset).coerceAtLeast(0f)),
                cornerRadius = CornerRadius((r - inset).coerceAtLeast(0f)))
        }
    })
}
