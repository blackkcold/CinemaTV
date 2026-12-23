package dev.nativekit.core

/** Bounded page geometry. Indices and pages are zero based. */
data class PagedGrid(val count: Int, val columns: Int, val rowsPerPage: Int) {
    init {
        require(count >= 0 && columns > 0 && rowsPerPage > 0)
        require(columns.toLong() * rowsPerPage <= Int.MAX_VALUE)
    }
    val pageSize: Int get() = columns * rowsPerPage
    val pageCount: Int get() = if (count == 0) 0 else (count - 1) / pageSize + 1
    fun pageOf(index: Int): Int = if (count == 0) 0 else index.coerceIn(0, count - 1) / pageSize
    fun start(page: Int): Int = if (pageCount == 0) 0 else page.coerceIn(0, pageCount - 1) * pageSize
    fun endExclusive(page: Int): Int = (start(page).toLong() + pageSize).coerceAtMost(count.toLong()).toInt()
    fun rows(page: Int): Int = ((endExclusive(page) - start(page)).toLong() + columns - 1).div(columns).toInt()
    fun rowOf(index: Int): Int = if (count == 0) 0 else (index.coerceIn(0, count - 1) - start(pageOf(index))) / columns
}
