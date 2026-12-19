package app.folio.reader

import org.json.JSONArray
import org.json.JSONObject

internal data class BookBookmark(
    val position: BookPosition,
    val voiceId: String,
    val word: Int?,
    val note: String = "",
) {
    val location: String get() = word?.let { "≈ word $it" } ?: "Passage ${position.passage + 1}"

    fun label(book: Book): String = "Chapter ${position.chapter + 1}: ${book.chapters[position.chapter].title} · $location"

    fun toJson(): JSONObject = position.toJson().put("voiceId", voiceId)
        .put("word", word ?: JSONObject.NULL).put("note", note)

    companion object {
        const val MAX_NOTE_LENGTH = 500

        fun capture(book: Book, position: BookPosition, voiceId: String, fraction: Float?): BookBookmark {
            val chapter = book.chapters[position.chapter]
            val word = fraction?.takeIf { chapter.words > 0 }?.let {
                (chapter.wordsThrough(position.passage, it) + 1).coerceAtMost(chapter.words)
            }
            return BookBookmark(position.copy(finished = false), voiceId, word)
        }

        fun encode(bookmarks: List<BookBookmark>): JSONArray = JSONArray().apply {
            for (bookmark in bookmarks) put(bookmark.toJson())
        }

        fun decode(json: JSONArray, book: Book): List<BookBookmark> = List(json.length()) { index ->
            decode(json.optJSONObject(index), book)
        }

        fun decode(entry: JSONObject?, book: Book): BookBookmark {
            val position = entry?.bookPosition(book)
            val voiceId = entry?.opt("voiceId") as? String
            val note = entry?.opt("note") as? String
            val word = entry?.opt("word")
            require(position != null && !position.finished && voiceId != null && voiceId.length in 1..128 &&
                note != null && note.length <= MAX_NOTE_LENGTH &&
                (word === JSONObject.NULL || (word is Int && word in 1..book.chapters[position.chapter].words))
            ) { "The imported bookmarks aren’t valid for this book." }
            return BookBookmark(position, voiceId, word as? Int, note)
        }
    }
}

internal data class SavedBookmark(val id: String, val bookmark: BookBookmark, val createdAt: Long = 0)

internal data class BookmarkReturnPoint(val position: BookPosition, val voiceId: String)

internal fun BookPosition.toJson(): JSONObject = JSONObject()
    .put("chapter", chapter)
    .put("passage", passage)
    .put("offsetMs", offsetMs)
    .put("finished", finished)

internal fun JSONObject.bookPosition(book: Book): BookPosition? {
    val chapter = opt("chapter") as? Int ?: return null
    val passage = opt("passage") as? Int ?: return null
    val offset = when (val value = opt("offsetMs")) {
        is Int -> value.toLong()
        is Long -> value
        else -> return null
    }
    val finished = opt("finished") as? Boolean ?: return null
    if (chapter !in book.chapters.indices || passage !in book.chapters[chapter].passages.indices || offset < 0 ||
        (finished && (chapter != book.chapters.lastIndex || passage != book.chapters[chapter].passages.lastIndex))
    ) return null
    return BookPosition(chapter, passage, offset, finished)
}
