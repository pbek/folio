package app.folio.reader

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.edit

@Composable
internal fun BookSourcesScreen(
    close: () -> Unit,
    openFile: () -> Unit,
    importBook: suspend (EbookSource, CatalogEntry) -> Book,
    openBook: (Book) -> Unit,
) {
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("ebookSources", Context.MODE_PRIVATE) }
    var url by remember { mutableStateOf(preferences.getString("calibreWeb", null)) }
    var browsing by rememberSaveable { mutableStateOf(false) }
    var configuring by rememberSaveable { mutableStateOf(false) }
    val savedUrl = url
    val savedServer = remember(savedUrl) { savedUrl?.let { runCatching { CalibreWebSource(it) }.getOrNull() } }
    if (browsing && savedUrl != null && savedServer != null) {
        CatalogScreen(savedUrl, close = { browsing = false }, editServer = { configuring = true },
            importBook = importBook, openBook = openBook)
    } else {
        BackHandler(onBack = close)
        SourcePicker(close = close, openFile = openFile, server = savedServer?.root?.authority,
            openCalibre = { if (savedServer == null) configuring = true else browsing = true })
    }
    if (configuring) {
        CalibreServerDialog(
            url = savedUrl, close = { configuring = false },
            save = {
                preferences.edit { putString("calibreWeb", it) }
                url = it
                browsing = true
                configuring = false
            },
            remove = {
                preferences.edit { remove("calibreWeb") }
                url = null
                browsing = false
                configuring = false
            },
        )
    }
}

@Composable
private fun SourcePicker(close: () -> Unit, openFile: () -> Unit, server: String?, openCalibre: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    FolioScreen {
        FolioTopBar(back = close, modifier = Modifier.padding(horizontal = 14.dp), action = {
            Text(
                "F O L I O   /   L I B R A R Y", color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(end = 12.dp),
            )
        })
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 22.dp)) {
            Surface(
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, colors.outline),
                color = Color.Transparent,
            ) {
                Row(
                    Modifier.fillMaxWidth()
                        .background(Brush.horizontalGradient(listOf(Color(0xFF3B3048), Color(0xFF26283A))))
                        .padding(22.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        FolioEyebrow("ADD TO FOLIO")
                        Text(
                            "Book sources", style = MaterialTheme.typography.displaySmall, color = colors.onSurface,
                            modifier = Modifier.padding(top = 8.dp).semantics { heading() },
                        )
                        Text(
                            "Bring your next listen to Folio.", color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                    FolioGlyph(FolioIcon.Books, colors.primary, Modifier.padding(start = 12.dp).size(52.dp))
                }
            }
            Spacer(Modifier.height(26.dp))
            FolioEyebrow("CHOOSE A SOURCE", color = colors.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            SourceCard(FolioIcon.File, "On this device", "Open a DRM-free EPUB from Files.",
                "LOCAL FILE", colors.primary, openFile)
            Spacer(Modifier.height(12.dp))
            SourceCard(FolioIcon.Server, "Calibre-Web",
                server ?: "Browse and download from your own library.",
                if (server == null) "SETUP REQUIRED" else "SAVED SERVER",
                colors.secondary, openCalibre)
            Spacer(Modifier.height(22.dp))
            Text(
                "Once imported, books are narrated on this device. No connection is needed to listen.",
                color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SourceCard(
    icon: FolioIcon, title: String, subtitle: String, status: String, accent: Color, open: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    FolioCard(Modifier.fillMaxWidth(), onClick = open, onClickLabel = title) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            FolioIconTile(icon, accent = accent, size = 48)
            Column(Modifier.weight(1f)) {
                Text(title, color = colors.onSurface, style = MaterialTheme.typography.titleMedium)
                Text(
                    subtitle, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp),
                )
                Box(
                    Modifier.padding(top = 9.dp).background(accent.copy(alpha = .1f), CircleShape)
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                ) {
                    Text(status, color = accent, style = MaterialTheme.typography.labelSmall)
                }
            }
            FolioGlyph(FolioIcon.Forward, colors.onSurfaceVariant, Modifier.size(18.dp))
        }
    }
}

@Composable
private fun CalibreServerDialog(url: String?, close: () -> Unit, save: (String) -> Unit, remove: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    var draft by rememberSaveable { mutableStateOf(url.orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }
    fun submit() {
        val address = draft.trim()
        try {
            CalibreWebSource(address)
            save(address)
        } catch (invalid: IllegalArgumentException) {
            error = invalid.message
        }
    }
    FolioDialog(
        onDismiss = close,
        title = "Calibre-Web",
        icon = FolioIcon.Server,
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Enter your Calibre-Web server address to browse its library.",
                    color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    draft, { draft = it; error = null }, Modifier.fillMaxWidth().padding(top = 14.dp),
                    label = { Text("Server URL") },
                    placeholder = { Text("https://books.example.com") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { if (draft.isNotBlank()) submit() }),
                    singleLine = true, isError = error != null,
                    shape = MaterialTheme.shapes.small,
                    supportingText = {
                        Text(
                            error ?: "Use plain HTTP only on a trusted network.",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    },
                )
                if (url != null) TextButton(
                    remove, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 8.dp),
                ) {
                    FolioGlyph(FolioIcon.Trash, colors.error, Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Remove saved server", color = colors.error, style = MaterialTheme.typography.labelLarge)
                }
            }
        },
        confirmButton = { Button(::submit, enabled = draft.isNotBlank()) { Text("Save and browse") } },
        dismissButton = { TextButton(close) { Text("Cancel") } },
    )
}
