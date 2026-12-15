package app.folio.reader

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal class BookStorage(private val context: Context) {
    private val prefs = context.getSharedPreferences("books", Context.MODE_PRIVATE)
    private val folder get() = File(context.filesDir, "books").apply { mkdirs() }

    fun select(book: Book) {
        prefs.edit().putString("lastBook", book.id).apply()
    }

    suspend fun restore(): Book? = prefs.getString("lastBook", null)?.let { id ->
        if (id == sampleBook.id) sampleBook else openBook(context, Uri.fromFile(File(folder, "$id.epub")), id)
    }

    fun position(book: Book): BookPosition = prefs.getString("position:${book.id}", null)
        ?.split(':')?.takeIf { it.size == 4 }?.let {
            BookPosition(it[0].toIntOrNull() ?: 0, it[1].toIntOrNull() ?: 0,
                (it[2].toLongOrNull() ?: 0).coerceAtLeast(0), it[3] == "true")
        } ?: BookPosition()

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
            book
        } finally {
            temp.delete()
        }
    }
}
