package net.osmand.plus.plugins.wear.protocol

/**
 * The watch pages the phone profile selects, as a bit set, in the order the watch shows them.
 * Info is always selected and is the page the watch opens on; Map and Chart are optional.
 */
object WatchPages {
    const val MAP = 1
    const val INFO = 2
    const val CHART = 4
    const val ALL = MAP or INFO or CHART

    /** Display order: Map, Info, Chart. */
    val ORDER = listOf(MAP, INFO, CHART)

    fun valid(pages: Int) = pages in 1..ALL && (pages and INFO) != 0
}
