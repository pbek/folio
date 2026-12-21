package app.folio.reader

import android.content.ActivityNotFoundException
import android.content.Intent
import android.text.format.DateUtils
import androidx.core.net.toUri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
internal fun CalibreSyncDialog(book: Book?, close: () -> Unit) {
    val context = LocalContext.current
    val sync = remember(context) { CalibreSync(context) }
    val coroutine = rememberCoroutineScope()
    var syncing by remember { mutableStateOf(false) }
    var bookLink by remember(sync, book?.id) { mutableStateOf(book?.let { sync.linkedBookId(it.id) }) }
    var bookStatus by remember(sync, book?.id) { mutableStateOf(book?.let { sync.status(it.id) }) }
    var globalStatus by remember(sync) { mutableStateOf(sync.status(null)) }
    var browserUnavailable by remember(book?.id) { mutableStateOf(false) }

    DisposableEffect(sync, book?.id) {
        fun refresh() {
            bookLink = book?.let { sync.linkedBookId(it.id) }
            bookStatus = book?.let { sync.status(it.id) }
            globalStatus = sync.status(null)
        }
        val observation = sync.observeStatus(::refresh)
        refresh()
        onDispose { observation.close() }
    }

    FolioDialog(
        onDismiss = { if (!syncing) close() },
        title = "Calibre-Web sync",
        icon = FolioIcon.Server,
        dismissButton = { TextButton(close, enabled = !syncing) { Text("Close") } },
        confirmButton = {
            Button(
                enabled = sync.enabled && !syncing,
                onClick = {
                    syncing = true
                    coroutine.launch {
                        try {
                            sync.syncNow(book)
                        } finally {
                            syncing = false
                        }
                    }
                },
            ) { Text(if (syncing) "Syncing…" else "Sync now") }
        },
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).semantics { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!sync.enabled) {
                Text("Enable Sync progress and pronunciations and save your sign-in in Calibre-Web → Server.")
            } else {
                if (book != null) {
                    Text(book.title, style = MaterialTheme.typography.titleMedium)
                    val linkedId = bookLink
                    if (linkedId == null) {
                        Text("Not linked. Open this book from Folio’s Calibre-Web catalog to sync its progress.")
                    } else {
                        Text("Linked to Calibre-Web book #$linkedId")
                        TextButton(onClick = {
                            try {
                                val uri = sync.bookPage(linkedId).toString().toUri()
                                context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                            } catch (_: ActivityNotFoundException) {
                                browserUnavailable = true
                            }
                        }) { Text("Open in Calibre-Web") }
                        if (browserUnavailable) FolioNotice("No browser is available to open Calibre-Web.")
                        bookStatus?.let { SyncStatusDetails(it) }
                    }
                } else {
                    Text("No book open.")
                }
                Text("All-books pronunciations", style = MaterialTheme.typography.titleMedium)
                SyncStatusDetails(globalStatus)
                if (syncing) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun SyncStatusDetails(status: CalibreSync.Status) {
    val context = LocalContext.current
    Text(
        if (status.lastSuccess == 0L) "No successful sync recorded."
        else "Last successful sync: " + DateUtils.formatDateTime(
            context, status.lastSuccess, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME,
        ),
        style = MaterialTheme.typography.bodySmall,
    )
    status.error?.let { FolioNotice(it) }
}
