package app.folio.reader

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BookProgressClipboardTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun pastesAndCopiesProgressForTheActiveBook() {
        val storage = BookStorage(InstrumentationRegistry.getInstrumentation().targetContext)
        storage.select(sampleBook)
        val voice = kokoroVoices.first()
        val progress = BookProgress(BookPosition(passage = 1, offsetMs = 1234), voice, voice, 1.25f)
        val saved = storage.bookmarks(sampleBook)
        val bookmark = BookBookmark(BookPosition(chapter = 1, offsetMs = 2345), voice.id, 2, "Favorite ${UUID.randomUUID()}")
        val another = BookBookmark(BookPosition(chapter = 1, passage = 1, offsetMs = 3456), voice.id, 10, "Another ${UUID.randomUUID()}")
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            waitFor(sampleBook.title)
            compose.onNodeWithText("Library").performClick()
            waitFor("Selected")
            fun copyToClipboard(value: BookProgress) {
                scenario.onActivity {
                    val clipboard = it.getSystemService(ClipboardManager::class.java)
                    val json = value.toJson(sampleBook)
                    clipboard.setPrimaryClip(ClipData.newPlainText("Folio book progress", json))
                    assertEquals(json, clipboard.primaryClip?.getItemAt(0)?.text?.toString())
                }
            }
            fun openOptions() = compose.onNodeWithContentDescription("Book options for ${sampleBook.title}").performClick()
            fun paste() {
                openOptions()
                compose.onNodeWithText("Paste progress from clipboard").performSemanticsAction(SemanticsActions.OnClick)
                waitFor("Import book progress")
            }
            copyToClipboard(progress.copy(bookmarks = listOf(bookmark)))
            paste()
            compose.onNodeWithText("Bookmarks").assertIsOff()
            compose.onNodeWithText("Import").performClick()
            waitFor("Book data imported.")
            assertEquals(progress.position, storage.position(sampleBook))
            assertEquals(progress.voice, storage.voice(sampleBook))
            assertEquals(progress.speed, storage.speed(sampleBook), 0f)
            assertEquals(progress.position.passage, ListeningRoom.playback.value.passage)
            assertFalse(ListeningRoom.playback.value.playRequested)
            assertEquals(saved, storage.bookmarks(sampleBook))

            copyToClipboard(BookProgress(BookPosition(), heartVoice, heartVoice, 1.75f, listOf(bookmark, bookmark)))
            paste()
            for (option in listOf("Listening position", "Narrator", "Playback speed", "Bookmarks")) {
                compose.onNodeWithText(option).performScrollTo().performClick()
            }
            compose.onNodeWithText("Import").performClick()
            compose.waitForIdle()
            assertEquals(progress.position, storage.position(sampleBook))
            assertEquals(progress.voice, storage.voice(sampleBook))
            assertEquals(progress.speed, storage.speed(sampleBook), 0f)
            assertEquals(saved + bookmark, storage.bookmarks(sampleBook))

            scenario.onActivity { it.getSystemService(ClipboardManager::class.java).clearPrimaryClip() }
            openOptions()
            compose.onNodeWithText("Copy progress to clipboard").performSemanticsAction(SemanticsActions.OnClick)
            waitFor("Copied book progress.")
            scenario.onActivity {
                val text = it.getSystemService(ClipboardManager::class.java).primaryClip!!.getItemAt(0).text
                assertEquals(progress.copy(bookmarks = saved + bookmark), BookProgress.fromJson(text, sampleBook))
            }

            compose.onNodeWithText("Back").performClick()
            compose.onNodeWithText("Bookmarks").performScrollTo().performClick()
            compose.onNodeWithText(bookmark.note).performClick()
            compose.waitUntil(timeoutMillis = 5_000) { storage.position(sampleBook) == bookmark.position }
            assertFalse(ListeningRoom.playback.value.playRequested)

            scenario.onActivity { storage.addBookmark(sampleBook, another) }
            compose.onNodeWithText("Read along").performScrollTo().performClick()
            compose.onNodeWithText("Bookmarks").performClick()
            compose.onNodeWithText(another.note).performClick()
            compose.waitUntil(timeoutMillis = 5_000) { storage.position(sampleBook) == another.position }

            scenario.onActivity { it.stopService(Intent(it, NarrationService::class.java)) }
            compose.waitUntil(timeoutMillis = 5_000) { ListeningRoom.service == null }
            compose.onNodeWithText("Return to original position").performClick()
            compose.waitUntil(timeoutMillis = 5_000) { storage.position(sampleBook) == progress.position }
            compose.onNodeWithText("Return to original position").assertDoesNotExist()
            assertFalse(ListeningRoom.playback.value.playRequested)
            compose.onNodeWithText("Player").performClick()

            compose.onNodeWithText("Bookmarks").performScrollTo().performClick()
            compose.onNodeWithText(bookmark.note).performClick()
            compose.waitUntil(timeoutMillis = 5_000) { storage.position(sampleBook) == bookmark.position }
            compose.onNodeWithContentDescription("Previous chapter").performScrollTo().performClick()
            compose.waitUntil(timeoutMillis = 5_000) { storage.position(sampleBook) == BookPosition() }
            compose.onNodeWithText("Add bookmark").performScrollTo().performClick()
            compose.onNodeWithText("Chapter 1: ${sampleBook.chapters[0].title} · ≈ word 1").assertExists()
            val note = "Start of chapter ${UUID.randomUUID()}"
            compose.onNodeWithText("Note (optional)").performTextInput(note)
            compose.onNodeWithText("Save bookmark").performClick()
            assertEquals(BookBookmark(BookPosition(), voice.id, 1, note), storage.bookmarks(sampleBook).last())
            compose.onNodeWithText("Return to original position").performScrollTo().performClick()
            compose.waitUntil(timeoutMillis = 5_000) { storage.position(sampleBook) == progress.position }

            compose.onNodeWithText("Bookmarks").performScrollTo().performClick()
            compose.onNodeWithContentDescription("Options for $note").performClick()
            compose.onNodeWithText("Edit note").performClick()
            val editedNote = "Updated $note"
            compose.onNodeWithText("Note (optional)").performTextReplacement(editedNote)
            compose.onNodeWithText("Save changes").performClick()
            compose.onNodeWithText(editedNote).assertExists()
            assertEquals(BookBookmark(BookPosition(), voice.id, 1, editedNote), storage.bookmarks(sampleBook).last())

            compose.onNodeWithContentDescription("Options for $editedNote").performClick()
            compose.onNodeWithText("Remove bookmark").performClick()
            compose.onNodeWithText("Cancel").performClick()
            compose.onNodeWithText(editedNote).assertExists()
            compose.onNodeWithContentDescription("Options for $editedNote").performClick()
            compose.onNodeWithText("Remove bookmark").performClick()
            compose.onNodeWithText("Remove").performClick()
            compose.onNodeWithText(editedNote).assertDoesNotExist()
            assertEquals(saved + bookmark + another, storage.bookmarks(sampleBook))
            assertEquals(progress.position, storage.position(sampleBook))
        }
    }

    private fun waitFor(text: String) = compose.waitUntil(timeoutMillis = 15_000) {
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }
}
