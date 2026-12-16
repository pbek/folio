package app.folio.reader

import org.junit.Assert.assertEquals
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
}
