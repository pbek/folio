package app.folio.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.floor
import kotlinx.coroutines.launch

private enum class BookmarkPanel { Add, List }
private data class BookmarkDraft(val target: BookmarkTarget, val saved: SharedBookmark? = null)

private data class BookmarkDetails(
    val title: String,
    val location: String,
    val note: String,
    val summary: String = "$title · $location",
)
private data class BookmarkListItem(val id: String, val details: BookmarkDetails)

@Composable
internal fun BookmarkControls(book: Book, books: BookStorage, canReturn: Boolean, onJump: () -> Unit = {}) {
    val context = LocalContext.current
    var panel by remember(book.id) { mutableStateOf<BookmarkPanel?>(null) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BookmarkAction(FolioIcon.BookmarkAdd, "Add bookmark") { panel = BookmarkPanel.Add }
        BookmarkAction(FolioIcon.Bookmark, "Bookmarks") { panel = BookmarkPanel.List }
    }
    if (canReturn) {
        TextButton(
            onClick = {
                ListeningRoom.send(context, "bookmark-return", bookId = book.id)
                onJump()
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            FolioButtonLabel("Return to original position", FolioIcon.Back)
        }
    }

    panel?.let { visible ->
        SharedBookmarkDialog(
            id = book.id,
            title = book.title,
            book = book,
            books = books,
            addDirectly = visible == BookmarkPanel.Add,
            emptyMessage = "Save your listening position to come back to it later.",
            capture = { BookmarkTarget.Listening(books.captureBookmark(book)) },
            onDismiss = { panel = null },
            onOpen = { entry ->
                when (val target = entry.target) {
                    is BookmarkTarget.Listening -> {
                        ListeningRoom.jumpToBookmark(context, book.id, entry.id)
                        onJump()
                    }
                    is BookmarkTarget.Reading -> {
                        val position = books.matchNarrationPosition(book, target.locator)
                        if (position == null) {
                            EbookReaderActivity.open(context, book.id, book.title, target.locator)
                        } else {
                            ListeningRoom.jumpToBookmark(context, book.id, book.timeline.index(position))
                            onJump()
                        }
                    }
                }
            },
        )
    }
}

@Composable
internal fun SharedBookmarkDialog(
    id: String,
    title: String,
    book: Book?,
    books: BookStorage,
    emptyMessage: String,
    capture: suspend () -> BookmarkTarget?,
    onDismiss: () -> Unit,
    onOpen: suspend (SharedBookmark) -> Unit,
    addDirectly: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    var saved by remember(id, book) { mutableStateOf(books.sharedBookmarks(id, book)) }
    var draft by remember(id) { mutableStateOf<BookmarkDraft?>(null) }
    var removing by remember(id) { mutableStateOf<SharedBookmark?>(null) }
    var opening by remember(id) { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val dismissEditor = {
        draft = null
        if (addDirectly) onDismiss()
    }
    LaunchedEffect(addDirectly) {
        if (addDirectly) {
            val target = capture()
            if (target == null) onDismiss() else draft = BookmarkDraft(target)
        }
    }
    val editor = draft
    val removal = removing
    when {
        opening -> FolioDialog(
            onDismiss = onDismiss,
            title = "Opening bookmark",
            icon = FolioIcon.Bookmark,
            text = { FolioNotice("Finding the saved position…") },
            confirmButton = {},
            dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
        )
        editor != null -> BookmarkEditor(
            editor.target.details(book, editor.saved?.note.orEmpty()),
            editor.saved?.id,
            if (editor.target is BookmarkTarget.Listening) "Listening location" else "Reading location",
            onDismiss = dismissEditor,
        ) { note ->
            if (editor.saved == null) books.addSharedBookmark(id, book, editor.target, note)
            else books.updateSharedBookmarkNote(id, book, editor.saved, note)
            saved = books.sharedBookmarks(id, book)
            dismissEditor()
        }
        removal != null -> RemoveBookmarkDialog(removal.target.details(book, removal.note), onDismiss = { removing = null }) {
            books.removeSharedBookmark(id, book, removal)
            saved = books.sharedBookmarks(id, book)
            removing = null
        }
        !addDirectly -> BookmarkList(
            title = title,
            saved = saved.map { BookmarkListItem(it.id, it.target.details(book, it.note)) },
            state = listState,
            emptyMessage = emptyMessage,
            onDismiss = onDismiss,
            onAdd = { scope.launch { capture()?.let { draft = BookmarkDraft(it) } } },
            onOpen = { id ->
                val entry = saved.firstOrNull { it.id == id }
                if (entry != null && !opening) {
                    opening = true
                    scope.launch {
                        try {
                            onOpen(entry)
                            onDismiss()
                        } finally {
                            opening = false
                        }
                    }
                }
            },
            onEdit = { id ->
                saved.firstOrNull { it.id == id }?.let { draft = BookmarkDraft(it.target, it) }
            },
            onRemove = { id -> removing = saved.firstOrNull { it.id == id } },
        )
    }
}

@Composable
private fun BookmarkAction(icon: FolioIcon, label: String, onClick: () -> Unit) {
    TextButton(onClick, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp), shape = CircleShape) {
        FolioButtonLabel(label, icon)
    }
}

@Composable
private fun BookmarkEditor(
    details: BookmarkDetails,
    bookmarkId: String?,
    locationLabel: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val editing = bookmarkId != null
    var note by rememberSaveable(bookmarkId) { mutableStateOf(details.note) }
    FolioDialog(
        onDismiss = onDismiss,
        title = if (editing) "Edit bookmark" else "Add bookmark",
        icon = if (editing) FolioIcon.Edit else FolioIcon.BookmarkAdd,
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                FolioInset(accent = colors.primary) {
                    Text(
                        locationLabel, color = colors.primary,
                        style = MaterialTheme.typography.labelSmall,
                    )
                    BookmarkLocation(details)
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(BookBookmark.MAX_NOTE_LENGTH) },
                    label = { Text("Note (optional)") },
                    placeholder = { Text("What would you like to remember?") },
                    supportingText = {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                            Text(
                                "${note.length} / ${BookBookmark.MAX_NOTE_LENGTH}",
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    },
                    minLines = 2,
                    maxLines = 4,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button({ onSave(note.trim()) }) { Text(if (editing) "Save changes" else "Save bookmark") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun BookmarkList(
    title: String,
    saved: List<BookmarkListItem>,
    state: LazyListState,
    emptyMessage: String,
    onDismiss: () -> Unit,
    onAdd: () -> Unit,
    onOpen: (String) -> Unit,
    onEdit: (String) -> Unit,
    onRemove: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    FolioDialog(
        onDismiss = onDismiss,
        title = "Bookmarks",
        icon = FolioIcon.Bookmark,
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        title, color = colors.onSurface, style = MaterialTheme.typography.titleSmall,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    if (saved.isNotEmpty()) {
                        val count = if (saved.size == 1) "1 bookmark" else "${saved.size} bookmarks"
                        Text(
                            "$count · Tap to jump", color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                if (saved.isEmpty()) {
                    FolioInset {
                        Text("No bookmarks yet", color = colors.onSurface, style = MaterialTheme.typography.titleSmall)
                        Text(
                            emptyMessage,
                            color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                        )
                    }
                } else {
                    LazyColumn(
                        Modifier.fillMaxWidth().heightIn(max = 350.dp), state = state,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(saved.asReversed(), key = { it.id }) { entry ->
                            BookmarkRow(entry.details, { onOpen(entry.id) }, { onEdit(entry.id) }, { onRemove(entry.id) })
                        }
                    }
                }
            }
        },
        confirmButton = { Button(onAdd) { FolioButtonLabel("Add bookmark", FolioIcon.BookmarkAdd) } },
        dismissButton = { TextButton(onDismiss) { Text("Close") } },
    )
}

@Composable
private fun BookmarkRow(details: BookmarkDetails, onOpen: () -> Unit, onEdit: () -> Unit, onRemove: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    var menuOpen by remember { mutableStateOf(false) }
    Surface(shape = MaterialTheme.shapes.small, color = colors.surfaceContainerLow) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier.weight(1f)
                    .clickable(role = Role.Button, onClickLabel = "Jump to bookmark", onClick = onOpen)
                    .padding(start = 14.dp, top = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                BookmarkLocation(details)
                if (details.note.isNotBlank()) {
                    Text(
                        details.note, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                        maxLines = 3, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Box {
                val description = details.note.ifBlank { details.summary }.take(80)
                IconButton({ menuOpen = true }, modifier = Modifier.semantics {
                    contentDescription = "Options for $description"
                }) {
                    FolioGlyph(FolioIcon.More, colors.onSurfaceVariant, Modifier.size(18.dp))
                }
                DropdownMenu(
                    expanded = menuOpen, onDismissRequest = { menuOpen = false },
                    shape = MaterialTheme.shapes.medium, containerColor = colors.surfaceContainerHighest,
                ) {
                    DropdownMenuItem(
                        text = { Text("Edit note") },
                        leadingIcon = { FolioGlyph(FolioIcon.Edit, colors.onSurfaceVariant, Modifier.size(19.dp)) },
                        onClick = { menuOpen = false; onEdit() },
                    )
                    DropdownMenuItem(
                        text = { Text("Remove bookmark", color = colors.error) },
                        leadingIcon = { FolioGlyph(FolioIcon.Trash, colors.error, Modifier.size(19.dp)) },
                        onClick = { menuOpen = false; onRemove() },
                    )
                }
            }
        }
    }
}

@Composable
private fun RemoveBookmarkDialog(details: BookmarkDetails, onDismiss: () -> Unit, onRemove: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    FolioDialog(
        onDismiss = onDismiss,
        title = "Remove bookmark?",
        icon = FolioIcon.Trash,
        accent = colors.error,
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FolioInset {
                    Text(
                        details.summary, color = colors.onSurface,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    if (details.note.isNotBlank()) {
                        Text(
                            details.note, color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Text(
                    "This removes the bookmark and its note.", color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        },
        confirmButton = {
            Button(onRemove, colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError)) {
                Text("Remove")
            }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun BookmarkLocation(details: BookmarkDetails) {
    val colors = MaterialTheme.colorScheme
    Text(
        details.location, color = colors.primary,
        style = MaterialTheme.typography.labelMedium,
    )
    Text(
        details.title, color = colors.onSurface,
        style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
    )
}

private fun BookmarkTarget.details(book: Book?, note: String): BookmarkDetails = when (this) {
    is BookmarkTarget.Listening -> {
        val source = requireNotNull(book)
        val chapter = bookmark.position.chapter
        BookmarkDetails(source.chapters[chapter].title, "Chapter ${chapter + 1} · ${bookmark.location}",
            note, bookmark.label(source))
    }
    is BookmarkTarget.Reading -> BookmarkDetails(
        locator.title.orEmpty().ifBlank { "Ebook page" },
        locator.locations.totalProgression?.let { "${floor(it * 100).toInt()}% through the ebook" } ?: "Ebook",
        note,
    )
}
