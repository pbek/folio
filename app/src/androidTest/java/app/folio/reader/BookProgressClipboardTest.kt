package app.folio.reader

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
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
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            waitFor(sampleBook.title)
            compose.onNodeWithText("Library").performClick()
            waitFor("Selected")
            scenario.onActivity {
                val clipboard = it.getSystemService(ClipboardManager::class.java)
                val json = progress.toJson(sampleBook)
                clipboard.setPrimaryClip(ClipData.newPlainText("Folio book progress", json))
                assertEquals(json, clipboard.primaryClip?.getItemAt(0)?.text?.toString())
            }
            fun openOptions() = compose.onNodeWithContentDescription("Book options for ${sampleBook.title}").performClick()
            openOptions()
            compose.onNodeWithText("Paste progress from clipboard").performSemanticsAction(SemanticsActions.OnClick)
            waitFor("Replace book progress?")
            compose.onNodeWithText("Replace progress").performClick()
            waitFor("Book progress restored.")
            assertEquals(progress.position, storage.position(sampleBook))
            assertEquals(progress.voice, storage.voice(sampleBook))
            assertEquals(progress.speed, storage.speed(sampleBook), 0f)
            assertEquals(progress.position.passage, ListeningRoom.playback.value.passage)
            assertFalse(ListeningRoom.playback.value.playRequested)

            scenario.onActivity { it.getSystemService(ClipboardManager::class.java).clearPrimaryClip() }
            openOptions()
            compose.onNodeWithText("Copy progress to clipboard").performSemanticsAction(SemanticsActions.OnClick)
            waitFor("Copied book progress.")
            scenario.onActivity {
                val text = it.getSystemService(ClipboardManager::class.java).primaryClip!!.getItemAt(0).text
                assertEquals(progress, BookProgress.fromJson(text, sampleBook))
            }
        }
    }

    private fun waitFor(text: String) = compose.waitUntil(timeoutMillis = 15_000) {
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }
}
