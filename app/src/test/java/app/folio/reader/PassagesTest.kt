package app.folio.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PassagesTest {
    @Test fun preservesDialoguePunctuationAndGroupsShortSentences() {
        val text = "“Wait,” said Mara. “Do you see that light?”"
        assertEquals(listOf(Passage(text, 330)), narrationPassages(text))
    }

    @Test fun boundsLongPassagesWithoutDroppingWords() {
        val text = List(100) { "word" }.joinToString(" ") + "."
        val pieces = narrationPassages(text)
        assertTrue(pieces.all { it.text.length <= 290 })
        assertEquals(text, pieces.joinToString(" ") { it.text })
        assertEquals(listOf(65, 330), pieces.map { it.pauseMs })
    }

    @Test fun keepsSceneBreaksSilent() {
        assertEquals(listOf(Passage("", 900)), narrationPassages("* * *"))
        assertTrue(narrationPassages(" \n ").isEmpty())
    }
}
