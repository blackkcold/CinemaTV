package dev.cinematv.ui.tv.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.cinematv.ui.tv.design.TvGlassRole
import dev.cinematv.ui.tv.design.glassLevelFor
import dev.nativekit.core.KitSize

/**
 * One optical surface behind the visible episode rows. Layout reads scroll offsets in
 * the measure phase; it never changes list state or composition during scrolling.
 * The viewport clips the group, while extra space preserves corners at its ends.
 */
@Composable
fun EpisodeGroupGlass(
    state: LazyListState, gutter: Dp, firstRow: Int, rowCount: Int, modifier: Modifier = Modifier
) {
    Layout(
        modifier = modifier.clipToBounds(),
        content = {
            Box(Modifier.cinemaGlassMaterial(radius = KitSize.PanelRadius, dense = true,
                level = glassLevelFor(TvGlassRole.PANEL), role = TvGlassRole.PANEL))
        }
    ) { measurables, constraints ->
        val info = state.layoutInfo
        val visible = info.visibleItemsInfo.filter { it.index in (firstRow - 1) until firstRow + rowCount }
        val pad = 8.dp.roundToPx()
        val extent = 28.dp.roundToPx()
        val side = gutter.roundToPx()
        val width = (constraints.maxWidth - side * 2).coerceAtLeast(0)
        if (visible.isEmpty() || rowCount == 0 || width == 0) {
            layout(constraints.maxWidth, constraints.maxHeight) {}
        } else {
            // Extend beyond the viewport until the actual first/last item is visible.
            val first = visible.first()
            val last = visible.last()
            val top = if (first.index == firstRow - 1) first.offset + 6.dp.roundToPx()
                else info.viewportStartOffset - extent
            val bottom = if (last.index == firstRow + rowCount - 1) last.offset + last.size + pad
                else info.viewportEndOffset + extent
            val child = measurables.single().measure(Constraints.fixed(width, (bottom - top).coerceAtLeast(1)))
            layout(constraints.maxWidth, constraints.maxHeight) { child.place(side, top) }
        }
    }
}
