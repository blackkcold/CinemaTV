package dev.cinematv.ui.tv.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cinematv.ui.tv.design.TvColors
import dev.cinematv.ui.typography.CinemaTvText as Text
import dev.nativekit.core.PagedGrid

/** The jumps stay at the leading edge even when the range strip scrolls. */
@Composable
fun DetailEpisodePanelHeader(
    grid: PagedGrid, page: Int, groupFocus: FocusRequester, title: String,
    previewName: String, previewStatus: String?, onPageFocus: (Int) -> Unit,
    onEnterPage: (Int) -> Unit, onCurrent: () -> Unit, onLast: () -> Unit,
) {
    val strip = rememberLazyListState(initialFirstVisibleItemIndex = page)
    LaunchedEffect(page) {
        if (strip.layoutInfo.visibleItemsInfo.none { it.index == page }) strip.scrollToItem(page)
    }
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Text(title, color = TvColors.Text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            Column(Modifier.weight(1f).heightIn(min = 40.dp), verticalArrangement = Arrangement.Center) {
                Text(previewName, Modifier.testTag("detail-episode-preview"), color = TvColors.Text,
                    fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                if (previewStatus != null) Text(previewStatus, color = TvColors.Secondary, fontSize = 13.sp)
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassAction("当前集", Modifier.width(86.dp).height(40.dp).testTag("detail-episode-jump-current"),
                detailStyle = true, onClick = onCurrent)
            GlassAction("末集", Modifier.width(72.dp).height(40.dp).testTag("detail-episode-jump-last"),
                detailStyle = true, onClick = onLast)
            LazyRow(Modifier.weight(1f), state = strip,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(grid.pageCount, key = { it }) { index ->
                    GlassAction("${grid.start(index) + 1}–${grid.endExclusive(index)}",
                        Modifier.width(104.dp).height(40.dp).testTag("detail-episode-group:$index")
                            .then(if (index == page) Modifier.focusRequester(groupFocus) else Modifier)
                            .onPreviewKeyEvent {
                                if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionDown) {
                                    onEnterPage(index); true
                                } else false
                            },
                        selected = index == page, groupCell = true,
                        onFocus = { onPageFocus(index) }) { onEnterPage(index) }
                }
            }
        }
    }
}
