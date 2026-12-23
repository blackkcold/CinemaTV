package dev.nativekit.tv

import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path

/** Convert once in the draw cache; the same contour is used for both rims. */
internal fun Outline.toPath(): Path = Path().apply {
    when (val outline = this@toPath) {
        is Outline.Rectangle -> addRect(outline.rect)
        is Outline.Rounded -> addRoundRect(outline.roundRect)
        is Outline.Generic -> addPath(outline.path)
    }
}
