package app.folio.reader

import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser

internal interface EbookSource {
    val root: URI
    suspend fun browse(page: URI): CatalogPage
    suspend fun download(book: CatalogEntry): InputStream
}

internal data class CatalogEntry(
    val title: String,
    val author: String,
    val link: URI,
    val epub: Boolean,
    val folioData: String? = null,
)
internal data class CatalogPage(val entries: List<CatalogEntry>, val next: URI?, val search: String?) {
    fun searchUrl(query: String): URI? = search?.let {
        URI(it.replace("{searchTerms}", URLEncoder.encode(query, "UTF-8").replace("+", "%20")))
    }
}

internal class CalibreWebSource(
    url: String,
    username: String = "",
    password: String = "",
    allowHttpSignIn: Boolean = false,
) : EbookSource {
    private val server = parseServer(url)
    private val authorization = if (username.isNotEmpty() || password.isNotEmpty()) {
        require(server.scheme == "https" || allowHttpSignIn) {
            "Use HTTPS or enable “Allow HTTP sign-in” for this server."
        }
        require(username.isNotBlank() && password.isNotEmpty()) { "Enter both a username and password." }
        require(':' !in username && username.none(Char::isISOControl) && password.none(Char::isISOControl)) {
            "The username cannot contain colons, and neither field can contain control characters."
        }
        "Basic " + Base64.getEncoder().encodeToString("$username:$password".toByteArray(Charsets.UTF_8))
    } else null
    override val root: URI = if (server.path.trimEnd('/').endsWith("/opds")) server
        else URI(server.toString().trimEnd('/') + "/opds")

    val base: URI get() = URI(root.toString().trimEnd('/').removeSuffix("/opds") + "/")

    fun bookId(entry: CatalogEntry): Int? {
        val path = entry.link.path.removePrefix(root.path.trimEnd('/') + "/download/")
        return Regex("(\\d+)/epub/?", RegexOption.IGNORE_CASE).matchEntire(path)
            ?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 0 }
    }

    override suspend fun browse(page: URI): CatalogPage = withContext(Dispatchers.IO) {
        val response = request(page, "application/atom+xml")
        val xml = response.body.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                check(out.size() + count <= 4 * 1024 * 1024) { "This catalog page is too large." }
                out.write(buffer, 0, count)
            }
            out.toByteArray()
        }
        parseCatalog(xml.toString(Charsets.UTF_8), response.url)
    }

    override suspend fun download(book: CatalogEntry): InputStream = withContext(Dispatchers.IO) {
        require(book.epub)
        request(book.link, "application/epub+zip").body
    }

    private data class Response(val url: URI, val body: InputStream)

    private fun request(initial: URI, accept: String): Response {
        var url = initial
        repeat(5) {
            check(sameServer(server, url)) { "This catalog link points outside the configured server." }
            val connection = url.toURL().openConnection() as HttpURLConnection
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 8_000
            connection.readTimeout = 15_000
            connection.setRequestProperty("Accept", accept)
            authorization?.let { connection.setRequestProperty("Authorization", it) }
            var streaming = false
            try {
                when (val code = connection.responseCode) {
                    in 200..299 -> {
                        val body = connection.inputStream
                        streaming = true
                        return Response(url, object : FilterInputStream(body) {
                            override fun close() {
                                try { super.close() } finally { connection.disconnect() }
                            }
                        })
                    }
                    301, 302, 303, 307, 308 -> {
                        val location = connection.getHeaderField("Location") ?: error("Invalid catalog redirect.")
                        url = resolveLink(url, location) ?: error("Invalid catalog redirect.")
                    }
                    401, 403 -> error(
                        if (authorization == null)
                            "Access denied. Open Server to sign in, or check the guest permissions in Calibre-Web."
                        else
                            "Access denied. Open Server to check your sign-in details and account permissions."
                    )
                    else -> error("Calibre-Web returned HTTP $code.")
                }
            } finally {
                if (!streaming) connection.disconnect()
            }
        }
        error("Too many redirects from Calibre-Web.")
    }
}

private fun parseServer(value: String): URI {
    val uri = runCatching { URI(value.trim()) }.getOrNull()
    require(uri != null && uri.scheme in listOf("http", "https") && uri.host != null &&
        uri.userInfo == null && uri.rawQuery == null && uri.rawFragment == null &&
        (uri.port == -1 || uri.port in 1..65535)) {
        "Enter a full server URL starting with http:// or https://."
    }
    return uri
}

internal fun sameServer(base: URI, other: URI): Boolean {
    fun port(uri: URI) = if (uri.port != -1) uri.port else if (uri.scheme == "https") 443 else 80
    return base.scheme == other.scheme && base.host.equals(other.host, ignoreCase = true) &&
        port(base) == port(other) && other.userInfo == null
}

private fun resolveLink(page: URI, href: String): URI? = runCatching {
    // URI.resolve would otherwise drop the final path segment for a query-only link.
    val link = if (href.startsWith('?')) URI(page.toString().substringBefore('?').substringBefore('#') + href)
        else page.resolve(href)
    link.takeIf { sameServer(page, it) }
}.getOrNull()

internal fun parseCatalog(xml: String, page: URI): CatalogPage {
    val feed = Jsoup.parse(xml, "", Parser.xmlParser()).children().firstOrNull { it.tagName() == "feed" }
        ?: error("This address did not return a Calibre-Web OPDS catalog.")
    fun Element.child(tag: String) = children().firstOrNull { it.tagName() == tag }
    fun Element.links() = children().asSequence().filter { it.tagName() == "link" }
    fun Element.target() = attr("href").takeIf(String::isNotBlank)?.let { resolveLink(page, it) }
    val entries = feed.children().asSequence().filter { it.tagName() == "entry" }.mapNotNull { entry ->
        val title = entry.child("title")?.text()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
        val author = entry.children().asSequence().filter { it.tagName() == "author" }
            .mapNotNull { it.child("name")?.text() }.joinToString(", ")
        val epub = entry.links().firstNotNullOfOrNull { link ->
            if (link.attr("type").substringBefore(';').trim() == "application/epub+zip" &&
                link.attr("rel").startsWith("http://opds-spec.org/acquisition")
            ) link.target() else null
        }
        val section = if (epub == null) entry.links().firstNotNullOfOrNull { link ->
            if (link.attr("type").startsWith("application/atom+xml")) link.target() else null
        } else null
        (epub ?: section)?.let {
            CatalogEntry(title, author, it, epub != null, folioMetadataToken(entry.child("content")?.text().orEmpty()))
        }
    }.toList()
    val next = feed.links().firstNotNullOfOrNull { if (it.attr("rel") == "next") it.target() else null }
    val search = feed.links().firstNotNullOfOrNull {
        val href = it.attr("href")
        if (it.attr("rel") == "search" && "{searchTerms}" in href) {
            resolveLink(page, href.replace("{searchTerms}", "FOLIOQUERYPLACEHOLDER"))
                ?.toString()?.replace("FOLIOQUERYPLACEHOLDER", "{searchTerms}")
        } else null
    }
    return CatalogPage(entries, next, search)
}
