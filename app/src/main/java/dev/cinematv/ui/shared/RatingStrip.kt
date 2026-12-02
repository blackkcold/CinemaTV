package dev.cinematv.ui.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import dev.cinematv.ui.tv.design.TvColors
import dev.cinematv.ui.tv.design.TvSpace
import dev.cinematv.ui.tv.design.TvText
import dev.cinematv.ui.tv.design.TvTextStyle
import dev.cinematv.ui.tv.design.TvType

/**
 * A single-line, source-labelled rating strip.
 *
 * It intentionally contains no clickable, focusable or dialog node: adding one would change
 * the D-pad order and the Back behavior of the page that hosts it. The caller renders the
 * original metadata line when the list is empty, so an item without structured ratings keeps
 * its existing pixels.
 */
@Composable
fun RatingStrip(
    ratings: List<RatingView>,
    modifier: Modifier = Modifier,
    style: TvTextStyle = TvType.caption,
    maxItems: Int = 3,
) {
    if (ratings.isEmpty()) return
    Row(
        modifier = modifier.testTag("rating-strip"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TvSpace.xs),
    ) {
        ratings.take(maxItems).forEachIndexed { index, rating ->
            if (index > 0) TvText("·", style = style, color = TvColors.Secondary)
            Row(
                modifier = Modifier.testTag("rating:${rating.sourceKey}"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TvText("★ ${rating.scoreText}", style = style, color = TvColors.Rating, maxLines = 1)
                Spacer(Modifier.width(TvSpace.xxs))
                TvText(
                    rating.sourceLabel,
                    style = style,
                    color = TvColors.Secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
