package app.folio.reader

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.core.content.edit
import java.io.File
import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.readium.r2.shared.publication.Locator

internal data class LibraryBook(
    val id: String,
    val title: String,
    val author: String,
    val chapters: Int,
    val position: BookPosition?,
    val origin: BookOrigin,
)

internal enum class BookOrigin(val label: String) {
    LocalFile("Local file"),
    CalibreWeb("Calibre-Web"),
    Sample("Sample book"),
    Unknown("Source unknown"),
}

internal class BookStorage(private val context: Context) {
    private val prefs = context.getSharedPreferences("books", Context.MODE_PRIVATE)
    private val pronunciations = PronunciationStore(context)
    private val folder get() = File(context.filesDir, "books").apply { mkdirs() }
    private val hash = Regex("[a-f0-9]{64}")

    fun select(book: Book) {
        prefs.edit().putString("lastBook", book.id)
            .putLong("opened:${book.id}", System.currentTimeMillis()).apply()
        NarrationPreparation.schedule(context)
        syncChanged(book.id)
    }

    fun selectedBookId(): String? = prefs.getString("lastBook", null)

    suspend fun restore(pruneCachedAudio: Boolean = true): Book? {
        if (pruneCachedAudio) pruneAudio()
        return libraryChanges.withLock {
            val id = selectedBookId() ?: return@withLock null
            if (id != sampleBook.id && !hasEpub(id)) {
                prefs.edit().remove("lastBook").apply()
                return@withLock null
            }
            openSaved(id)
        }
    }

    suspend fun openSaved(id: String): Book = withContext(Dispatchers.IO) {
        if (id == sampleBook.id) return@withContext sampleBook
        openBook(context, savedEpub(id), id).also(::index)
    }

    fun savedEpub(id: String): Uri {
        require(hash.matches(id))
        return Uri.fromFile(File(folder, "$id.epub"))
    }

    fun readingLocation(id: String): Locator? {
        val saved = prefs.getString("readingLocation:$id", null) ?: return null
        return runCatching { Locator.fromJSON(JSONObject(saved)) }.getOrNull()
    }

    fun saveReadingLocation(id: String, locator: Locator) {
        if (!hasEpub(id)) return
        prefs.edit().putString("readingLocation:$id", locator.toJSON().toString()).apply()
        syncChanged(id)
    }

    suspend fun matchNarrationPosition(book: Book, locator: Locator): BookPosition? = withContext(Dispatchers.IO) {
        try {
            val publication = openEpubPublication(context, savedEpub(book.id), OfflineEpubClient)
            try {
                publication.matchNarrationPosition(book, locator)
            } finally {
                publication.close()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            android.util.Log.w("Folio", "Could not match an ebook bookmark to narration", failure)
            null
        }
    }

    private fun ebookBookmarks(id: String): List<EbookBookmark> {
        val saved = prefs.getString("ebookBookmarks:$id", null) ?: return emptyList()
        val entries = runCatching { JSONArray(saved) }.getOrNull() ?: return emptyList()
        return (0 until entries.length()).mapNotNull { index ->
            val entry = entries.optJSONObject(index) ?: return@mapNotNull null
            val bookmarkId = entry.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val locator = Locator.fromJSON(entry.optJSONObject("locator")) ?: return@mapNotNull null
            EbookBookmark(bookmarkId, locator, entry.optString("note"), entry.optLong("createdAt"))
        }
    }

    fun hasListeningBookmarks(id: String): Boolean = prefs.getString("bookmarks:$id", null)?.let {
        runCatching { JSONArray(it).length() > 0 }.getOrDefault(false)
    } ?: false

    fun sharedBookmarks(id: String, book: Book?): List<SharedBookmark> {
        val listening = book?.let(::savedBookmarks).orEmpty().map {
            SharedBookmark(it.id, BookmarkTarget.Listening(it.bookmark), it.bookmark.note, it.createdAt)
        }
        val reading = ebookBookmarks(id).map {
            SharedBookmark(it.id, BookmarkTarget.Reading(it.locator), it.note, it.createdAt)
        }
        return (listening + reading).sortedBy { it.createdAt }
    }

    fun addSharedBookmark(id: String, book: Book?, target: BookmarkTarget, note: String) {
        when (target) {
            is BookmarkTarget.Listening -> addBookmark(requireNotNull(book), target.bookmark.copy(note = note))
            is BookmarkTarget.Reading -> {
                val entry = EbookBookmark(UUID.randomUUID().toString(), target.locator, note, System.currentTimeMillis())
                writeEbookBookmarks(id, ebookBookmarks(id) + entry)
            }
        }
    }

    fun updateSharedBookmarkNote(id: String, book: Book?, bookmark: SharedBookmark, note: String) {
        when (bookmark.target) {
            is BookmarkTarget.Listening -> updateBookmarkNote(requireNotNull(book), bookmark.id, note)
            is BookmarkTarget.Reading -> writeEbookBookmarks(id, ebookBookmarks(id).map {
                if (it.id == bookmark.id) it.copy(note = note) else it
            })
        }
    }

    fun removeSharedBookmark(id: String, book: Book?, bookmark: SharedBookmark) {
        when (bookmark.target) {
            is BookmarkTarget.Listening -> removeBookmark(requireNotNull(book), bookmark.id)
            is BookmarkTarget.Reading -> writeEbookBookmarks(id, ebookBookmarks(id).filterNot { it.id == bookmark.id })
        }
    }

    private fun writeEbookBookmarks(id: String, bookmarks: List<EbookBookmark>) {
        if (!hasEpub(id)) return
        val saved = JSONArray()
        for (bookmark in bookmarks) {
            saved.put(JSONObject().put("id", bookmark.id).put("locator", bookmark.locator.toJSON())
                .put("createdAt", bookmark.createdAt)
                .put("note", bookmark.note))
        }
        prefs.edit().putString("ebookBookmarks:$id", saved.toString()).apply()
        syncChanged(id)
    }

    suspend fun clearAudio(id: String) {
        require(id == sampleBook.id || hash.matches(id))
        ListeningRoom.clearAudio(context.applicationContext, id)
    }

    suspend fun removeFromLibrary(id: String) {
        val sample = id == sampleBook.id
        require(sample || hash.matches(id))
        libraryChanges.withLock {
            ListeningRoom.clearAudio(context.applicationContext, id) {
                if (!sample) withContext(Dispatchers.IO) {
                    val epub = File(folder, "$id.epub")
                    check(epub.delete() || !epub.exists()) { "Could not remove the saved EPUB." }
                }
                if (!sample) CalibreSync.forgetLocalBook(context, id)
                ListeningRoom.unselect(context.applicationContext, id)
                prefs.edit {
                    if (prefs.getString("lastBook", null) == id) remove("lastBook")
                    for (key in prefs.all.keys) {
                        if (key.endsWith(":$id")) remove(key)
                    }
                }
                pronunciations.saveSynced(id, emptyList())
            }
        }
    }

    private suspend fun pruneAudio() {
        val booksFolder = File(context.filesDir, "books")
        val cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(30)
        Narrator.pruneAudio(context) { audio ->
            val id = audio.name
            val exists = id == sampleBook.id || (hash.matches(id) && File(booksFolder, "$id.epub").isFile)
            id != ListeningRoom.book.value?.id &&
                (!exists || prefs.getLong("listened:$id", audio.lastModified()) <= cutoff)
        }
    }

    suspend fun library(): List<LibraryBook> = libraryChanges.withLock { readLibrary() }

    private suspend fun readLibrary(): List<LibraryBook> = withContext(Dispatchers.IO) {
        pruneAudio()
        val linkedEpubIds = CalibreSync.linkedEpubIds(context)
        val epubBooks = folder.listFiles().orEmpty()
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
                val bookmark = savedPosition(id)
                val origin = savedOrigin(id) ?: if (id in linkedEpubIds) BookOrigin.CalibreWeb else BookOrigin.Unknown
                if (metadata != null) {
                    LibraryBook(id, metadata.optString("title"), metadata.optString("author"),
                        metadata.optInt("chapters"), bookmark, origin)
                } else {
                    // Populate the index for EPUBs imported by older versions.
                    try {
                        val book = openSaved(id)
                        LibraryBook(id, book.title, book.author, book.chapters.size, bookmark, origin)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        android.util.Log.w("Folio", "Could not index a saved EPUB", failure)
                        LibraryBook(id, "Unreadable EPUB", "This offline copy could not be opened.", 0, bookmark, origin)
                    }
                }
            }
        if (prefs.contains("opened:${sampleBook.id}")) {
            epubBooks + LibraryBook(sampleBook.id, sampleBook.title, sampleBook.author,
                sampleBook.chapters.size, savedPosition(sampleBook.id), BookOrigin.Sample)
        } else epubBooks
    }

    private fun savedOrigin(id: String): BookOrigin? {
        val saved = prefs.getString("origin:$id", null)
        return BookOrigin.entries.firstOrNull { it.name == saved }
    }

    private fun index(book: Book) {
        val json = JSONObject().put("title", book.title).put("author", book.author).put("chapters", book.chapters.size)
        prefs.edit().putString("metadata:${book.id}", json.toString()).apply()
    }

    fun savedPosition(id: String): BookPosition? = prefs.getString("position:$id", null)
        ?.split(':')?.takeIf { it.size == 4 }?.let {
            BookPosition(it[0].toIntOrNull() ?: 0, it[1].toIntOrNull() ?: 0,
                (it[2].toLongOrNull() ?: 0).coerceAtLeast(0), it[3] == "true")
        }

    fun position(book: Book): BookPosition = savedPosition(book.id) ?: BookPosition()

    fun bookmarks(book: Book): List<BookBookmark> = savedBookmarks(book).map { it.bookmark }

    fun savedBookmarks(book: Book): List<SavedBookmark> {
        val stored = prefs.getString("bookmarks:${book.id}", null)?.let(::JSONArray) ?: return emptyList()
        return List(stored.length()) { index ->
            val entry = stored.getJSONObject(index)
            val id = entry.optString("id").ifEmpty { "legacy:$index" }
            SavedBookmark(id, BookBookmark.decode(entry, book), entry.optLong("createdAt"))
        }
    }

    fun captureBookmark(book: Book): BookBookmark {
        ListeningRoom.service?.captureBookmark(book.id)?.let { return it }
        val saved = position(book)
        val position = book.timeline.position(book.timeline.index(saved)).copy(offsetMs = saved.offsetMs)
        return BookBookmark.capture(book, position, voice(book).id, 0f.takeIf { position.offsetMs == 0L })
    }

    fun addBookmark(book: Book, bookmark: BookBookmark) {
        val entry = SavedBookmark(UUID.randomUUID().toString(), bookmark, System.currentTimeMillis())
        prefs.edit().putBookmarks(book, savedBookmarks(book) + entry).apply()
        syncChanged(book.id)
    }

    fun updateBookmarkNote(book: Book, id: String, note: String) {
        val updated = savedBookmarks(book).map {
            if (it.id == id) it.copy(bookmark = it.bookmark.copy(note = note)) else it
        }
        prefs.edit().putBookmarks(book, updated).apply()
        syncChanged(book.id)
    }

    fun removeBookmark(book: Book, id: String) {
        prefs.edit().putBookmarks(book, savedBookmarks(book).filterNot { it.id == id }).apply()
        syncChanged(book.id)
    }

    private fun SharedPreferences.Editor.putBookmarks(book: Book, bookmarks: List<SavedBookmark>): SharedPreferences.Editor {
        val json = JSONArray()
        // Pin IDs on every write so removing an older entry cannot shift the IDs of legacy bookmarks.
        for (entry in bookmarks) json.put(entry.bookmark.toJson().put("id", entry.id).put("createdAt", entry.createdAt))
        return putString("bookmarks:${book.id}", json.toString())
    }

    fun hasBookmarkReturn(book: Book): Boolean = prefs.contains("bookmarkReturn:${book.id}")

    fun bookmarkReturn(book: Book): BookmarkReturnPoint? {
        val json = prefs.getString("bookmarkReturn:${book.id}", null)?.let(::JSONObject) ?: return null
        val position = json.bookPosition(book) ?: return null
        return BookmarkReturnPoint(position, json.getString("voiceId"))
    }

    fun rememberBookmarkReturn(book: Book, position: BookPosition, voice: NarrationVoice) {
        if (hasBookmarkReturn(book)) return
        val point = position.toJson().put("voiceId", voice.id)
        prefs.edit().putString("bookmarkReturn:${book.id}", point.toString()).apply()
    }

    fun completeBookmarkReturn(book: Book, position: BookPosition) {
        prefs.edit().putString("position:${book.id}", position.serialized())
            .remove("bookmarkReturn:${book.id}").apply()
        syncChanged(book.id)
    }

    fun requestVoice(book: Book, voice: NarrationVoice) {
        prefs.edit().putString("requestedVoice:${book.id}", voice.id).apply()
        syncChanged(book.id)
    }

    fun voice(book: Book): NarrationVoice =
        narrationVoice(prefs.getString("voice:${book.id}", null)) ?: heartVoice

    fun requestedVoice(book: Book): NarrationVoice? =
        narrationVoice(prefs.getString("requestedVoice:${book.id}", null))

    fun favoriteVoiceIds(): Set<String> = prefs.getStringSet("favoriteVoices", emptySet()).orEmpty().toSet()

    fun setVoiceFavorite(voice: NarrationVoice, favorite: Boolean): Set<String> {
        val ids = favoriteVoiceIds()
        val updated = if (favorite) ids + voice.id else ids - voice.id
        saveFavoriteVoiceIds(updated)
        return updated
    }

    fun saveFavoriteVoiceIds(ids: Set<String>) {
        prefs.edit().putStringSet("favoriteVoices", ids).apply()
    }

    fun availableVoice(book: Book): NarrationVoice {
        val chosen = requestedVoice(book) ?: voice(book)
        return if (!chosen.downloadable || ModelDownloads.isInstalled(context)) chosen else {
            voice(book).takeUnless { it.downloadable } ?: heartVoice
        }
    }

    fun saveVoice(book: Book, voice: NarrationVoice, position: BookPosition) {
        prefs.edit().putString("voice:${book.id}", voice.id)
            .putString("position:${book.id}", position.serialized()).apply()
        syncChanged(book.id)
    }

    fun forgetDownloadedVoices() {
        val edit = prefs.edit()
        for ((key, value) in prefs.all) {
            if (value !is String || !value.startsWith("supertonic:")) continue
            if (key.startsWith("requestedVoice:")) edit.remove(key)
            if (key.startsWith("voice:")) {
                val id = key.removePrefix("voice:")
                edit.remove(key)
                savedPosition(id)?.let { edit.putString("position:$id", it.copy(offsetMs = 0).serialized()) }
            }
        }
        edit.apply()
    }

    fun speed(book: Book): Float = prefs.getFloat("speed:${book.id}", DEFAULT_PLAYBACK_SPEED)

    fun exportProgress(book: Book): String {
        ListeningRoom.service?.savePosition(book.id)
        val positionVoice = voice(book)
        return BookProgress(position(book), requestedVoice(book) ?: positionVoice, positionVoice, speed(book),
            bookmarks(book)).toJson(book)
    }

    /** Apply the selected fields together and report whether the imported narrator needs a download. */
    fun importProgress(book: Book, progress: BookProgress, options: ProgressImportOptions): Boolean {
        val service = ListeningRoom.service
        val reloadPosition = options.position || options.voice
        if (options.voice && !options.position) service?.savePosition(book.id)
        val needsDownload = options.voice && progress.voice.downloadable && !ModelDownloads.isInstalled(context)
        val edit = prefs.edit()
        if (reloadPosition) {
            val position = if (options.position) progress.position else position(book)
            val positionVoice = if (options.position) progress.positionVoice else voice(book)
            val narrator = when {
                !options.voice -> voice(book)
                !needsDownload -> progress.voice
                !positionVoice.downloadable -> positionVoice
                else -> heartVoice
            }
            val adjusted = if (narrator == positionVoice) position else position.copy(offsetMs = 0)
            edit.putString("position:${book.id}", adjusted.serialized())
            if (options.voice) {
                edit.putString("voice:${book.id}", narrator.id)
                    .putString("requestedVoice:${book.id}", progress.voice.id)
            }
        }
        if (options.speed) edit.putFloat("speed:${book.id}", progress.speed)
        if (options.bookmarks) {
            val saved = savedBookmarks(book)
            val seen = saved.mapTo(mutableSetOf()) { it.bookmark }
            val added = progress.bookmarks.filter { seen.add(it) }
                .map { SavedBookmark(UUID.randomUUID().toString(), it, System.currentTimeMillis()) }
            edit.putBookmarks(book, saved + added)
        }
        edit.apply()
        syncChanged(book.id)
        if (reloadPosition) service?.reloadProgress(book.id)
        else if (options.speed) service?.reloadSpeed(book.id)
        return needsDownload
    }

    fun saveSpeed(book: Book, speed: Float) {
        prefs.edit().putFloat("speed:${book.id}", speed).apply()
        syncChanged(book.id)
    }

    fun recordListening(book: Book, now: Long) {
        prefs.edit().putLong("listened:${book.id}", now).apply()
    }

    fun save(book: Book, position: BookPosition) {
        val id = book.id
        val wasAtEnd = savedPosition(id)?.finished == true
        // Preserve completions saved by older versions when playback starts again.
        val finished = (position.finished && !wasAtEnd) || (wasAtEnd && prefs.getString("syncReadingStatus:$id", null) == null)
        prefs.edit {
            putString("position:$id", position.serialized())
            if (finished) putString("syncReadingStatus:$id", "finished")
        }
    }

    fun isFinished(id: String): Boolean = when (prefs.getString("syncReadingStatus:$id", null)) {
        "finished" -> true
        "unfinished" -> false
        else -> savedPosition(id)?.finished == true
    }

    fun setFinished(id: String, finished: Boolean) {
        val status = if (finished) "finished" else "unfinished"
        if (prefs.getString("syncReadingStatus:$id", null) == status) return
        prefs.edit { putString("syncReadingStatus:$id", status) }
        syncChanged(id)
    }

    fun observeFinished(id: String, onChanged: (Boolean) -> Unit): AutoCloseable {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == "syncReadingStatus:$id" || key == "position:$id") onChanged(isFinished(id))
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onChanged(isFinished(id))
        return AutoCloseable { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    fun syncChanged(id: String) = CalibreSync.schedule(context, id)

    fun hasEpub(id: String): Boolean = hash.matches(id) && File(folder, "$id.epub").isFile

    fun syncSnapshot(id: String): JSONObject {
        val saved = prefs.all
        val state = JSONObject()
        if ("opened:$id" in saved) state.put("opened", true)
        (saved["syncReadingStatus:$id"] as? String)?.let { state.put("readingStatus", it) }
        val listening = JSONObject()
        for (key in listOf("position", "voice", "requestedVoice")) {
            (saved["$key:$id"] as? String)?.let { listening.put(key, it) }
        }
        if (listening.length() > 0) state.put("listening", listening)
        (saved["speed:$id"] as? Float)?.let { state.put("speed", it.toString()) }
        for (key in listOf("readingLocation", "bookmarks", "ebookBookmarks")) {
            (saved["$key:$id"] as? String)?.let { state.put(key, it) }
        }
        val rules = pronunciations.snapshot(id)
        if (rules.length() > 0) state.put("pronunciations", rules)
        return state
    }

    fun applySyncSnapshot(book: Book, before: JSONObject, state: JSONObject) {
        val id = book.id
        val edit = prefs.edit()
        if (!before.optBoolean("opened") && state.optBoolean("opened")) {
            edit.putLong("opened:$id", System.currentTimeMillis())
        }
        if (!sameSyncValue(before.opt("readingStatus"), state.opt("readingStatus"))) {
            val status = state.opt("readingStatus") as? String
            require(status == null || status == "finished" || status == "unfinished") { "The synced reading status isn’t valid." }
            edit.putString("syncReadingStatus:$id", status)
        }
        for (key in listOf("readingLocation", "bookmarks", "ebookBookmarks")) {
            if (!sameSyncValue(before.opt(key), state.opt(key))) {
                val value = state.opt(key) as? String
                val valid = value?.let {
                    if (key == "readingLocation") Locator.fromJSON(JSONObject(it)) != null
                    else {
                        val array = JSONArray(it)
                        (0 until array.length()).all { index ->
                            val entry = array.getJSONObject(index)
                            if (key == "bookmarks") {
                                BookBookmark.decode(entry, book)
                                true
                            } else Locator.fromJSON(entry.optJSONObject("locator")) != null
                        }
                    }
                } ?: true
                require(valid) { "The synced reading location or bookmarks aren’t valid." }
                edit.putString("$key:$id", value)
            }
        }
        if (!sameSyncValue(before.opt("listening"), state.opt("listening"))) {
            val listening = state.optJSONObject("listening")
            val position = listening?.optString("position")?.takeIf(String::isNotEmpty)
            if (position != null) {
                val parts = position.split(':')
                require(parts.size == 4 && JSONObject().put("chapter", parts[0].toInt())
                    .put("passage", parts[1].toInt()).put("offsetMs", parts[2].toLong())
                    .put("finished", parts[3].toBooleanStrict()).bookPosition(book) != null) {
                    "The synced listening position isn’t valid."
                }
            }
            edit.putString("position:$id", position)
            for (key in listOf("voice", "requestedVoice")) {
                val value = listening?.optString(key)?.takeIf(String::isNotEmpty)
                require(value == null || narrationVoice(value) != null) { "The synced narrator isn’t supported." }
                edit.putString("$key:$id", value)
            }
        }
        if (!sameSyncValue(before.opt("speed"), state.opt("speed"))) {
            if (state.has("speed")) {
                val value = state.getString("speed").toFloat()
                require(value in MIN_PLAYBACK_SPEED..MAX_PLAYBACK_SPEED)
                edit.putFloat("speed:$id", value)
            } else edit.remove("speed:$id")
        }
        val rules = if (sameSyncValue(before.opt("pronunciations"), state.opt("pronunciations"))) null
            else pronunciations.decode(state.optJSONObject("pronunciations") ?: JSONObject())
        edit.apply()
        if (rules != null) pronunciations.saveSynced(id, rules)
    }

    private fun BookPosition.serialized() = "$chapter:$passage:$offsetMs:$finished"

    suspend fun import(uri: Uri): Book = import {
        context.contentResolver.openInputStream(uri) ?: error("This file could not be read.")
    }

    suspend fun import(
        origin: BookOrigin = BookOrigin.LocalFile,
        stream: suspend () -> InputStream,
    ): Book = withContext(Dispatchers.IO) {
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
            libraryChanges.withLock {
                val alreadySaved = saved.isFile
                val book = openBook(context, Uri.fromFile(if (alreadySaved) saved else temp), id)
                check(alreadySaved || temp.renameTo(saved)) { "Folio could not save this EPUB." }
                if (!alreadySaved || savedOrigin(id) == null) {
                    val knownOrigin = if (alreadySaved && id in CalibreSync.linkedEpubIds(context)) {
                        BookOrigin.CalibreWeb
                    } else origin
                    prefs.edit { putString("origin:$id", knownOrigin.name) }
                }
                index(book)
                book
            }
        } finally {
            temp.delete()
        }
    }

    private companion object {
        val libraryChanges = Mutex()
    }
}
