package app.folio.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PronunciationsTest {
    @Test fun `book entries override global entries without chaining replacements`() {
        val global = listOf(Pronunciation("Siobhan", "shivon"), Pronunciation("vawn", "von"))
        val book = listOf(Pronunciation("SIOBHAN", "shi vawn"))

        assertEquals("shi vawn, von.", spokenText("Siobhan, vawn.", pronunciationRules(global, book)))
        assertEquals("shivon, von.", spokenText("Siobhan, vawn.", pronunciationRules(global)))
    }

    @Test fun `only whole words match and typography variants use the same entry`() {
        val rules = pronunciationRules(listOf(
            Pronunciation("Ann", "Anne"),
            Pronunciation("D'Arcy", "Darsee"),
            Pronunciation("Jean-Luc", "Zhahn Luke"),
            Pronunciation("Café", "kafay"),
        ))

        assertEquals(
            "Anne—Anna, ‘Anne’, Darsee, Zhahn Luke, kafay.",
            spokenText("ANN—Anna, ‘Ann’, D’Arcy, Jean‑Luc, Cafe\u0301.", rules),
        )
    }

    @Test fun `entries accept alternate spelling and reject multiple source words`() {
        assertEquals(Pronunciation("Siobhan", "shi vawn"), Pronunciation.parse(" Siobhan ", " shi vawn "))
        assertNull(Pronunciation.parse("two words", "too words"))
        assertNull(Pronunciation.parse("Siobhan", " "))
    }
}
