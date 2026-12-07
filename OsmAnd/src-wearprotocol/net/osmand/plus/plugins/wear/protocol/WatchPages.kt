package net.osmand.plus.plugins.wear.protocol

/**
 * The watch pages the phone profile selects, as a bit set, in the order the watch shows them.
 * At least one page is always selected. The phone settings screen keeps Info selected.
 */
object WatchPages {
    const val MAP = 1
    const val INFO = 2
    const val CHART = 4
    const val ALL = MAP or INFO or CHART

    /** Display order: Info, Map, Chart. */
    val ORDER = listOf(INFO, MAP, CHART)

    fun valid(pages: Int) = pages in 1..ALL
}
