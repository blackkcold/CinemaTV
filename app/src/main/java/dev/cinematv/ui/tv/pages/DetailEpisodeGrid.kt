package dev.cinematv.ui.tv.pages

import dev.nativekit.core.PagedGrid

/** CinemaTV episode policy. The shared grid only supplies page geometry. */
internal fun detailEpisodeGrid(count: Int): PagedGrid =
    PagedGrid(count, if (count > 12) 8 else 4, 3)

internal fun episodeVerticalTarget(grid: PagedGrid, index: Int, direction: Int): Int? {
    if (index !in 0 until grid.count || direction !in listOf(-1, 1)) return null
    val page = grid.pageOf(index)
    val row = grid.rowOf(index)
    val column = (index - grid.start(page)) % grid.columns
    val nextRow = row + direction
    if (nextRow in 0 until grid.rows(page)) {
        return (grid.start(page) + nextRow * grid.columns + column).coerceAtMost(grid.endExclusive(page) - 1)
    }
    val nextPage = page + direction
    if (nextPage !in 0 until grid.pageCount) return null
    val targetRow = if (direction > 0) 0 else grid.rows(nextPage) - 1
    return (grid.start(nextPage) + targetRow * grid.columns + column).coerceAtMost(grid.endExclusive(nextPage) - 1)
}

internal fun detailEpisodeLabel(page: Int, grid: PagedGrid): String =
    "${grid.start(page) + 1}–${grid.endExclusive(page)}"
