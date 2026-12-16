package app.folio.reader

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal data class LibraryBook(
    val id: String,
    val title: String,
    val author: String,
    val chapters: Int,
    val position: BookPosition?,
)

internal class BookStorage(private val context: Context) {
    private val prefs = context.getSharedPreferences("books", Context.MODE_PRIVATE)
    private val folder get() = File(context.filesDir, "books").apply { mkdirs() }
    private val hash = Regex("[a-f0-9]{64}")

    fun select(book: Book) {
        prefs.edit().putString("lastBook", book.id)
            .putLong("opened:${book.id}", System.currentTimeMillis()).apply()
    }

    suspend fun restore(): Book? = prefs.getString("lastBook", null)?.let { id ->
        if (id == sampleBook.id) sampleBook else openSaved(id)
    }

    suspend fun openSaved(id: String): Book = withContext(Dispatchers.IO) {
        require(hash.matches(id))
        openBook(context, Uri.fromFile(File(folder, "$id.epub")), id).also(::index)
    }

    suspend fun library(): List<LibraryBook> = withContext(Dispatchers.IO) {
        folder.listFiles().orEmpty()
            .filter { it.isFile && it.extension == "epub" && hash.matches(it.nameWithoutExtension) }
            .sortedByDescending { prefs.getLong("opened:${it.nameWithoutExtension}", it.lastModified()) }
            .map { file ->
                currentCoroutineContext().ensureActive()
                val id = file.nameWithoutExtension
                val metadata = try {
                    prefs.getString("metadata:$id", null)?.let(::JSONObject)
                } catch (_: org.json.JSONException) {
                    null
                }
                val bookmark = bookmark(id)
                if (metadata != null) {
                    LibraryBook(id, metadata.optString("title"), metadata.optString("author"), metadata.optInt("chapters"), bookmark)
                } else {
                    // Populate the index for EPUBs imported by older versions.
                    try {
                        val book = openSaved(id)
                        LibraryBook(id, book.title, book.author, book.chapters.size, bookmark)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        android.util.Log.w("Folio", "Could not index a saved EPUB", failure)
                        LibraryBook(id, "Unreadable EPUB", "This offline copy could not be opened.", 0, bookmark)
                    }
                }
            }
    }

    private fun index(book: Book) {
        val json = JSONObject().put("title", book.title).put("author", book.author).put("chapters", book.chapters.size)
        prefs.edit().putString("metadata:${book.id}", json.toString()).apply()
    }

    private fun bookmark(id: String): BookPosition? = prefs.getString("position:$id", null)
        ?.split(':')?.takeIf { it.size == 4 }?.let {
            BookPosition(it[0].toIntOrNull() ?: 0, it[1].toIntOrNull() ?: 0,
                (it[2].toLongOrNull() ?: 0).coerceAtLeast(0), it[3] == "true")
        }

    fun position(book: Book): BookPosition = bookmark(book.id) ?: BookPosition()

    fun save(book: Book, position: BookPosition) {
        val value = "${position.chapter}:${position.passage}:${position.offsetMs}:${position.finished}"
        prefs.edit().putString("position:${book.id}", value).apply()
    }

    suspend fun import(uri: Uri): Book = import {
        context.contentResolver.openInputStream(uri) ?: error("This file could not be read.")
    }

    suspend fun import(stream: suspend () -> InputStream): Book = withContext(Dispatchers.IO) {
        val temp = File.createTempFile("import-", ".epub", folder)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            DigestInputStream(stream(), digest).use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val size = input.read(buffer)
                        if (size < 0) break
                        total += size
                        check(total <= 200L * 1024 * 1024) { "This EPUB exceeds Folio’s 200 MB import limit." }
                        output.write(buffer, 0, size)
                    }
                }
            }
            val id = digest.digest().joinToString("") { "%02x".format(it) }
            val saved = File(folder, "$id.epub")
            val book = openBook(context, Uri.fromFile(if (saved.isFile) saved else temp), id)
            check(saved.isFile || temp.renameTo(saved)) { "Folio could not save this EPUB." }
            index(book)
            book
        } finally {
            temp.delete()
        }
    }
}
