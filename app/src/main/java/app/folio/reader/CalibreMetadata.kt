package app.folio.reader

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.CookieManager
import java.net.CookiePolicy
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup

// The HTML sanitizer used for Calibre comments leaves this plain-text token intact.
private val metadataToken = Regex("""\bfoliodata1:[A-Za-z0-9_-]{1,262144}+(?![A-Za-z0-9_-])""")

internal fun folioMetadataToken(text: String): String? = metadataToken.find(text)?.value

internal fun encodeFolioMetadata(data: JSONObject): String {
    val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(data.toString().toByteArray())
    check(encoded.length <= 262144) { "This book’s Folio data is too large to sync." }
    return "foliodata1:$encoded"
}

internal fun decodeFolioMetadata(token: String): JSONObject {
    check(metadataToken.matches(token)) { "This Calibre field doesn’t contain supported Folio data." }
    return JSONObject(Base64.getUrlDecoder().decode(token.substringAfter(':')).toString(Charsets.UTF_8))
}

internal fun checkCalibreMetadataWrite(code: Int, body: String) {
    val reply = runCatching { JSONObject(body) }.getOrNull()
    if (code == 200 && reply?.optBoolean("success") == true) return
    val detail = (reply?.opt("msg") as? String)?.let { Jsoup.parseBodyFragment(it).text().take(240) }
        ?.takeIf(String::isNotBlank)
    error(if (detail == null) "Calibre-Web couldn’t save the Folio custom field (HTTP $code)."
        else "Calibre-Web couldn’t save the Folio custom field: $detail")
}

/** Calibre-Web's metadata editor uses a form login, a session cookie and a CSRF token. */
internal class CalibreMetadata(private val base: URI, private val server: CalibreWebServer) {
    private val cookies = CookieManager(null, CookiePolicy.ACCEPT_ORIGINAL_SERVER)
    private var signedIn = false

    data class Field(val bookId: Int, val name: String, val csrf: String, val value: String)

    fun field(bookId: Int): Field {
        if (!signedIn) login()
        val path = "admin/book/$bookId"
        val initial = request(path)
        val response = if (initial.code in 300..399) {
            login()
            request(path)
        } else initial
        check(response.code != 403) { "Your Calibre-Web account needs Edit metadata permission." }
        check(response.code == 200) { "Calibre-Web couldn’t open the metadata for this book (HTTP ${response.code})." }
        val form = Jsoup.parse(response.body).selectFirst("form#book_edit_frm")
            ?: error("Calibre-Web didn’t return its metadata editor.")
        val column = server.syncColumn.orEmpty()
        fun normalize(value: String) = value.trim().removePrefix("#").replace('_', ' ').lowercase()
        val names = form.select("label[for^=custom_column_]")
            .filter { normalize(it.text()) == normalize(column) }
        val name = names.singleOrNull()?.attr("for")?.takeIf { it.matches(Regex("custom_column_\\d+")) }
            ?: error("Couldn’t find the “$column” custom column in Calibre-Web. Check its display name in Server settings.")
        val field = form.selectFirst("textarea[name=$name]")
            ?: error("The Folio custom column must be a long-text field.")
        val value = field.`val`().trim()
        val unwrapped = if (value.startsWith('<')) Jsoup.parseBodyFragment(value).text() else value
        return Field(bookId, name, csrf(form), unwrapped.takeIf { metadataToken.matches(it) } ?: value)
    }

    fun write(field: Field, value: String) {
        val latest = field(field.bookId)
        if (latest != field.copy(csrf = latest.csrf)) {
            throw IOException("This book’s Calibre-Web metadata changed during sync.")
        }
        val payload = JSONObject().put("pk", JSONArray().put(field.bookId)).put("value", value)
        val response = request("ajax/editbooks/${field.name}", payload.toString(), "application/json", latest.csrf)
        checkCalibreMetadataWrite(response.code, response.body)
        check(field(field.bookId).value == value) { "Calibre-Web didn’t preserve the Folio data after saving." }
    }

    fun setRead(field: Field, read: Boolean) {
        if (readStatus(field.bookId) == read) return
        val payload = JSONObject().put("pk", JSONArray().put(field.bookId)).put("value", if (read) "True" else "False")
        val response = request("ajax/editbooks/read_status", payload.toString(), "application/json", field.csrf)
        check(response.code == 200 && runCatching { JSONObject(response.body).optBoolean("success", true) }
            .getOrDefault(false)) {
            "Calibre-Web couldn’t update this book’s Read status (HTTP ${response.code})."
        }
        check(readStatus(field.bookId) == read) {
            "Calibre-Web didn’t confirm this book’s Read status."
        }
    }

    private fun readStatus(bookId: Int): Boolean {
        val detail = request("book/$bookId")
        val checkbox = if (detail.code == 200) Jsoup.parse(detail.body)
            .selectFirst("#have_read_form #have_read_cb") else null
        return checkNotNull(checkbox) { "Calibre-Web didn’t provide this book’s Read status." }.hasAttr("checked")
    }

    private fun login() {
        val page = request("login")
        check(page.code == 200) { "Calibre-Web’s sign-in page is unavailable (HTTP ${page.code})." }
        val token = csrf(Jsoup.parse(page.body))
        val credentials = mapOf("username" to server.username, "password" to requireNotNull(server.password),
            "csrf_token" to token)
        val body = credentials.entries.joinToString("&") { (key, value) ->
            "$key=${URLEncoder.encode(value, "UTF-8")}"
        }
        val result = request("login", body, "application/x-www-form-urlencoded")
        check(result.code in 300..399) {
            "Calibre-Web metadata sign-in failed (HTTP ${result.code}). Check the saved account."
        }
        signedIn = true
    }

    private fun csrf(page: org.jsoup.nodes.Element): String =
        page.selectFirst("input[name=csrf_token]")?.attr("value")?.takeIf(String::isNotEmpty)
            ?: error("Calibre-Web didn’t provide a metadata security token.")

    private data class Response(val code: Int, val body: String)

    private fun request(path: String, body: String? = null, type: String? = null, csrf: String? = null): Response {
        val url = base.resolve(path)
        check(sameServer(base, url) && (url.scheme == "https" || (url.scheme == "http" && server.allowHttpSignIn)))
        val connection = url.toURL().openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 8_000
            connection.readTimeout = 15_000
            cookies.get(url, emptyMap()).forEach { (key, values) ->
                connection.setRequestProperty(key, values.joinToString("; "))
            }
            if (body != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", type)
                connection.setRequestProperty("Referer", url.toString())
                csrf?.let { connection.setRequestProperty("X-CSRFToken", it) }
                val bytes = body.toByteArray()
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }
            val code = connection.responseCode
            cookies.put(url, connection.headerFields)
            if (code >= 500 || code == 429) throw IOException("Calibre-Web is temporarily unavailable (HTTP $code).")
            if (code != 200) return Response(code, "")
            val result = ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    check(result.size() + count <= 4 * 1024 * 1024) { "This Calibre-Web page is too large." }
                    result.write(buffer, 0, count)
                }
            }
            return Response(code, result.toString("UTF-8"))
        } finally {
            connection.disconnect()
        }
    }
}
