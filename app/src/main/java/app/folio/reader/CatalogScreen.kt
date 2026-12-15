package app.folio.reader

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.io.IOException
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun CatalogScreen(
    close: () -> Unit,
    importBook: suspend (EbookSource, CatalogEntry) -> Book,
    openBook: (Book) -> Unit,
) {
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("ebookSources", Context.MODE_PRIVATE) }
    var url by rememberSaveable { mutableStateOf(preferences.getString("calibreWeb", DEFAULT_CALIBRE_URL)!!) }
    val source = remember(url) { CalibreWebSource(url) }
    var history by remember(source) { mutableStateOf(listOf(source.root)) }
    val location = history.last()
    var page by remember(source, location) { mutableStateOf<CatalogPage?>(null) }
    var searchTemplate by remember(source) { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var revision by remember { mutableIntStateOf(0) }
    var failure by remember(source, location) { mutableStateOf<String?>(null) }
    var downloading by remember { mutableStateOf(false) }
    var configuring by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current

    fun visit(target: URI) {
        if (target != location) history = history + target
    }
    fun back() {
        if (history.size > 1) history = history.dropLast(1) else close()
    }
    fun search() {
        if (query.isBlank()) return
        CatalogPage(emptyList(), null, searchTemplate).searchUrl(query.trim())?.let(::visit)
        keyboard?.hide()
    }
    BackHandler(!configuring) { if (!downloading) back() }

    LaunchedEffect(source, location, revision) {
        failure = null
        try {
            page = source.browse(location).also { loaded ->
                loaded.search?.let { searchTemplate = it }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            failure = catalogError(error, "Couldn't reach Calibre-Web. Check the URL and your network.")
        }
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 540.dp).fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(::back, enabled = !downloading) { Text("Back") }
                    Text("Calibre-Web", style = MaterialTheme.typography.headlineSmall,
                        fontFamily = FontFamily.Serif, modifier = Modifier.weight(1f))
                    TextButton({ configuring = true }, enabled = !downloading) { Text("Server") }
                }
                Text(source.root.host, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 12.dp, bottom = 12.dp))
                if (searchTemplate != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(query, { query = it }, Modifier.weight(1f), label = { Text("Search books") },
                            enabled = !downloading, singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { search() }))
                        TextButton(::search, enabled = query.isNotBlank() && !downloading) { Text("Search") }
                    }
                }
                if (downloading || (page == null && failure == null)) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 14.dp))
                }
                failure?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp))
                    if (page == null) TextButton({ revision++ }) { Text("Retry") }
                }
                val loaded = page
                if (loaded != null) key(location) {
                    LazyColumn(contentPadding = PaddingValues(vertical = 12.dp)) {
                        if (loaded.entries.isEmpty()) item { Text("No EPUBs or sections on this page.") }
                        items(loaded.entries) { entry ->
                            ListItem(
                                supportingContent = entry.author.takeIf(String::isNotBlank)?.let { { Text(it) } },
                                trailingContent = { Text(if (entry.epub) "EPUB" else "›",
                                    color = MaterialTheme.colorScheme.primary) },
                                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
                                modifier = Modifier.clickable(enabled = !downloading, role = Role.Button,
                                    onClickLabel = if (entry.epub) "Download and open" else "Browse section") {
                                    if (!entry.epub) visit(entry.link)
                                    else {
                                        downloading = true
                                        failure = null
                                        scope.launch {
                                            try {
                                                openBook(importBook(source, entry))
                                            } catch (cancelled: CancellationException) {
                                                throw cancelled
                                            } catch (error: Exception) {
                                                failure = catalogError(error, "Couldn't download or open this EPUB.")
                                            } finally {
                                                downloading = false
                                            }
                                        }
                                    }
                                },
                            ) { Text(entry.title) }
                            HorizontalDivider()
                        }
                        loaded.next?.let { next ->
                            item {
                                OutlinedButton({ visit(next) }, enabled = !downloading,
                                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) { Text("Next page") }
                            }
                        }
                    }
                }
            }
        }
    }
    if (configuring) {
        var draft by rememberSaveable { mutableStateOf(url) }
        var invalid by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { configuring = false }, title = { Text("Calibre-Web server") },
            text = {
                Column {
                    Text("Enter your server URL. Plain HTTP is unencrypted; use it only on a trusted network.")
                    OutlinedTextField(draft, { draft = it; invalid = null },
                        modifier = Modifier.padding(top = 12.dp), label = { Text("Server URL") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        singleLine = true, isError = invalid != null,
                        supportingText = invalid?.let { { Text(it) } })
                }
            },
            confirmButton = {
                TextButton({
                    try {
                        CalibreWebSource(draft)
                        url = draft.trim()
                        preferences.edit().putString("calibreWeb", url).apply()
                        configuring = false
                    } catch (error: IllegalArgumentException) {
                        invalid = error.message
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton({ configuring = false }) { Text("Cancel") } },
        )
    }
}

private fun catalogError(error: Exception, fallback: String): String = when (error) {
    is IOException -> fallback
    is IllegalArgumentException, is IllegalStateException -> error.message ?: fallback
    else -> fallback
}
