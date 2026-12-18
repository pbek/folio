package app.folio.reader

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun LibraryScreen(
    books: BookStorage,
    selected: String?,
    close: () -> Unit,
    add: () -> Unit,
    open: (Book) -> Unit,
) {
    var entries by remember { mutableStateOf<List<LibraryBook>?>(null) }
    var opening by remember { mutableStateOf<String?>(null) }
    var clearing by remember { mutableStateOf(false) }
    var transferring by remember { mutableStateOf(false) }
    var pasteEntry by remember { mutableStateOf<LibraryBook?>(null) }
    var pendingImport by remember { mutableStateOf<Pair<Book, BookProgress>?>(null) }
    var audioDialog by remember { mutableStateOf<LibraryBook?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val clipboard = LocalContext.current.getSystemService(ClipboardManager::class.java)
    val snackbar = remember { SnackbarHostState() }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val busy = opening != null || clearing || transferring || pasteEntry != null || pendingImport != null
    fun transferProgress(entry: LibraryBook, paste: Boolean) {
        transferring = true
        scope.launch {
            val feedback = try {
                if (paste) {
                    val clip = clipboard.primaryClip
                    val text = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).text else null
                    require(!text.isNullOrBlank()) { "Copy a Folio book progress JSON first." }
                    val book = ListeningRoom.book.value?.takeIf { it.id == entry.id } ?: books.openSaved(entry.id)
                    pendingImport = book to BookProgress.fromJson(text, book)
                    null
                } else {
                    val book = ListeningRoom.book.value?.takeIf { it.id == entry.id } ?: books.openSaved(entry.id)
                    clipboard.setPrimaryClip(ClipData.newPlainText("Folio book progress", books.exportProgress(book)))
                    "Copied book progress."
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (invalid: IllegalArgumentException) {
                invalid.message ?: "Couldn't read book progress."
            } catch (failure: Exception) {
                android.util.Log.w("Folio", "Could not transfer book progress", failure)
                "Couldn't ${if (paste) "paste" else "copy"} book progress. Try again."
            } finally {
                transferring = false
            }
            if (feedback != null) snackbar.showSnackbar(feedback)
        }
    }
    // Android restricts clipboard reads to the focused window. Let the menu return focus first.
    LaunchedEffect(pasteEntry, windowFocused) {
        val entry = pasteEntry ?: return@LaunchedEffect
        if (windowFocused) {
            pasteEntry = null
            transferProgress(entry, paste = true)
        }
    }
    LaunchedEffect(books) {
        try {
            entries = books.library()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            android.util.Log.w("Folio", "Could not load offline library", failure)
            error = "Couldn't load the library. Try opening it again."
        }
    }
    BackHandler(onBack = close)
    val colors = MaterialTheme.colorScheme
    pendingImport?.let { (book, progress) ->
        val position = progress.position
        var options by remember(book.id, progress) { mutableStateOf(ProgressImportOptions()) }
        AlertDialog(
            onDismissRequest = { pendingImport = null },
            title = { Text("Import book progress") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("Choose what to import for ${book.title}.")
                    ImportOption("Listening position", "Chapter ${position.chapter + 1}, passage ${position.passage + 1}" +
                        if (position.finished) " (finished)" else "", options.position) {
                        options = options.copy(position = it)
                    }
                    ImportOption("Narrator", progress.voice.name, options.voice) {
                        options = options.copy(voice = it)
                    }
                    ImportOption("Playback speed", "${progress.speed}×", options.speed) {
                        options = options.copy(speed = it)
                    }
                    val count = progress.bookmarks.size
                    ImportOption("Bookmarks", if (count == 0) "None in this export" else "$count to merge with saved bookmarks",
                        options.bookmarks, enabled = count > 0) {
                        options = options.copy(bookmarks = it)
                    }
                    if (book.id == selected && (options.position || options.voice)) {
                        Text("Playback will pause.", modifier = Modifier.padding(top = 8.dp))
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = options.position || options.voice || options.speed || options.bookmarks, onClick = {
                    pendingImport = null
                    val needsDownload = books.importProgress(book, progress, options)
                    if (options.position || options.voice) {
                        entries = entries?.map { if (it.id == book.id) it.copy(position = books.position(book)) else it }
                    }
                    scope.launch {
                        snackbar.showSnackbar(if (needsDownload) {
                            "Book data imported. Download ${progress.voice.model} to use ${progress.voice.name}."
                        } else "Book data imported.")
                    }
                }) { Text("Import") }
            },
            dismissButton = { TextButton({ pendingImport = null }) { Text("Cancel") } },
        )
    }
    audioDialog?.let { entry ->
        AlertDialog(
            onDismissRequest = { audioDialog = null },
            title = { Text("Clear saved audio?") },
            text = {
                Text("Remove generated narration for ${entry.title}. Folio will keep the book and your listening position. " +
                    "It will generate the audio again when you listen.${if (entry.id == selected) " Playback will pause." else ""}")
            },
            confirmButton = {
                TextButton(onClick = {
                    audioDialog = null
                    clearing = true
                    message = null
                    error = null
                    scope.launch {
                        try {
                            books.clearAudio(entry.id)
                            message = "Cleared saved audio for ${entry.title}."
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            android.util.Log.w("Folio", "Could not clear saved audio", failure)
                            error = "Couldn't clear saved audio for ${entry.title}. Try again."
                        } finally {
                            clearing = false
                        }
                    }
                }) { Text("Clear audio") }
            },
            dismissButton = { TextButton({ audioDialog = null }) { Text("Cancel") } },
        )
    }
    Surface(color = colors.background, modifier = Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                Modifier.widthIn(max = 540.dp).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(close) { Text("Back") }
                        OutlinedButton(add, enabled = !busy) { Text("Book sources") }
                    }
                    Spacer(Modifier.height(18.dp))
                    Text("OFFLINE BOOKSHELF", color = colors.primary, fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp)
                    Text("Your library", fontFamily = FontFamily.Serif, fontSize = 36.sp,
                        modifier = Modifier.padding(top = 4.dp).semantics { heading() })
                    Text("Pick up where you left off in any book on this device.",
                        color = colors.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp, bottom = 12.dp))
                }
                val shelf = entries
                if ((shelf == null && error == null) || busy) {
                    item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                }
                error?.let { item { Text(it, color = colors.error) } }
                message?.let { item { Text(it, color = colors.primary) } }
                if (shelf?.isEmpty() == true) item {
                    Surface(shape = RoundedCornerShape(20.dp), color = colors.surface) {
                        Column(Modifier.fillMaxWidth().padding(18.dp)) {
                            Text("No offline books yet", style = MaterialTheme.typography.titleMedium)
                            Text("Import an EPUB from Files or download one from Calibre-Web.",
                                color = colors.onSurfaceVariant, modifier = Modifier.padding(top = 5.dp))
                            TextButton(add, modifier = Modifier.padding(top = 4.dp)) { Text("Choose a book source") }
                        }
                    }
                }
                if (shelf != null) items(shelf, key = { it.id }) { entry ->
                    val current = entry.id == selected
                    Surface(
                        onClick = {
                            if (current) close() else {
                                opening = entry.id
                                error = null
                                scope.launch {
                                    try {
                                        open(books.openSaved(entry.id))
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (failure: Exception) {
                                        android.util.Log.w("Folio", "Could not open saved EPUB", failure)
                                        error = "Couldn't open ${entry.title}. Try importing it again."
                                    } finally {
                                        opening = null
                                    }
                                }
                            }
                        },
                        enabled = !busy && entry.chapters > 0,
                        shape = RoundedCornerShape(20.dp),
                        color = colors.surface,
                        border = BorderStroke(1.dp, if (current) colors.primary else colors.outline),
                    ) {
                        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(42.dp).background(colors.primary.copy(alpha = .12f), RoundedCornerShape(12.dp)),
                                contentAlignment = Alignment.Center) {
                                Text(entry.title.firstOrNull()?.uppercase().orEmpty(), color = colors.primary,
                                    fontSize = 22.sp, fontFamily = FontFamily.Serif)
                            }
                            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                                Text(entry.title, style = MaterialTheme.typography.titleMedium, maxLines = 2,
                                    overflow = TextOverflow.Ellipsis)
                                Text(entry.author, style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val position = entry.position
                                Text(when {
                                    opening == entry.id -> "Opening…"
                                    current -> "Selected"
                                    entry.chapters == 0 -> "Unavailable"
                                    position?.finished == true -> "Finished"
                                    position != null -> "Resume · Chapter ${(position.chapter + 1).coerceIn(1, entry.chapters)}"
                                    else -> "Ready to listen"
                                }, color = colors.primary, style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.padding(top = 6.dp))
                            }
                            Box {
                                var expanded by remember { mutableStateOf(false) }
                                IconButton(
                                    onClick = { expanded = true },
                                    enabled = !busy,
                                    modifier = Modifier.semantics { contentDescription = "Book options for ${entry.title}" },
                                ) {
                                    Text("⋮", color = colors.primary, fontSize = 24.sp,
                                        modifier = Modifier.clearAndSetSemantics {})
                                }
                                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                                    DropdownMenuItem(
                                        text = { Text("Copy progress to clipboard") },
                                        enabled = entry.chapters > 0,
                                        onClick = { expanded = false; transferProgress(entry, paste = false) },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Paste progress from clipboard") },
                                        enabled = entry.chapters > 0,
                                        onClick = { expanded = false; pasteEntry = entry },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Clear saved audio") },
                                        onClick = { expanded = false; audioDialog = entry },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
private fun ImportOption(
    title: String,
    detail: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = onCheckedChange)
            .heightIn(min = 48.dp).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked, onCheckedChange = null, enabled = enabled)
        Column(Modifier.padding(start = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall)
        }
    }
}
