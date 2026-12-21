package app.folio.reader

import org.jsoup.Jsoup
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

    @Test fun skipsEpubNoteReferencesAndPageMarkersWithoutDroppingOtherNumbers() {
        val body = Jsoup.parseBodyFragment(
            """
            <p>In 1842<a epub:type="noteref">1</a>, she wrote down x<sup>2</sup>.<a role="doc-noteref link">2</a></p>
            <div epub:type="chapter pagebreak">31</div>
            <aside role="doc-footnote"><p>Note text.</p></aside>
            <p><span role="doc-pagebreak">32</span> She counted <a href="#chapter3">3</a> more.<sup class="footnote-ref">4</sup></p>
            <p><span class="pagenum">33</span></p>
            """.trimIndent(),
        ).body()

        body.ignoredNarrationElements().remove()
        val passages = body.narrationParagraphs().flatMap { narrationPassages(it.text()) }

        assertEquals(listOf("In 1842, she wrote down x2.", "She counted 3 more."), passages.map { it.text })
    }

    @Test fun skipsLegacyNoteLinksAndBacklinksWithoutDroppingOrdinaryLinks() {
        val body = Jsoup.parseBodyFragment(
            """
            <p>Ācariya Thet Thesarangsī<a id="mark2_3"></a><a href="Book%20split_040.htm#note2_3"><sup>3</sup></a> who presently resides there.</p>
            <p class="Endnotes"><a id="note2_3"></a><a href="Book%20split_017.htm#mark2_3">3.</a> Note text.</p>
            <p><a href="#chapter2">2</a> and <a href="https://example.org/#note3">3</a>. <a href="#note4">See note 4.</a></p>
            """.trimIndent(),
        ).body()

        body.ignoredNarrationElements().remove()
        val passages = body.narrationParagraphs().flatMap { narrationPassages(it.text()) }

        assertEquals(
            listOf("Ācariya Thet Thesarangsī who presently resides there.", "Note text.", "2 and 3. See note 4."),
            passages.map { it.text },
        )
    }
}
