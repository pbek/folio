package app.folio.reader

internal data class BookPosition(
    val chapter: Int = 0,
    val passage: Int = 0,
    val offsetMs: Long = 0,
    val finished: Boolean = false,
)

/** Maps chapter/passage bookmarks to the continuous narration queue. */
internal class BookTimeline(sizes: List<Int>) {
    private val starts = sizes.runningFold(0, Int::plus)
    val size = starts.last()

    fun index(position: BookPosition): Int {
        val chapter = position.chapter.coerceIn(0, starts.size - 2)
        return (starts[chapter] + position.passage.coerceIn(0, starts[chapter + 1] - starts[chapter] - 1))
    }

    fun position(index: Int): BookPosition {
        require(index in 0 until size)
        val match = starts.binarySearch(index)
        val chapter = if (match >= 0) match else -match - 2
        return BookPosition(chapter, index - starts[chapter])
    }

    fun queueEnd(at: Int) = minOf(size, at + 8)

    /** Short runway first, then likely skips, then deeper prefetch. */
    fun prefetch(at: Int): List<Int> = buildList {
        val chapter = position(at).chapter
        fun opening(chapter: Int, count: Int) {
            if (chapter in 0 until starts.lastIndex) {
                addAll(starts[chapter] until minOf(starts[chapter] + count, starts[chapter + 1]))
            }
        }
        addAll(at until minOf(at + 3, this@BookTimeline.size))
        if (at > 0) add(at - 1)
        opening(chapter + 1, 3)
        opening(chapter - 1, 3)
        opening(chapter, 2)
        addAll(at until queueEnd(at))
        addAll((at - 2 downTo maxOf(0, at - 3)).toList())
        for (distance in 2..6) {
            opening(chapter + distance, 2)
            opening(chapter - distance, 2)
        }
        opening(chapter + 1, 16)
        for (distance in 7..30) {
            opening(chapter + distance, 1)
            opening(chapter - distance, 1)
        }
    }.distinct()
}
