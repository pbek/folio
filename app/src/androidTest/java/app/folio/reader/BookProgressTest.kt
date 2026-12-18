package app.folio.reader

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BookProgressTest {
    private val book = Book(
        title = "A test book",
        author = "Test author",
        chapters = List(2) { Chapter("Chapter $it", List(3) { Passage("Text", 0) }) },
        id = "test-book",
    )
    private val voice = kokoroVoices.first()
    private val progress = BookProgress(BookPosition(1, 2, 7654, finished = true), voice, heartVoice, 1.15f)

    @Test fun roundTripsPositionBothVoiceIdsAndBookmarks() {
        val withBookmarks = progress.copy(bookmarks = listOf(BookBookmark(BookPosition(1, 0, 123), voice.id, 1, "Favorite")))
        assertEquals(withBookmarks, BookProgress.fromJson(withBookmarks.toJson(book), book))
    }

    @Test fun readsVersionOneWithoutBookmarks() {
        val legacy = JSONObject(progress.toJson(book)).put("version", 1).apply { remove("bookmarks") }
        assertEquals(progress, BookProgress.fromJson(legacy.toString(), book))
    }

    @Test fun legacyBookmarkIdsStayStableWhenAnEarlierBookmarkIsRemoved() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("books", Context.MODE_PRIVATE)
        val key = "bookmarks:${book.id}"
        val bookmark = BookBookmark(BookPosition(1, 0, 123), voice.id, 1, "Favorite")
        prefs.edit().putString(key, BookBookmark.encode(listOf(bookmark, bookmark)).toString()).apply()
        try {
            val storage = BookStorage(context)
            val (first, second) = storage.savedBookmarks(book)
            storage.removeBookmark(book, first.id)
            storage.updateBookmarkNote(book, second.id, "Updated")
            assertEquals(listOf(SavedBookmark(second.id, bookmark.copy(note = "Updated"))), storage.savedBookmarks(book))
        } finally {
            prefs.edit().remove(key).apply()
        }
    }

    @Test fun rejectsAnotherBook() {
        assertThrows(IllegalArgumentException::class.java) {
            BookProgress.fromJson(progress.toJson(book), book.copy(id = "different-book"))
        }
    }

    @Test fun rejectsUnsupportedOrMalformedProgress() {
        val json = progress.toJson(book)
        val chapter = JSONObject(json).apply { getJSONObject("position").put("chapter", 2) }
        val passage = JSONObject(json).apply { getJSONObject("position").put("passage", -1) }
        val offset = JSONObject(json).apply { getJSONObject("position").put("offsetMs", 1.5) }
        val earlyFinish = JSONObject(json).apply { getJSONObject("position").put("passage", 1) }
        val invalid = listOf("not JSON", "$json {}", chapter, passage, offset, earlyFinish,
            JSONObject(json).put("version", 3), JSONObject(json).put("speed", 0.1),
            JSONObject(json).put("voiceId", "unknown"), JSONObject(json).put("bookmarks", "invalid"))
        for (value in invalid) {
            assertThrows(IllegalArgumentException::class.java) { BookProgress.fromJson(value.toString(), book) }
        }
    }
}
