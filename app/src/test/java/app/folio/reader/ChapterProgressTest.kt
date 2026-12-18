package app.folio.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterProgressTest {
    @Test fun `word progress uses passage size and ignores punctuation and scene breaks`() {
        val chapter = Chapter("The harbor", listOf(
            Passage("“Don't.”", 100),
            Passage("", 900),
            Passage("One two three four five six.", 100),
        ))
        assertEquals(7, chapter.words)
        assertEquals(1, chapter.wordsThrough(1, .5f))
        assertEquals(4, chapter.wordsThrough(2, .5f))
        assertEquals(chapter.words, chapter.wordsThrough(2, 1f))
    }

    @Test fun `listening estimates include pauses and pick up from a saved offset`() {
        val chapter = Chapter("The harbor", listOf(Passage("One two", 250), Passage("", 1_000)))

        assertEquals(2_000L, chapter.estimatedDurationMs)
        assertEquals(1_500L, chapter.estimatedElapsedMs(passage = 1, fraction = .5f, offsetMs = 0))
        assertEquals(1_500L, chapter.estimatedElapsedMs(passage = 1, fraction = null, offsetMs = 500))
        assertEquals(2_000L, chapter.estimatedElapsedMs(passage = 1, fraction = null, offsetMs = 2_500))
    }

    @Test fun `book time includes previous chapters and scales with playback speed`() {
        val chapter = Chapter("The harbor", listOf(Passage("One two", 250)))
        val book = Book("The crossing", "Folio", listOf(chapter, chapter, chapter), id = "test")

        val time = book.listeningTime(chapter = 1, elapsedInChapterMs = 500, speed = 2f)
        assertEquals(1_500.0, time.totalMs, 0.0)
        assertEquals(750.0, time.elapsedMs, 0.0)
        assertEquals(750.0, time.remainingMs, 0.0)
        assertEquals(.5f, time.progress, 0f)
        assertEquals(0.0, book.listeningTime(chapter = 2, elapsedInChapterMs = 1_000, speed = .5f).remainingMs, 0.0)
    }

    @Test fun `an unspaced Japanese sentence is estimated as multiple words of audio`() {
        val chapter = Chapter("港", listOf(Passage("港には誰もいませんでした。", 0)))

        assertEquals(1, chapter.words)
        assertTrue(chapter.estimatedDurationMs > 375)
    }

    @Test fun `time formatting keeps seconds in hours and distinguishes zero from a brief remainder`() {
        assertEquals("0s", formatListeningTime(0.0))
        assertEquals("<1s", formatListeningTime(200.0))
        assertEquals("1m 00s", formatListeningTime(59_800.0))
        assertEquals("27h 04m 09s", formatListeningTime(97_449_000.0))
    }
}
