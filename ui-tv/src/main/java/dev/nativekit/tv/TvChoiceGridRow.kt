package dev.nativekit.tv

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Fixed columns keep the last row aligned with the preceding rows. */
@Composable
fun TvChoiceGridRow(
    columns: Int, itemCount: Int, modifier: Modifier = Modifier, gap: Dp = 8.dp,
    cell: @Composable (Int, Modifier) -> Unit,
) {
    require(columns > 0 && itemCount in 0..columns)
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
        repeat(columns) { column ->
            val slot = Modifier.weight(1f)
            if (column < itemCount) cell(column, slot) else Spacer(slot)
        }
    }
}
