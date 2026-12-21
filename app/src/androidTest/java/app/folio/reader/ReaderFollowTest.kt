package app.folio.reader

import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReaderFollowTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun skipsNarrationByChapterAndPassageWhilePaused() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val book = Book(
            "Read along controls", "Folio",
            listOf(
                Chapter("The harbor", listOf(Passage("The boats were still.", 65), Passage("The tide was rising.", 65))),
                Chapter("The lighthouse", listOf(Passage("A light swept the cliffs.", 65))),
            ),
            id = UUID.randomUUID().toString(),
        )
        ListeningRoom.book.value = book
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { ListeningRoom.send(it, "open") }
                compose.waitUntil(timeoutMillis = 5_000) { ListeningRoom.playback.value.canSkipForward }
                compose.onNodeWithText("Read along").performScrollTo().performClick()
                compose.onNodeWithContentDescription("Previous chapter").assertIsNotEnabled()
                compose.onNodeWithContentDescription("Back a passage").assertIsNotEnabled()

                fun skip(label: String, chapter: Int, passage: Int) {
                    compose.onNodeWithContentDescription(label).performClick()
                    compose.waitUntil(timeoutMillis = 5_000) {
                        ListeningRoom.playback.value.let { it.chapter == chapter && it.passage == passage }
                    }
                    assertFalse(ListeningRoom.playback.value.playRequested)
                }

                compose.onNodeWithText("Follow audio").performClick()
                compose.onNodeWithContentDescription("Browse next chapter").performClick()
                compose.onNodeWithText("The lighthouse").assertIsDisplayed()
                assertEquals(0, ListeningRoom.playback.value.chapter)

                skip("Skip passage", chapter = 0, passage = 1)
                compose.onNodeWithText("The harbor").assertIsDisplayed()
                skip("Next chapter", chapter = 1, passage = 0)
                compose.onNodeWithText("The lighthouse").assertIsDisplayed()
                compose.onNodeWithContentDescription("Next chapter").assertIsNotEnabled()
                compose.onNodeWithContentDescription("Skip passage").assertIsNotEnabled()

                skip("Back a passage", chapter = 0, passage = 1)
                compose.onNodeWithText("The harbor").assertIsDisplayed()
                skip("Next chapter", chapter = 1, passage = 0)
                skip("Previous chapter", chapter = 0, passage = 0)
                compose.onNodeWithText("The harbor").assertIsDisplayed()
            }
        } finally {
            context.stopService(Intent(context, NarrationService::class.java))
            compose.waitUntil(timeoutMillis = 5_000) { ListeningRoom.service == null }
            ListeningRoom.book.value = null
            ListeningRoom.playback.value = Playback()
        }
    }

    @Test fun followsBothDirectionsWithinOneLongParagraph() {
        val passages = List(48) { index ->
            Passage(
                "At mile $index, the wind rose over the water and silver ripples stretched toward the shore.",
                pauseMs = 65,
                endsParagraph = index == 47,
            )
        }
        val book = Book("Follow test", "Folio", listOf(Chapter("The shore", passages)), id = "follow-test")
        val initial = Playback(chapter = 0, passage = 0)
        ListeningRoom.book.value = book
        ListeningRoom.playback.value = initial
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                compose.onNodeWithText("Read along").performScrollTo().performClick()
                assertPassageFullyVisible(passages.first().text)

                compose.runOnIdle { ListeningRoom.playback.value = initial.copy(passage = 32) }
                assertPassageFullyVisible(passages[32].text)

                compose.runOnIdle { ListeningRoom.playback.value = initial }
                assertPassageFullyVisible(passages.first().text)
            }
        } finally {
            ListeningRoom.book.value = null
            ListeningRoom.playback.value = Playback()
        }
    }

    private fun assertPassageFullyVisible(passage: String) {
        val paragraph = compose.onNode(hasText(passage, substring = true))
        val results = mutableListOf<TextLayoutResult>()
        paragraph.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { getLayout ->
            assertTrue("Paragraph text layout is unavailable", getLayout(results))
        }
        val layout = results.single()
        val start = layout.layoutInput.text.text.indexOf(passage)
        val node = paragraph.fetchSemanticsNode()
        val top = node.positionInRoot.y + layout.getLineTop(layout.getLineForOffset(start))
        val bottom = node.positionInRoot.y + layout.getLineBottom(layout.getLineForOffset(start + passage.length - 1))
        assertTrue("Start of spoken passage is clipped", top >= node.boundsInRoot.top)
        assertTrue("End of spoken passage is clipped", bottom <= node.boundsInRoot.bottom)
    }
}
