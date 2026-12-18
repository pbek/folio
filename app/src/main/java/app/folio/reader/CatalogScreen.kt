package app.folio.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.IOException
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun CatalogScreen(
    url: String,
    close: () -> Unit,
    editServer: () -> Unit,
    importBook: suspend (EbookSource, CatalogEntry) -> Book,
    openBook: (Book) -> Unit,
) {
    val source = remember(url) { CalibreWebSource(url) }
    var history by remember(source) { mutableStateOf(listOf(source.root)) }
    val location = history.last()
    var page by remember(source, location) { mutableStateOf<CatalogPage?>(null) }
    var searchTemplate by remember(source) { mutableStateOf<String?>(null) }
    var query by rememberSaveable(url) { mutableStateOf("") }
    var revision by remember { mutableIntStateOf(0) }
    var failure by remember(source, location) { mutableStateOf<String?>(null) }
    var downloading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val colors = MaterialTheme.colorScheme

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
    BackHandler { if (!downloading) back() }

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
    FolioScreen {
        FolioTopBar(::back, backEnabled = !downloading, modifier = Modifier.padding(horizontal = 14.dp), action = {
            TextButton(
                editServer, enabled = !downloading,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            ) {
                FolioGlyph(FolioIcon.Server, LocalContentColor.current, Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text("Server", style = MaterialTheme.typography.labelLarge)
            }
        })
        Column(Modifier.fillMaxSize().padding(horizontal = 22.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FolioIconTile(FolioIcon.Server, size = 42)
                Column {
                    Text("Calibre-Web", style = MaterialTheme.typography.headlineSmall, color = colors.onBackground)
                    Text(
                        source.root.host, color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (searchTemplate != null) {
                Row(
                    Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        query, { query = it }, Modifier.weight(1f),
                        label = { Text("Search books") },
                        leadingIcon = { FolioGlyph(FolioIcon.Search, colors.onSurfaceVariant, Modifier.size(19.dp)) },
                        enabled = !downloading, singleLine = true,
                        shape = CircleShape,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { search() }),
                    )
                    TextButton(::search, enabled = query.isNotBlank() && !downloading) {
                        Text("Search", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            if (downloading || (page == null && failure == null)) {
                LinearProgressIndicator(
                    Modifier.fillMaxWidth().padding(top = 16.dp).height(4.dp).clip(CircleShape),
                    trackColor = colors.outlineVariant,
                )
            }
            failure?.let {
                FolioNotice(it, Modifier.padding(top = 16.dp))
                if (page == null) TextButton({ revision++ }, Modifier.padding(top = 4.dp)) {
                    Text("Retry", style = MaterialTheme.typography.labelLarge)
                }
            }
            val loaded = page
            if (loaded != null) key(location) {
                LazyColumn(
                    contentPadding = PaddingValues(top = 14.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (loaded.entries.isEmpty()) item {
                        FolioInset {
                            Text(
                                "No EPUBs or sections on this page.", color = colors.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                    items(loaded.entries) { entry ->
                        ListItem(
                            headlineContent = {
                                Text(entry.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            },
                            supportingContent = entry.author.takeIf(String::isNotBlank)?.let {
                                { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            },
                            leadingContent = {
                                FolioIconTile(
                                    if (entry.epub) FolioIcon.Book else FolioIcon.Books,
                                    accent = if (entry.epub) colors.primary else colors.secondary, size = 40,
                                )
                            },
                            trailingContent = {
                                if (entry.epub) FolioTag("EPUB")
                                else FolioGlyph(FolioIcon.Forward, colors.onSurfaceVariant, Modifier.size(17.dp))
                            },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier.clip(MaterialTheme.shapes.medium).clickable(
                                enabled = !downloading, role = Role.Button,
                                onClickLabel = if (entry.epub) "Download and open" else "Browse section",
                            ) {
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
                        )
                    }
                    loaded.next?.let { next ->
                        item {
                            OutlinedButton(
                                { visit(next) }, enabled = !downloading, shape = CircleShape,
                                border = ButtonDefaults.outlinedButtonBorder(!downloading)
                                    .copy(brush = androidx.compose.ui.graphics.SolidColor(colors.outline)),
                                modifier = Modifier.fillMaxWidth().padding(top = 14.dp).heightIn(min = 50.dp),
                            ) {
                                Text("Next page", style = MaterialTheme.typography.labelLarge)
                                Spacer(Modifier.width(8.dp))
                                FolioGlyph(FolioIcon.Forward, LocalContentColor.current, Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun catalogError(error: Exception, fallback: String): String = when (error) {
    is IOException -> fallback
    is IllegalArgumentException, is IllegalStateException -> error.message ?: fallback
    else -> fallback
}
