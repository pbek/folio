package app.folio.reader

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun LibraryScreen(
    books: BookStorage,
    selected: String?,
    close: () -> Unit,
    add: () -> Unit,
    continueReading: () -> Unit,
    open: (Book) -> Unit,
) {
    var entries by remember { mutableStateOf<List<LibraryBook>?>(null) }
    var opening by remember { mutableStateOf<String?>(null) }
    var clearing by remember { mutableStateOf(false) }
    var transferring by remember { mutableStateOf(false) }
    var pasteEntry by remember { mutableStateOf<LibraryBook?>(null) }
    var pendingImport by remember { mutableStateOf<Pair<Book, BookProgress>?>(null) }
    var audioDialog by remember { mutableStateOf<LibraryBook?>(null) }
    var removeDialog by remember { mutableStateOf<LibraryBook?>(null) }
    var finishDialog by remember { mutableStateOf<Pair<LibraryBook, Boolean>?>(null) }
    var removing by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val calibreSync = remember(context) { CalibreSync(context) }
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    val snackbar = remember { SnackbarHostState() }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val busy = opening != null || clearing || removing || transferring || pasteEntry != null || pendingImport != null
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
    BackHandler { if (!removing) close() }
    val colors = MaterialTheme.colorScheme
    pendingImport?.let { (book, progress) ->
        val position = progress.position
        var options by remember(book.id, progress) { mutableStateOf(ProgressImportOptions()) }
        FolioDialog(
            onDismiss = { pendingImport = null },
            title = "Import book progress",
            icon = FolioIcon.Clipboard,
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        "Choose what to import for ${book.title}.",
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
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
                        FolioNotice("Playback will pause.", Modifier.padding(top = 6.dp), FolioNoticeTone.Info)
                    }
                }
            },
            confirmButton = {
                Button(enabled = options.position || options.voice || options.speed || options.bookmarks, onClick = {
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
        FolioDialog(
            onDismiss = { audioDialog = null },
            title = "Clear saved audio?",
            icon = FolioIcon.Trash,
            accent = colors.error,
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Remove generated narration for ${entry.title}. Folio will keep the book and your " +
                            "listening position, then generate the audio again when you listen.",
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                    )
                    if (entry.id == selected) FolioNotice("Playback will pause.", tone = FolioNoticeTone.Info)
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError),
                    onClick = {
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
                    },
                ) { Text("Clear audio") }
            },
            dismissButton = { TextButton({ audioDialog = null }) { Text("Cancel") } },
        )
    }
    removeDialog?.let { entry ->
        FolioDialog(
            onDismiss = { removeDialog = null },
            title = "Remove from library?",
            icon = FolioIcon.Trash,
            accent = colors.error,
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (entry.id == sampleBook.id) {
                            "Remove ${entry.title}, its generated audio, and your local progress. " +
                                "You can open the sample again later."
                        } else {
                            "Delete Folio’s offline EPUB and generated audio for ${entry.title}. " +
                                "Local reading and listening progress will be deleted. " +
                                "Progress already synced to Calibre-Web is kept."
                        },
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                    )
                    if (entry.id == selected) FolioNotice("Playback will stop.", tone = FolioNoticeTone.Info)
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError),
                    onClick = {
                        removeDialog = null
                        removing = true
                        message = null
                        error = null
                        scope.launch {
                            try {
                                books.removeFromLibrary(entry.id)
                                entries = entries?.filterNot { it.id == entry.id }
                                message = "Removed ${entry.title} from the library."
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                android.util.Log.w("Folio", "Could not remove book from the library", failure)
                                error = "Couldn't remove ${entry.title}. Try again."
                            } finally {
                                removing = false
                            }
                        }
                    },
                ) { Text("Remove") }
            },
            dismissButton = { TextButton({ removeDialog = null }) { Text("Cancel") } },
        )
    }
    finishDialog?.let { (entry, finished) ->
        val status = if (finished) "finished" else "unfinished"
        MarkFinishedDialog(
            message = "Mark ${entry.title} as $status? Your reading and listening positions will be kept.",
            finished = finished,
            onDismiss = { finishDialog = null },
            onConfirm = {
                finishDialog = null
                books.setFinished(entry.id, finished)
            },
        )
    }
    FolioScreen {
        FolioTopBar(back = close, backEnabled = !removing) {
            FolioOutlinedButton(
                add, Modifier.padding(end = 12.dp), enabled = !busy,
                contentPadding = PaddingValues(start = 14.dp, end = 18.dp, top = 10.dp, bottom = 10.dp),
            ) {
                FolioButtonLabel("Add books", FolioIcon.Plus)
            }
        }
        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = FolioGutter, end = FolioGutter, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Spacer(Modifier.height(8.dp))
                    FolioEyebrow("OFFLINE BOOKSHELF")
                    Text(
                        "Your library", style = MaterialTheme.typography.displaySmall, color = colors.onBackground,
                        modifier = Modifier.padding(top = 6.dp).semantics { heading() },
                    )
                    Text(
                        "Pick up where you left off in any book on this device.",
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 8.dp, bottom = 10.dp),
                    )
                    if (calibreSync.enabled) {
                        FolioOutlinedButton(continueReading, enabled = !busy) {
                            FolioButtonLabel("Continue reading", FolioIcon.Server)
                        }
                    }
                }
                val shelf = entries
                if ((shelf == null && error == null) || busy) {
                    item {
                        LinearProgressIndicator(
                            Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                            trackColor = colors.outlineVariant,
                        )
                    }
                }
                error?.let { item { FolioNotice(it) } }
                message?.let { item { FolioNotice(it, tone = FolioNoticeTone.Success) } }
                if (shelf?.isEmpty() == true) item {
                    FolioCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            FolioIconTile(FolioIcon.Books)
                            Text(
                                "No offline books yet", style = MaterialTheme.typography.titleMedium,
                                color = colors.onSurface, modifier = Modifier.padding(top = 4.dp),
                            )
                            Text(
                                "Import an EPUB from Files or download one from Calibre-Web.",
                                color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                            )
                            TextButton(add, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 8.dp)) {
                                FolioButtonLabel("Choose a book source", FolioIcon.Forward, iconAfter = true, iconSize = 14)
                            }
                        }
                    }
                }
                if (shelf != null) items(shelf, key = { it.id }) { entry ->
                    val current = entry.id == selected
                    var finished by remember { mutableStateOf(books.isFinished(entry.id)) }
                    DisposableEffect(books, entry.id) {
                        val observer = books.observeFinished(entry.id) { finished = it }
                        onDispose { observer.close() }
                    }
                    FolioCard(
                        Modifier.fillMaxWidth(),
                        accented = current,
                        enabled = !busy && entry.chapters > 0,
                        onClickLabel = if (current) "Return to player" else "Open ${entry.title}",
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
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 16.dp, top = 15.dp, bottom = 15.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FolioMonogram(entry.title, size = 46)
                            Column(
                                Modifier.weight(1f).padding(start = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    entry.title, style = MaterialTheme.typography.titleMedium,
                                    color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    entry.author, style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    entry.origin.label, style = MaterialTheme.typography.labelMedium,
                                    color = colors.onSurfaceVariant,
                                )
                                val position = entry.position
                                Text(
                                    when {
                                        opening == entry.id -> "Opening…"
                                        finished -> if (current) "Selected · Finished" else "Finished"
                                        current -> "Selected"
                                        entry.chapters == 0 -> "Unavailable"
                                        position != null -> "Resume · Chapter ${(position.chapter + 1).coerceIn(1, entry.chapters)}"
                                        else -> "Ready to listen"
                                    },
                                    color = colors.primary, style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                            Box {
                                var expanded by remember { mutableStateOf(false) }
                                IconButton(
                                    onClick = { expanded = true },
                                    enabled = !busy,
                                    modifier = Modifier.semantics { contentDescription = "Book options for ${entry.title}" },
                                ) {
                                    FolioGlyph(FolioIcon.More, colors.onSurfaceVariant, Modifier.size(19.dp))
                                }
                                DropdownMenu(
                                    expanded = expanded, onDismissRequest = { expanded = false },
                                    shape = MaterialTheme.shapes.medium,
                                    containerColor = colors.surfaceContainerHigh,
                                ) {
                                    if (entry.id != sampleBook.id) {
                                        DropdownMenuItem(
                                            text = { Text("Read ebook") },
                                            leadingIcon = { FolioGlyph(FolioIcon.Book, colors.onSurfaceVariant, Modifier.size(19.dp)) },
                                            enabled = entry.chapters > 0,
                                            onClick = {
                                                expanded = false
                                                EbookReaderActivity.open(context, entry.id, entry.title)
                                            },
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text(if (finished) "Mark unfinished" else "Mark finished") },
                                        leadingIcon = { FolioGlyph(FolioIcon.Check, colors.onSurfaceVariant, Modifier.size(19.dp)) },
                                        enabled = finished || entry.chapters > 0,
                                        onClick = {
                                            expanded = false
                                            finishDialog = entry to !finished
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Copy progress to clipboard") },
                                        leadingIcon = { FolioGlyph(FolioIcon.Clipboard, colors.onSurfaceVariant, Modifier.size(19.dp)) },
                                        enabled = entry.chapters > 0,
                                        onClick = { expanded = false; transferProgress(entry, paste = false) },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Paste progress from clipboard") },
                                        leadingIcon = { FolioGlyph(FolioIcon.Download, colors.onSurfaceVariant, Modifier.size(19.dp)) },
                                        enabled = entry.chapters > 0,
                                        onClick = { expanded = false; pasteEntry = entry },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Clear saved audio") },
                                        leadingIcon = { FolioGlyph(FolioIcon.Trash, colors.onSurfaceVariant, Modifier.size(19.dp)) },
                                        onClick = { expanded = false; audioDialog = entry },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Remove from library", color = colors.error) },
                                        leadingIcon = { FolioGlyph(FolioIcon.Trash, colors.error, Modifier.size(19.dp)) },
                                        onClick = { expanded = false; removeDialog = entry },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(16.dp)) {
                Snackbar(
                    it, shape = MaterialTheme.shapes.small,
                    containerColor = colors.surfaceContainerHighest, contentColor = colors.onSurface,
                )
            }
        }
    }
}

@Composable
internal fun MarkFinishedDialog(
    message: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    finished: Boolean = true,
) {
    val action = if (finished) "Mark finished" else "Mark unfinished"
    FolioDialog(
        onDismiss = onDismiss,
        title = "$action?",
        icon = FolioIcon.Check,
        text = {
            Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        },
        confirmButton = { Button(onConfirm) { Text(action) } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}
