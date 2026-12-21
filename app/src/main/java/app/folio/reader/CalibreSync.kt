package app.folio.reader

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.io.IOException
import java.net.URI
import java.util.Locale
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

internal fun sameSyncValue(left: Any?, right: Any?): Boolean =
    if (left is JSONObject && right is JSONObject) {
        left.length() == right.length() && left.keys().asSequence().all { sameSyncValue(left.opt(it), right.opt(it)) }
    } else left == right

/** Independently edited fields survive a sync; a concurrent edit to the same field keeps the server value. */
internal fun mergeFolioState(local: JSONObject, remote: JSONObject, localBase: JSONObject, remoteBase: JSONObject): JSONObject =
    mergeFields(local, remote, localBase, remoteBase) { key, ours, theirs ->
        when (key) {
            "pronunciations" -> mergeFields(
                ours as? JSONObject ?: JSONObject(), theirs as? JSONObject ?: JSONObject(),
                localBase.optJSONObject(key) ?: JSONObject(), remoteBase.optJSONObject(key) ?: JSONObject()
            ).takeIf { it.length() > 0 }
            "bookmarks", "ebookBookmarks" -> {
                val entries = mergeFields(bookmarksById(ours), bookmarksById(theirs),
                    bookmarksById(localBase.opt(key)), bookmarksById(remoteBase.opt(key)))
                JSONArray(entries.keys().asSequence().map(entries::get).toList()).toString()
            }
            else -> theirs
        }
    }

private fun mergeFields(
    local: JSONObject,
    remote: JSONObject,
    localBase: JSONObject,
    remoteBase: JSONObject,
    conflict: (String, Any?, Any?) -> Any? = { _, _, theirs -> theirs },
): JSONObject {
    val merged = JSONObject()
    for (key in (local.keys().asSequence() + remote.keys().asSequence()).distinct()) {
        val ours = local.opt(key)
        val theirs = remote.opt(key)
        val value = when {
            sameSyncValue(ours, localBase.opt(key)) -> theirs
            sameSyncValue(theirs, remoteBase.opt(key)) -> ours
            else -> conflict(key, ours, theirs)
        }
        if (value != null) merged.put(key, value)
    }
    return merged
}

private fun bookmarksById(value: Any?): JSONObject = JSONObject().apply {
    val entries = JSONArray(value as? String ?: "[]")
    for (index in 0 until entries.length()) {
        val entry = entries.getJSONObject(index)
        put(entry.optString("id").ifBlank { "legacy:$index" }, entry)
    }
}

internal class CalibreSync(context: Context) {
    private val context = context.applicationContext
    private val settings = CalibreWebSettings(this.context)
    private val books = BookStorage(this.context)
    private val pronunciations = PronunciationStore(this.context)
    private val prefs = preferences(this.context)
    private val server = settings.load()?.takeIf { it.syncColumn != null && it.password != null }
    private val source = server?.source()
    private val scope = source?.base?.toString() + "\n" + server?.username?.lowercase(Locale.ROOT) + "\n" + server?.syncColumn

    val enabled: Boolean get() = source != null

    data class Status(val lastSuccess: Long, val error: String?)

    fun linkedBookId(epubId: String): Int? = prefs.getInt(linkKey(epubId), 0).takeIf { it > 0 }

    fun bookPage(id: Int): URI = requireNotNull(source).base.resolve("book/$id")

    fun status(epubId: String?): Status =
        Status(prefs.getLong(successKey(epubId), 0), prefs.getString(errorKey(epubId), null))

    fun observeStatus(onChanged: () -> Unit): AutoCloseable {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key.startsWith(errorKey("")) || key.startsWith(successKey("")) ||
                key.startsWith(linkKey(""))) onChanged()
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        return AutoCloseable { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    suspend fun syncNow(book: Book?) {
        if (book != null && linkedBookId(book.id) != null) {
            attempt(book.id) {
                ListeningRoom.service?.savePosition(book.id)
                io { linkedBookId(book.id)?.let { syncBook(it, book.id, book) } }
            }
        }
        attempt(null) {
            if (!push(null)) schedule(context, null)
        }
    }

    private suspend fun attempt(epubId: String?, sync: suspend () -> Unit) {
        try {
            sync()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            rememberError(epubId, failure)
        }
    }

    data class RemoteBook(val entry: CatalogEntry, val id: Int, val data: JSONObject?) {
        val epubId: String? get() = data?.optJSONObject("book")?.optString("epub")?.takeIf(epubHash::matches)
        val inProgress: Boolean get() = epubId != null && data?.optJSONObject("book")?.optString("status") == "reading"
        val finished: Boolean get() = epubId != null && data?.optJSONObject("book")?.optString("status") == "finished"
    }

    suspend fun readingList(): List<RemoteBook> = io {
        val catalog = catalog()
        try {
            syncGlobal(catalog)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            rememberError(null, failure)
        }
        catalog.filter { it.inProgress || it.finished }
            .sortedByDescending { it.data?.optJSONObject("book")?.optLong("modified") }
    }

    suspend fun import(catalog: EbookSource, entry: CatalogEntry): Book {
        val book = books.import(BookOrigin.CalibreWeb) { catalog.download(entry) }
        if (catalog.root != source?.root) return book
        val id = source.bookId(entry) ?: return book
        // The normal catalog still opens the book if metadata sync is temporarily unavailable.
        attempt(book.id) {
            io {
                if (books.hasEpub(book.id)) {
                    prefs.edit { putInt(linkKey(book.id), id) }
                    syncBook(id, book.id, book)
                }
            }
        }
        return book
    }

    suspend fun open(remote: RemoteBook): Book {
        val catalog = requireNotNull(source)
        val epubId = requireNotNull(remote.epubId)
        val book = if (books.hasEpub(epubId)) books.openSaved(epubId)
            else books.import(BookOrigin.CalibreWeb) { catalog.download(remote.entry) }
        check(book.id == epubId) { "The EPUB on Calibre-Web changed. It can’t resume this saved position." }
        io {
            check(books.hasEpub(book.id)) { "This EPUB was removed from the offline library." }
            syncBook(remote.id, book.id, book, requireRemote = true)
            prefs.edit { putInt(linkKey(book.id), remote.id) }
        }
        return book
    }

    suspend fun markFinished(remote: RemoteBook) = io {
        val epubId = requireNotNull(remote.epubId)
        val client = metadata()
        val field = client.field(remote.id)
        val record = read(field)
        val current = record.getJSONObject("book")
        check(current.getString("epub") == epubId) { "The EPUB for this book changed." }
        // Keep this book in Continue reading if setting the native read flag fails.
        mirrorReadStatus(client, field, epubId, finished = true)
        current.getJSONObject("state").put("readingStatus", "finished")
        current.put("status", "finished").put("modified", System.currentTimeMillis())
        client.write(field, encodeFolioMetadata(record))
        withContext(Dispatchers.Main.immediate) {
            if (linkedBookId(epubId) == remote.id && books.hasEpub(epubId)) books.setFinished(epubId, finished = true)
        }
        remote.copy(data = record)
    }

    suspend fun push(epubId: String?): Boolean = io {
        if (epubId == null) syncGlobal(catalog())
        else if (!books.hasEpub(epubId)) true
        else linkedBookId(epubId)?.let { syncBook(it, epubId, null) } ?: true
    }

    fun rememberError(id: String?, error: Exception) {
        val message = if (error is IllegalStateException || error is IllegalArgumentException) error.message else null
        prefs.edit {
            putString(errorKey(id), message ?: "Couldn’t sync with Calibre-Web. Check the connection and server settings.")
        }
    }

    fun syncError(): String? = if (enabled) prefs.all.entries
        .firstNotNullOfOrNull { (key, value) -> (value as? String)?.takeIf { key.startsWith(errorKey("")) } }
        else null

    private suspend fun catalog(): List<RemoteBook> {
        val catalog = requireNotNull(source)
        var url = catalog.base.resolve("opds/books/letter/00")
        val visited = mutableSetOf<URI>()
        val results = mutableListOf<RemoteBook>()
        while (visited.add(url)) {
            val page = catalog.browse(url)
            for (entry in page.entries) {
                val id = catalog.bookId(entry) ?: continue
                val data = entry.folioData?.let { runCatching { decodeFolioMetadata(it) }.getOrNull() }
                results += RemoteBook(entry, id, data)
            }
            url = page.next ?: return results.distinctBy { it.id }
        }
        error("Calibre-Web returned a repeating catalog page.")
    }

    private suspend fun syncBook(id: Int, epubId: String, open: Book?, requireRemote: Boolean = false): Boolean {
        val client = metadata()
        val field = client.field(id)
        val record = read(field)
        val current = record.optJSONObject("book")
        check(!requireRemote || current != null) { "This book no longer has progress on Calibre-Web." }
        check(current == null || current.optString("epub") == epubId) {
            "The Folio data on this book belongs to another EPUB copy."
        }
        val remote = current?.getJSONObject("state") ?: JSONObject()
        val name = "book:$id:$epubId"
        val local = books.syncSnapshot(epubId)
        val merged = merge(name, local, remote)
        // Older clients recorded completion only in the listening position.
        if (!merged.has("readingStatus") && !remote.has("readingStatus") &&
            remote.optJSONObject("listening")?.optString("position")?.endsWith(":true") == true) {
            merged.put("readingStatus", "finished")
        }
        val finished = when (merged.optString("readingStatus")) {
            "finished" -> true
            "unfinished" -> false
            else -> merged.optJSONObject("listening")?.optString("position")?.endsWith(":true") == true
        }
        val status = if (finished) "finished" else "reading"
        if (!sameSyncValue(merged, remote) || (current != null && current.optString("status") != status)) {
            record.put("book", JSONObject().put("epub", epubId).put("state", merged)
                .put("status", status).put("modified", System.currentTimeMillis()))
            client.write(field, encodeFolioMetadata(record))
        }
        if (open != null) {
            withContext(Dispatchers.Main.immediate) {
                val now = books.syncSnapshot(epubId)
                val restored = mergeFolioState(merged, now, local, local)
                books.applySyncSnapshot(open, now, restored)
                rememberBase(name, merged, merged)
                val positionChanged = !sameSyncValue(now.opt("listening"), restored.opt("listening"))
                val speedChanged = !sameSyncValue(now.opt("speed"), restored.opt("speed"))
                if (positionChanged || speedChanged) {
                    ListeningRoom.refreshSavedPlayback(open, books, positionChanged)
                }
                if (!positionChanged && !sameSyncValue(now.opt("pronunciations"), restored.opt("pronunciations"))) {
                    ListeningRoom.service?.refreshPronunciations(epubId)
                }
            }
        } else rememberBase(name, local, merged)
        if (finished || merged.optString("readingStatus") == "unfinished") mirrorReadStatus(client, field, epubId, finished)
        recordSuccess(epubId)
        return open != null || sameSyncValue(local, books.syncSnapshot(epubId))
    }

    private fun mirrorReadStatus(client: CalibreMetadata, field: CalibreMetadata.Field, epubId: String, finished: Boolean) {
        if (server?.mirrorReadStatus != true) return
        val key = "nativeRead:$scope:$epubId"
        // Positive IDs record Read; negative IDs record Unread.
        val mirrored = if (finished) field.bookId else -field.bookId
        if (prefs.getInt(key, 0) == mirrored) return
        client.setRead(field, read = finished)
        prefs.edit { putInt(key, mirrored) }
    }

    private suspend fun syncGlobal(catalog: List<RemoteBook>): Boolean {
        val local = pronunciations.snapshot(null)
        val existing = catalog.filter { it.data?.has("globalPronunciations") == true }
            .maxWithOrNull(compareBy<RemoteBook> { it.data?.optLong("globalModified") ?: 0 }.thenBy { it.id })
        if (existing == null && local.length() == 0) {
            recordSuccess(null)
            return sameSyncValue(local, pronunciations.snapshot(null))
        }
        val anchor = existing ?: catalog.minByOrNull { it.id }
            ?: error("Add an EPUB to Calibre-Web before syncing all-books pronunciations.")
        val client = metadata()
        val field = client.field(anchor.id)
        val record = read(field)
        val remote = record.optJSONObject("globalPronunciations") ?: JSONObject()
        val name = "global"
        // The keys are individual words, so independent edits and removals are merged.
        val base = savedBase(name)
        val merged = mergeFields(local, remote, base?.optJSONObject("local") ?: JSONObject(),
            base?.optJSONObject("remote") ?: JSONObject())
        val rules = pronunciations.decode(merged)
        if (!sameSyncValue(merged, remote)) {
            record.put("globalPronunciations", merged).put("globalModified", System.currentTimeMillis())
            client.write(field, encodeFolioMetadata(record))
        }
        val updated = withContext(Dispatchers.Main.immediate) {
            val now = pronunciations.snapshot(null)
            val restored = mergeFields(merged, now, local, local)
            if (!sameSyncValue(restored, now)) {
                pronunciations.saveSynced(null, if (sameSyncValue(restored, merged)) rules else pronunciations.decode(restored))
                ListeningRoom.service?.refreshPronunciations(null)
            }
            rememberBase(name, merged, merged)
            sameSyncValue(restored, merged)
        }
        recordSuccess(null)
        return updated
    }

    private fun read(field: CalibreMetadata.Field): JSONObject =
        if (field.value.isBlank()) JSONObject() else decodeFolioMetadata(field.value)

    private fun merge(name: String, local: JSONObject, remote: JSONObject): JSONObject {
        val base = savedBase(name)
        return mergeFolioState(local, remote, base?.optJSONObject("local") ?: JSONObject(),
            base?.optJSONObject("remote") ?: JSONObject())
    }

    private fun savedBase(name: String): JSONObject? = prefs.getString("base:$scope:$name", null)?.let(::JSONObject)

    private fun rememberBase(name: String, local: JSONObject, remote: JSONObject) {
        val snapshot = JSONObject().put("local", local).put("remote", remote)
        prefs.edit { putString("base:$scope:$name", snapshot.toString()) }
    }

    private fun linkKey(id: String) = "link:$scope:$id"
    private fun errorKey(id: String?) = "error:$scope:${id ?: "global"}"
    private fun successKey(id: String?) = "success:$scope:${id ?: "global"}"

    private fun recordSuccess(id: String?) {
        prefs.edit {
            putLong(successKey(id), System.currentTimeMillis())
            remove(errorKey(id))
        }
    }

    private fun metadata(): CalibreMetadata {
        val server = requireNotNull(server)
        val previous = session?.first
        if (previous?.url != server.url || previous.username != server.username ||
            previous.password != server.password || previous.syncColumn != server.syncColumn ||
            previous.allowHttpSignIn != server.allowHttpSignIn) {
            session = server to CalibreMetadata(requireNotNull(source).base, server)
        }
        return requireNotNull(session).second
    }

    private suspend fun <T> io(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        lock.withLock {
            currentCoroutineContext().ensureActive()
            val current = settings.load()
            check(server != null && current != null && current.syncColumn == server.syncColumn &&
                current.url == server.url && current.username == server.username && current.password == server.password &&
                current.allowHttpSignIn == server.allowHttpSignIn &&
                current.mirrorReadStatus == server.mirrorReadStatus) {
                "The Calibre-Web settings changed. Reopen the catalog."
            }
            block()
        }
    }

    companion object {
        private val lock = Mutex()
        private val epubHash = Regex("[a-f0-9]{64}")
        private var session: Pair<CalibreWebServer, CalibreMetadata>? = null

        private fun preferences(context: Context) = context.getSharedPreferences("calibreSync", Context.MODE_PRIVATE)

        fun linkedEpubIds(context: Context): Set<String> = preferences(context).all.keys.asSequence()
            .filter { it.startsWith("link:") }
            .map { it.substringAfterLast(':') }
            .toSet()

        suspend fun forgetLocalBook(context: Context, epubId: String) = withContext(Dispatchers.IO) {
            lock.withLock {
                val prefs = preferences(context)
                // Discard the local link and baselines before wiping progress; an empty snapshot
                // compared to an old baseline would otherwise look like synced deletions.
                val keys = prefs.all.keys.filter { it.endsWith(":$epubId") }
                if (keys.isNotEmpty()) {
                    val edit = prefs.edit()
                    for (key in keys) edit.remove(key)
                    check(edit.commit()) { "Could not clear the local Calibre-Web sync state." }
                }
            }
        }

        fun schedule(context: Context, id: String?) {
            val settings = context.getSharedPreferences("ebookSources", Context.MODE_PRIVATE)
            if (!settings.contains("calibreWebSyncColumn")) return
            if (id != null && preferences(context).all.keys.none { it.startsWith("link:") && it.endsWith(":$id") }) return
            val work = OneTimeWorkRequestBuilder<CalibreSyncWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInputData(if (id == null) Data.EMPTY else workDataOf("epub" to id))
                .setInitialDelay(15, TimeUnit.SECONDS)
                .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("calibre-sync:${id ?: "global"}", ExistingWorkPolicy.KEEP, work)
        }
    }
}

class CalibreSyncWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val id = inputData.getString("epub")
        val sync = CalibreSync(applicationContext)
        if (!sync.enabled) return Result.success()
        return try {
            if (sync.push(id)) Result.success() else Result.retry()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            sync.rememberError(id, failure)
            if (failure is IOException) Result.retry() else Result.failure()
        }
    }
}
