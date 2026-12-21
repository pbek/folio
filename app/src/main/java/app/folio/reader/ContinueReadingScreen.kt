package app.folio.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun ContinueReadingScreen(close: () -> Unit, open: (Book) -> Unit) {
    val context = LocalContext.current
    val sync = remember(context) { CalibreSync(context) }
    val books = remember(context) { BookStorage(context) }
    var entries by remember { mutableStateOf<List<CalibreSync.RemoteBook>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var opening by remember { mutableStateOf<Int?>(null) }
    var finishDialog by remember { mutableStateOf<CalibreSync.RemoteBook?>(null) }
    var showFinished by rememberSaveable { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val visibleEntries = entries?.filter { it.inProgress || showFinished }

    fun message(failure: Exception): String =
        if (failure is IllegalStateException || failure is IllegalArgumentException) {
            failure.message ?: "Couldn’t sync with Calibre-Web."
        } else "Couldn’t sync with Calibre-Web. Check the connection and try again."

    LaunchedEffect(sync, revision) {
        loading = true
        error = null
        try {
            entries = sync.readingList()
            error = sync.syncError()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = message(failure)
        } finally {
            loading = false
        }
    }
    BackHandler { if (opening == null) close() }
    finishDialog?.let { remote ->
        MarkFinishedDialog(
            message = "Mark ${remote.entry.title} as finished on Calibre-Web. " +
                "You can find it here with Show finished books enabled.",
            onDismiss = { finishDialog = null },
            onConfirm = {
                finishDialog = null
                opening = remote.id
                error = null
                scope.launch {
                    try {
                        val updated = sync.markFinished(remote)
                        entries = listOf(updated) + entries.orEmpty().filterNot { it.id == updated.id }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        error = message(failure)
                    } finally {
                        opening = null
                    }
                }
            },
        )
    }
    FolioScreen {
        FolioTopBar(close, backEnabled = opening == null) {
            TextButton({ revision++ }, enabled = !loading && opening == null) { Text("Refresh") }
        }
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = FolioGutter),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                FolioEyebrow("CALIBRE-WEB")
                Text("Continue reading", style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(top = 6.dp))
                Row(
                    Modifier.fillMaxWidth().padding(top = 6.dp)
                        .toggleable(showFinished, role = Role.Switch) { showFinished = it },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Show finished books", Modifier.weight(1f))
                    Switch(showFinished, onCheckedChange = null)
                }
            }
            if (loading || opening != null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            error?.let { item { FolioNotice(it) } }
            if (visibleEntries?.isEmpty() == true) item {
                Text(
                    when {
                        showFinished -> "No synced books yet. Open an EPUB from Calibre-Web to start syncing it."
                        !entries.isNullOrEmpty() -> "No books in progress. Turn on Show finished books to see completed books."
                        else -> "No books in progress. Open an EPUB from Calibre-Web to start syncing it."
                    },
                )
            }
            items(visibleEntries.orEmpty(), key = { it.id }) { remote ->
                val available = remote.epubId?.let(books::hasEpub) == true
                Column {
                    FolioCard(
                        Modifier.fillMaxWidth(),
                        enabled = opening == null && !loading,
                        onClickLabel = if (available) "Open" else "Download and open",
                        onClick = {
                            opening = remote.id
                            error = null
                            scope.launch {
                                try {
                                    open(sync.open(remote))
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    error = message(failure)
                                } finally {
                                    opening = null
                                }
                            }
                        },
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(remote.entry.title, style = MaterialTheme.typography.titleMedium)
                            Text(remote.entry.author, style = MaterialTheme.typography.bodySmall)
                            if (remote.finished) Text("Finished", style = MaterialTheme.typography.labelMedium)
                            Text(if (available) "Open" else "Download and open", color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    if (remote.inProgress) TextButton(
                        onClick = { finishDialog = remote },
                        enabled = opening == null && !loading,
                    ) { Text("Mark finished") }
                }
            }
        }
    }
}
