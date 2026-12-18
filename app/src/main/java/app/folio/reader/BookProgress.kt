package app.folio.reader

import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

/** Versioned clipboard format, independent of the app's private preferences. */
internal data class BookProgress(
    val position: BookPosition,
    val voice: NarrationVoice,
    val positionVoice: NarrationVoice,
    val speed: Float,
    val bookmarks: List<BookBookmark> = emptyList(),
) {
    fun toJson(book: Book): String = JSONObject()
        .put("format", FORMAT)
        .put("version", VERSION)
        .put("book", JSONObject().put("id", book.id).put("title", book.title.take(1024)).put("author", book.author.take(1024)))
        .put("position", position.toJson())
        .put("voiceId", voice.id)
        .put("positionVoiceId", positionVoice.id)
        .put("speed", speed.toString().toDouble())
        .put("bookmarks", BookBookmark.encode(bookmarks))
        .toString(2)
        .also { require(it.length <= MAX_CLIPBOARD_LENGTH) { "This book’s progress and bookmarks are too large to copy." } }

    companion object {
        private const val FORMAT = "folio-book-progress"
        private const val VERSION = 2
        private const val MAX_CLIPBOARD_LENGTH = 128 * 1024

        fun fromJson(text: CharSequence, book: Book): BookProgress {
            require(text.length <= MAX_CLIPBOARD_LENGTH) { "The clipboard text is too large to be Folio book progress." }
            val json = try {
                val tokens = JSONTokener(text.toString())
                (tokens.nextValue() as? JSONObject)?.takeIf { tokens.nextClean() == '\u0000' }
            } catch (_: JSONException) {
                null
            }
            require(json != null && json.opt("format") == FORMAT) { "The clipboard doesn’t contain Folio book progress." }
            val version = json.opt("version")
            require(version == 1 || version == VERSION) { "This Folio book progress version isn’t supported." }
            require(json.optJSONObject("book")?.opt("id") == book.id) {
                "This progress belongs to a different book or EPUB copy."
            }
            val position = json.optJSONObject("position")?.bookPosition(book)
            require(position != null) { "The imported listening position isn’t valid for this book." }
            val voice = narrationVoice(json.opt("voiceId") as? String)
            val positionVoice = narrationVoice(json.opt("positionVoiceId") as? String)
            require(voice != null && positionVoice != null) { "This version of Folio doesn’t recognize the imported narrator." }
            val speed = (json.opt("speed") as? Number)?.toDouble()
            require(speed != null && speed in MIN_PLAYBACK_SPEED.toDouble()..MAX_PLAYBACK_SPEED.toDouble()) {
                "The imported playback speed isn’t supported."
            }
            val bookmarks = if (version == 1) emptyList() else {
                val entries = json.optJSONArray("bookmarks")
                require(entries != null) { "The imported bookmarks aren’t valid for this book." }
                BookBookmark.decode(entries, book)
            }
            return BookProgress(position, voice, positionVoice, speed.toFloat(), bookmarks)
        }
    }
}

internal data class ProgressImportOptions(
    val position: Boolean = true,
    val voice: Boolean = true,
    val speed: Boolean = true,
    val bookmarks: Boolean = false,
)
