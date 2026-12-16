package app.folio.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderParagraphsTest {
    @Test fun `reading rejoins long paragraphs without moving narration indices`() {
        val text = "A distant light flickered across the dark blue water. ".repeat(12)
        val first = narrationPassages(text)
        val chapter = Chapter("Harbor", first + narrationPassages("* * *") + narrationPassages("Someone answered."))
        val separator = first.size
        assertEquals(listOf(0 until separator, separator..separator, separator + 1..separator + 1),
            chapter.readingParagraphs)
        assertEquals(text.trim(), first.joinToString(" ") { it.text })
    }
}
