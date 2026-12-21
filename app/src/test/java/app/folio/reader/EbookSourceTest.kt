package app.folio.reader

import java.net.URI
import org.junit.Assert.*
import org.junit.Test

class EbookSourceTest {
    @Test fun `server URL accepts reverse proxy paths and full OPDS URLs`() {
        assertEquals("http://library.example:8080/opds", CalibreWebSource("http://library.example:8080").root.toString())
        assertEquals("https://library.lan/calibre/opds", CalibreWebSource("https://library.lan/calibre/").root.toString())
        assertEquals("https://library.lan/calibre/opds/", CalibreWebSource("https://library.lan/calibre/opds/").root.toString())
        assertThrows(IllegalArgumentException::class.java) { CalibreWebSource("http://user:pass@library.lan") }
        assertThrows(IllegalArgumentException::class.java) { CalibreWebSource("") }
    }

    @Test fun `HTTP sign-in requires opt-in and Basic Auth requires a complete credential pair`() {
        val server = "https://library.lan/calibre"
        assertEquals(URI("$server/opds"), CalibreWebSource(server, "reader", "pass:word").root)
        assertThrows(IllegalArgumentException::class.java) { CalibreWebSource("http://library.lan", "reader", "password") }
        assertEquals(URI("http://library.lan/opds"),
            CalibreWebSource("http://library.lan", "reader", "password", allowHttpSignIn = true).root)
        assertThrows(IllegalArgumentException::class.java) {
            CalibreWebSource("http://library.lan", "reader", allowHttpSignIn = true)
        }
        assertThrows(IllegalArgumentException::class.java) { CalibreWebSource(server, "reader") }
        assertThrows(IllegalArgumentException::class.java) { CalibreWebSource(server, password = "password") }
        assertThrows(IllegalArgumentException::class.java) { CalibreWebSource(server, "invalid:user", "password") }
    }

    @Test fun `OPDS sections downloads pagination and search stay on configured origin`() {
        val page = parseCatalog("""
            <feed xmlns="http://www.w3.org/2005/Atom">
              <link rel="next" href="?offset=3"/>
              <link rel="search" href="/opds/search/{searchTerms}"/>
              <entry><title>New</title><link type="application/atom+xml" href="/opds/new"/></entry>
              <entry><title>A &amp; B</title><author><name>Writer</name></author>
                <link rel="http://opds-spec.org/acquisition" type="application/pdf" href="/download/pdf"/>
                <link rel="http://opds-spec.org/acquisition" type="application/epub+zip" href="/download/epub"/>
              </entry>
              <entry><title>Do not follow</title><link type="application/atom+xml" href="//elsewhere.lan/opds"/></entry>
            </feed>
        """.trimIndent(), URI("http://library.lan/opds/books?offset=0"))
        assertEquals(listOf("New", "A & B"), page.entries.map { it.title })
        assertFalse(page.entries[0].epub)
        assertTrue(page.entries[1].epub)
        assertEquals("Writer", page.entries[1].author)
        assertEquals(URI("http://library.lan/download/epub"), page.entries[1].link)
        assertEquals(URI("http://library.lan/opds/books?offset=3"), page.next)
        assertEquals(URI("http://library.lan/opds/search/red%20%26%20blue"), page.searchUrl("red & blue"))
    }

    @Test fun `Calibre custom metadata survives the OPDS XHTML content and proxy prefix`() {
        val source = CalibreWebSource("https://library.lan/calibre/opds/")
        val page = parseCatalog("""
            <feed xmlns="http://www.w3.org/2005/Atom">
              <entry>
                <title>A book</title>
                <content type="xhtml"><div xmlns="http://www.w3.org/1999/xhtml">
                  Folio Data: <p>foliodata1:YWJj_123-def</p><br/>
                </div></content>
                <link rel="http://opds-spec.org/acquisition" type="application/epub+zip"
                    href="/calibre/opds/download/42/epub/"/>
              </entry>
            </feed>
        """.trimIndent(), source.base.resolve("opds/books/letter/00"))
        val entry = page.entries.single()
        assertEquals(42, source.bookId(entry))
        assertEquals("foliodata1:YWJj_123-def", entry.folioData)
    }
}
