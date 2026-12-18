package app.folio.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

@Composable
internal fun BookmarkControls(book: Book, books: BookStorage, canReturn: Boolean, onJump: () -> Unit = {}) {
    val context = LocalContext.current
    var draft by remember(book.id) { mutableStateOf<BookBookmark?>(null) }
    var showBookmarks by remember(book.id) { mutableStateOf(false) }

    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.Center) {
        TextButton({ draft = books.captureBookmark(book) }) { Text("Add bookmark") }
        TextButton({ showBookmarks = true }) { Text("Bookmarks") }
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

    draft?.let { bookmark ->
        var note by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { draft = null },
            title = { Text("Add bookmark") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(bookmark.label(book))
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
                    books.addBookmark(book, bookmark.copy(note = note.trim()))
                    draft = null
                }) { Text("Save bookmark") }
            },
            dismissButton = { TextButton({ draft = null }) { Text("Cancel") } },
        )
    }

    if (showBookmarks) {
        val bookmarks = remember { books.bookmarks(book) }
        AlertDialog(
            onDismissRequest = { showBookmarks = false },
            title = { Text("Bookmarks") },
            text = {
                if (bookmarks.isEmpty()) {
                    Text("No bookmarks yet.")
                } else {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 350.dp)) {
                        itemsIndexed(bookmarks.asReversed()) { index, bookmark ->
                            Column(
                                Modifier.fillMaxWidth().clickable(role = Role.Button) {
                                    ListeningRoom.send(context, "bookmark", bookmarks.lastIndex - index, book.id)
                                    showBookmarks = false
                                    onJump()
                                }.padding(vertical = 12.dp),
                            ) {
                                Text(bookmark.label(book), style = MaterialTheme.typography.titleSmall)
                                if (bookmark.note.isNotEmpty()) {
                                    Text(bookmark.note, modifier = Modifier.padding(top = 4.dp))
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
