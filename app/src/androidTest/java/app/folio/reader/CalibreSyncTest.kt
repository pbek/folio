package app.folio.reader

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CalibreSyncTest {
    @Test fun showsTheServerReasonWhenMetadataWriteFailsDespiteHttp200() {
        val reply = JSONObject().put("success", false).put("msg", "Database error: attempt to write a readonly database")
        val failure = assertThrows(IllegalStateException::class.java) {
            checkCalibreMetadataWrite(200, reply.toString())
        }
        assertTrue(failure.message.orEmpty().contains("attempt to write a readonly database"))
        checkCalibreMetadataWrite(200, """{"success":true}""")
    }

    @Test fun metadataRestoresSeparatePositionsBookmarksVoiceAndPronunciation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val book = Book("Sync test", "Author", listOf(Chapter("Chapter", listOf(Passage("Some text.", 0)))),
            id = "calibre-sync-test")
        val books = BookStorage(context)
        val rules = PronunciationStore(context)
        val note = "A note with <tags>, \"quotes\" and é."
        val locator = JSONObject().put("href", "chapter.xhtml").put("type", "application/xhtml+xml")
        val bookmark = BookBookmark(BookPosition(), heartVoice.id, 1, note)
        val state = JSONObject()
            .put("listening", JSONObject().put("position", "0:0:200:false").put("voice", heartVoice.id))
            .put("speed", "1.15")
            .put("readingLocation", locator.toString())
            .put("bookmarks", JSONArray().put(bookmark.toJson().put("id", "listening")).toString())
            .put("ebookBookmarks", JSONArray().put(JSONObject().put("id", "reading").put("locator", locator)
                .put("note", note)).toString())
            .put("pronunciations", JSONObject().put("folio", JSONObject().put("written", "Folio").put("spoken", "Fo lee oh")))
        try {
            val token = encodeFolioMetadata(state)
            books.applySyncSnapshot(book, JSONObject(), decodeFolioMetadata(token))
            assertEquals(BookPosition(0, 0, 200), books.position(book))
            assertEquals("chapter.xhtml", books.readingLocation(book.id)?.href.toString())
            assertEquals(heartVoice, books.voice(book))
            assertEquals(1.15f, books.speed(book))
            assertEquals(listOf("listening", "reading"), books.sharedBookmarks(book.id, book).map { it.id })
            assertEquals(listOf(note, note), books.sharedBookmarks(book.id, book).map { it.note })
            assertEquals(listOf(Pronunciation("Folio", "Fo lee oh")), rules.entries(book.id))
        } finally {
            val prefs = context.getSharedPreferences("books", Context.MODE_PRIVATE)
            val edit = prefs.edit()
            for (key in prefs.all.keys.filter { it.endsWith(":${book.id}") }) edit.remove(key)
            edit.apply()
            rules.saveSynced(book.id, emptyList())
        }
    }

    @Test fun restoredPositionUpdatesPausedPlaybackWithoutStartingNarration() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val books = BookStorage(context)
        val book = Book("Sync test", "Author", listOf(
            Chapter("First", listOf(Passage("Some text.", 0))),
            Chapter("Second", listOf(Passage("More text.", 0), Passage("More still.", 0))),
        ), id = "calibre-sync-paused-test")
        val before = books.syncSnapshot(book.id)
        val remote = JSONObject()
            .put("listening", JSONObject().put("position", "1:1:500:false").put("voice", heartVoice.id))
            .put("speed", "1.15")
        var refreshed = Playback()
        try {
            books.applySyncSnapshot(book, before, remote)
            instrumentation.runOnMainSync {
                val previouslySelected = ListeningRoom.book.value
                val previousPlayback = ListeningRoom.playback.value
                try {
                    ListeningRoom.book.value = book
                    ListeningRoom.playback.value = Playback()
                    ListeningRoom.refreshSavedPlayback(book, books, positionChanged = true)
                    refreshed = ListeningRoom.playback.value
                } finally {
                    ListeningRoom.book.value = previouslySelected
                    ListeningRoom.playback.value = previousPlayback
                }
            }
            assertEquals(1, refreshed.chapter)
            assertEquals(1, refreshed.passage)
            assertEquals(500L, refreshed.passageOffsetMs)
            assertEquals(1.15f, refreshed.speed)
            assertFalse(refreshed.playRequested)
        } finally {
            books.applySyncSnapshot(book, remote, before)
        }
    }

    @Test fun independentOfflineEditsAndDeletionsMerge() {
        val base = JSONObject()
            .put("speed", "1.0")
            .put("pronunciations", JSONObject().put("delete", "old").put("unchanged", "old"))
        val local = JSONObject()
            .put("speed", "1.15")
            .put("pronunciations", JSONObject().put("unchanged", "old").put("local", "new"))
        val remote = JSONObject()
            .put("speed", "1.25")
            .put("readingLocation", "server location")
            .put("pronunciations", JSONObject().put("delete", "old").put("unchanged", "old").put("remote", "new"))
        val merged = mergeFolioState(local, remote, base, base)
        val pronunciations = merged.getJSONObject("pronunciations")
        assertEquals("1.25", merged.getString("speed"))
        assertEquals("server location", merged.getString("readingLocation"))
        assertFalse(pronunciations.has("delete"))
        assertTrue(pronunciations.has("local") && pronunciations.has("remote"))
    }
}
