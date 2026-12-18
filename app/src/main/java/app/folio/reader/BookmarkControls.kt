package app.folio.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

private data class BookmarkDraft(val bookmark: BookBookmark, val id: String? = null)

@Composable
internal fun BookmarkControls(book: Book, books: BookStorage, canReturn: Boolean, onJump: () -> Unit = {}) {
    val context = LocalContext.current
    var draft by remember(book.id) { mutableStateOf<BookmarkDraft?>(null) }
    var showBookmarks by remember(book.id) { mutableStateOf(false) }
    var saved by remember(book.id) { mutableStateOf(emptyList<SavedBookmark>()) }
    var removing by remember(book.id) { mutableStateOf<SavedBookmark?>(null) }

    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.Center) {
        TextButton({ draft = BookmarkDraft(books.captureBookmark(book)) }) { Text("Add bookmark") }
        TextButton({
            saved = books.savedBookmarks(book)
            showBookmarks = true
        }) { Text("Bookmarks") }
    }
    if (canReturn) {
        TextButton(
            onClick = {
                ListeningRoom.send(context, "bookmark-return", bookId = book.id)
                onJump()
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Return to original position") }
    }

    val editor = draft
    val removal = removing
    when {
        editor != null -> {
            var note by remember(editor.id) { mutableStateOf(editor.bookmark.note) }
            AlertDialog(
                onDismissRequest = { draft = null },
                title = { Text(if (editor.id == null) "Add bookmark" else "Edit bookmark") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(editor.bookmark.label(book))
                        OutlinedTextField(
                            value = note,
                            onValueChange = { note = it.take(BookBookmark.MAX_NOTE_LENGTH) },
                            label = { Text("Note (optional)") },
                            maxLines = 3,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                },
                confirmButton = {
                    TextButton({
                        if (editor.id == null) books.addBookmark(book, editor.bookmark.copy(note = note.trim()))
                        else books.updateBookmarkNote(book, editor.id, note.trim())
                        if (showBookmarks) saved = books.savedBookmarks(book)
                        draft = null
                    }) { Text(if (editor.id == null) "Save bookmark" else "Save changes") }
                },
                dismissButton = { TextButton({ draft = null }) { Text("Cancel") } },
            )
        }
        removal != null -> AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove bookmark?") },
            text = { Text(removal.bookmark.label(book)) },
            confirmButton = {
                TextButton({
                    books.removeBookmark(book, removal.id)
                    saved = books.savedBookmarks(book)
                    removing = null
                }) { Text("Remove") }
            },
            dismissButton = { TextButton({ removing = null }) { Text("Cancel") } },
        )
        showBookmarks -> AlertDialog(
            onDismissRequest = { showBookmarks = false },
            title = { Text("Bookmarks") },
            text = {
                if (saved.isEmpty()) {
                    Text("No bookmarks yet.")
                } else {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 350.dp)) {
                        items(saved.asReversed(), key = { it.id }) { entry ->
                            val bookmark = entry.bookmark
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(
                                    Modifier.weight(1f).clickable(role = Role.Button) {
                                        ListeningRoom.jumpToBookmark(context, book.id, entry.id)
                                        showBookmarks = false
                                        onJump()
                                    }.padding(vertical = 12.dp),
                                ) {
                                    Text(bookmark.label(book), style = MaterialTheme.typography.titleSmall)
                                    if (bookmark.note.isNotEmpty()) {
                                        Text(bookmark.note, modifier = Modifier.padding(top = 4.dp))
                                    }
                                }
                                Box {
                                    var menuOpen by remember { mutableStateOf(false) }
                                    val description = bookmark.note.ifBlank { bookmark.label(book) }.take(80)
                                    IconButton({ menuOpen = true }, modifier = Modifier.semantics {
                                        contentDescription = "Options for $description"
                                    }) { Text("⋮") }
                                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                        DropdownMenuItem(text = { Text("Edit note") }, onClick = {
                                            menuOpen = false
                                            draft = BookmarkDraft(bookmark, entry.id)
                                        })
                                        DropdownMenuItem(text = { Text("Remove bookmark") }, onClick = {
                                            menuOpen = false
                                            removing = entry
                                        })
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton({ showBookmarks = false }) { Text("Close") } },
        )
    }
}
