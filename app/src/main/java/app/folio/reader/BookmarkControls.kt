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

private data class BookmarkDraft(val bookmark: BookBookmark, val id: String? = null)

@Composable
internal fun BookmarkControls(book: Book, books: BookStorage, canReturn: Boolean, onJump: () -> Unit = {}) {
    val context = LocalContext.current
    var draft by remember(book.id) { mutableStateOf<BookmarkDraft?>(null) }
    var showBookmarks by remember(book.id) { mutableStateOf(false) }
    var saved by remember(book.id) { mutableStateOf(emptyList<SavedBookmark>()) }
    var removing by remember(book.id) { mutableStateOf<SavedBookmark?>(null) }
    val add = { draft = BookmarkDraft(books.captureBookmark(book)) }

    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BookmarkAction(FolioIcon.Bookmark, "Add bookmark", add)
        BookmarkAction(FolioIcon.Books, "Bookmarks") {
            saved = books.savedBookmarks(book)
            showBookmarks = true
        }
    }
    if (canReturn) {
        TextButton(
            onClick = {
                ListeningRoom.send(context, "bookmark-return", bookId = book.id)
                onJump()
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            FolioGlyph(FolioIcon.Back, LocalContentColor.current, Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text("Return to original position", style = MaterialTheme.typography.labelLarge)
        }
    }

    val listState = if (showBookmarks) rememberLazyListState() else null
    val editor = draft
    val removal = removing
    when {
        editor != null -> BookmarkEditor(book, editor, onDismiss = { draft = null }) { note ->
            if (editor.id == null) books.addBookmark(book, editor.bookmark.copy(note = note))
            else books.updateBookmarkNote(book, editor.id, note)
            if (showBookmarks) saved = books.savedBookmarks(book)
            draft = null
        }
        removal != null -> RemoveBookmarkDialog(book, removal.bookmark, onDismiss = { removing = null }) {
            books.removeBookmark(book, removal.id)
            saved = books.savedBookmarks(book)
            removing = null
        }
        listState != null -> BookmarkList(
            book = book,
            saved = saved,
            state = listState,
            onDismiss = { showBookmarks = false },
            onAdd = add,
            onOpen = {
                ListeningRoom.jumpToBookmark(context, book.id, it.id)
                showBookmarks = false
                onJump()
            },
            onEdit = { draft = BookmarkDraft(it.bookmark, it.id) },
            onRemove = { removing = it },
        )
    }
}

@Composable
private fun BookmarkAction(icon: FolioIcon, label: String, onClick: () -> Unit) {
    TextButton(onClick, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp), shape = CircleShape) {
        FolioGlyph(icon, LocalContentColor.current, Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun BookmarkEditor(book: Book, draft: BookmarkDraft, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val editing = draft.id != null
    var note by rememberSaveable(draft.id) { mutableStateOf(draft.bookmark.note) }
    FolioDialog(
        onDismiss = onDismiss,
        title = if (editing) "Edit bookmark" else "Add bookmark",
        icon = if (editing) FolioIcon.Edit else FolioIcon.Bookmark,
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                FolioInset(accent = colors.primary) {
                    Text(
                        "Listening location", color = colors.primary,
                        style = MaterialTheme.typography.labelSmall,
                    )
                    BookmarkLocation(book, draft.bookmark)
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
    book: Book,
    saved: List<SavedBookmark>,
    state: LazyListState,
    onDismiss: () -> Unit,
    onAdd: () -> Unit,
    onOpen: (SavedBookmark) -> Unit,
    onEdit: (SavedBookmark) -> Unit,
    onRemove: (SavedBookmark) -> Unit,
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
                        book.title, color = colors.onSurface, style = MaterialTheme.typography.titleSmall,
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
                            "Save your listening position to come back to it later.",
                            color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                        )
                    }
                } else {
                    LazyColumn(
                        Modifier.fillMaxWidth().heightIn(max = 350.dp), state = state,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(saved.asReversed(), key = { it.id }) { entry ->
                            BookmarkRow(book, entry.bookmark, { onOpen(entry) }, { onEdit(entry) }, { onRemove(entry) })
                        }
                    }
                }
            }
        },
        confirmButton = { Button(onAdd) { Text("Add bookmark") } },
        dismissButton = { TextButton(onDismiss) { Text("Close") } },
    )
}

@Composable
private fun BookmarkRow(book: Book, bookmark: BookBookmark, onOpen: () -> Unit, onEdit: () -> Unit, onRemove: () -> Unit) {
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
                BookmarkLocation(book, bookmark)
                if (bookmark.note.isNotBlank()) {
                    Text(
                        bookmark.note, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                        maxLines = 3, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Box {
                val description = bookmark.note.ifBlank { bookmark.label(book) }.take(80)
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
private fun RemoveBookmarkDialog(book: Book, bookmark: BookBookmark, onDismiss: () -> Unit, onRemove: () -> Unit) {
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
                        bookmark.label(book), color = colors.onSurface,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    if (bookmark.note.isNotBlank()) {
                        Text(
                            bookmark.note, color = colors.onSurfaceVariant,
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
private fun BookmarkLocation(book: Book, bookmark: BookBookmark) {
    val colors = MaterialTheme.colorScheme
    Text(
        "Chapter ${bookmark.position.chapter + 1} · ${bookmark.location}", color = colors.primary,
        style = MaterialTheme.typography.labelMedium,
    )
    Text(
        book.chapters[bookmark.position.chapter].title, color = colors.onSurface,
        style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
    )
}
