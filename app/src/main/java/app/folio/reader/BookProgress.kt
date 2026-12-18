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
) {
    fun toJson(book: Book): String = JSONObject()
        .put("format", FORMAT)
        .put("version", VERSION)
        .put("book", JSONObject().put("id", book.id).put("title", book.title.take(1024)).put("author", book.author.take(1024)))
        .put("position", JSONObject()
            .put("chapter", position.chapter)
            .put("passage", position.passage)
            .put("offsetMs", position.offsetMs)
            .put("finished", position.finished))
        .put("voiceId", voice.id)
        .put("positionVoiceId", positionVoice.id)
        .put("speed", speed.toString().toDouble())
        .toString(2)

    companion object {
        private const val FORMAT = "folio-book-progress"
        private const val VERSION = 1

        fun fromJson(text: CharSequence, book: Book): BookProgress {
            require(text.length <= 16_384) { "The clipboard text is too large to be Folio book progress." }
            val json = try {
                val tokens = JSONTokener(text.toString())
                (tokens.nextValue() as? JSONObject)?.takeIf { tokens.nextClean() == '\u0000' }
            } catch (_: JSONException) {
                null
            }
            require(json != null && json.opt("format") == FORMAT) { "The clipboard doesn’t contain Folio book progress." }
            require(json.opt("version") == VERSION) { "This Folio book progress version isn’t supported." }
            require(json.optJSONObject("book")?.opt("id") == book.id) {
                "This progress belongs to a different book or EPUB copy."
            }
            val position = json.optJSONObject("position")
            val chapter = position?.opt("chapter") as? Int
            val passage = position?.opt("passage") as? Int
            val offset = when (val value = position?.opt("offsetMs")) {
                is Int -> value.toLong()
                is Long -> value
                else -> null
            }
            val finished = position?.opt("finished") as? Boolean
            require(chapter != null && chapter in book.chapters.indices &&
                passage != null && passage in book.chapters[chapter].passages.indices &&
                offset != null && offset >= 0 && finished != null &&
                (!finished || (chapter == book.chapters.lastIndex && passage == book.chapters[chapter].passages.lastIndex))
            ) { "The imported listening position isn’t valid for this book." }
            val voice = narrationVoice(json.opt("voiceId") as? String)
            val positionVoice = narrationVoice(json.opt("positionVoiceId") as? String)
            require(voice != null && positionVoice != null) { "This version of Folio doesn’t recognize the imported narrator." }
            val speed = (json.opt("speed") as? Number)?.toDouble()
            require(speed != null && speed in MIN_PLAYBACK_SPEED.toDouble()..MAX_PLAYBACK_SPEED.toDouble()) {
                "The imported playback speed isn’t supported."
            }
            return BookProgress(BookPosition(chapter, passage, offset, finished), voice, positionVoice, speed.toFloat())
        }
    }
}
