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
}
