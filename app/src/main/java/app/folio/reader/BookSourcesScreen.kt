package app.folio.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun BookSourcesScreen(
    close: () -> Unit,
    openFile: () -> Unit,
    importBook: suspend (EbookSource, CatalogEntry) -> Book,
    openBook: (Book) -> Unit,
) {
    val context = LocalContext.current
    val settings = remember(context) { CalibreWebSettings(context) }
    var server by remember(settings) { mutableStateOf(settings.load()) }
    var browsing by rememberSaveable { mutableStateOf(false) }
    var configuring by rememberSaveable { mutableStateOf(false) }
    val source = remember(server) {
        server?.let { runCatching { it.source() }.getOrNull() }
    }
    if (browsing && source != null) {
        CatalogScreen(source, close = { browsing = false }, editServer = { configuring = true },
            importBook = importBook, openBook = openBook)
    } else {
        BackHandler(onBack = close)
        SourcePicker(close = close, openFile = openFile, server = source?.root?.authority,
            openCalibre = { if (source == null) configuring = true else browsing = true })
    }
    if (configuring) {
        CalibreServerDialog(
            server = server, close = { configuring = false },
            save = {
                settings.save(it)
                server = it
                browsing = true
                configuring = false
                if (it.syncColumn != null) {
                    runCatching { CalibreSync.schedule(context, null) }.onFailure { failure ->
                        android.util.Log.w("Folio", "Could not schedule Calibre-Web sync", failure)
                    }
                }
            },
            remove = {
                settings.remove()
                server = null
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
        FolioTopBar(back = close) {
            FolioEyebrow(
                "FOLIO / LIBRARY", Modifier.padding(end = 12.dp),
                color = colors.onSurfaceVariant, letterSpacing = 3,
            )
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = FolioGutter)) {
            Surface(
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, colors.outline),
                color = Color.Transparent,
            ) {
                Row(
                    Modifier.fillMaxWidth().background(FolioFeatureWash).padding(22.dp),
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
private fun CalibreServerDialog(
    server: CalibreWebServer?,
    close: () -> Unit,
    save: (CalibreWebServer) -> Unit,
    remove: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var url by rememberSaveable { mutableStateOf(server?.url.orEmpty()) }
    var httpSignInUrl by rememberSaveable { mutableStateOf(server?.takeIf { it.allowHttpSignIn }?.url) }
    var username by rememberSaveable { mutableStateOf(server?.username.orEmpty()) }
    var sync by rememberSaveable { mutableStateOf(server?.syncColumn != null) }
    var mirrorReadStatus by rememberSaveable { mutableStateOf(server?.mirrorReadStatus == true) }
    var column by rememberSaveable { mutableStateOf(server?.syncColumn ?: "Folio Data") }
    var password by remember { mutableStateOf("") }
    var error by remember {
        mutableStateOf(if (server != null && server.username.isNotEmpty() && server.password == null) {
            "The saved password couldn't be read. Enter it again to sign in."
        } else null)
    }
    val savedPassword = server?.takeIf { url.trim() == it.url && username.trim() == it.username }?.password
    val isHttp = url.trim().startsWith("http://")
    val allowHttpSignIn = isHttp && httpSignInUrl == url.trim()
    fun submit() {
        focus.clearFocus()
        keyboard?.hide()
        val address = url.trim()
        val account = username.trim()
        val secret = password.ifEmpty { savedPassword.orEmpty() }
        val updated = CalibreWebServer(
            address, account, secret.takeIf(String::isNotEmpty),
            syncColumn = column.trim().takeIf { sync },
            allowHttpSignIn = allowHttpSignIn,
            mirrorReadStatus = sync && mirrorReadStatus,
        )
        try {
            require(address.isNotEmpty()) { "Enter the Calibre-Web server URL." }
            updated.source()
            require(!sync || (account.isNotBlank() && secret.isNotEmpty() && column.isNotBlank())) {
                "Progress sync needs a signed-in account and the custom column’s display name."
            }
        } catch (invalid: IllegalArgumentException) {
            error = invalid.message
            return
        }
        runCatching { save(updated) }
            .onFailure {
                android.util.Log.w("Folio", "Could not save the Calibre-Web settings", it)
                error = "Couldn’t save the Calibre-Web settings. Try again."
            }
    }
    FolioDialog(
        onDismiss = close,
        title = "Calibre-Web",
        icon = FolioIcon.Server,
        text = {
            Column {
                error?.let {
                    FolioNotice(it, Modifier.padding(bottom = 10.dp).semantics { liveRegion = LiveRegionMode.Polite })
                }
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    Text(
                        "Enter your server address. Leave both sign-in fields blank for guest access.",
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedTextField(
                        url, {
                            if (it.trim() != url.trim()) httpSignInUrl = null
                            url = it
                            error = null
                        }, Modifier.fillMaxWidth().padding(top = 14.dp),
                        label = { Text("Server URL") },
                        placeholder = { Text("https://books.example.com") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                        singleLine = true,
                        shape = MaterialTheme.shapes.small,
                    )
                    OutlinedTextField(
                        username, { username = it; error = null }, Modifier.fillMaxWidth().padding(top = 8.dp),
                        label = { Text("Username") },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        singleLine = true,
                        shape = MaterialTheme.shapes.small,
                    )
                    OutlinedTextField(
                        password, { password = it; error = null }, Modifier.fillMaxWidth().padding(top = 8.dp),
                        label = { Text(if (savedPassword == null) "Password" else "Password (saved)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { submit() }),
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        shape = MaterialTheme.shapes.small,
                    )
                    if (isHttp) {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 8.dp)
                                .toggleable(allowHttpSignIn, role = Role.Switch) { allowed ->
                                    httpSignInUrl = url.trim().takeIf { allowed }
                                    error = null
                                },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Allow HTTP sign-in", Modifier.weight(1f))
                            Switch(allowHttpSignIn, onCheckedChange = null)
                        }
                        Text(
                            "HTTP sends your password and session cookies unencrypted. Enable only on a trusted network.",
                            color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 8.dp)
                            .toggleable(sync, role = Role.Switch) { sync = it; error = null },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Sync progress and pronunciations", Modifier.weight(1f))
                        Switch(sync, onCheckedChange = null)
                    }
                    if (sync) {
                        OutlinedTextField(
                            column, { column = it; error = null }, Modifier.fillMaxWidth(),
                            label = { Text("Custom column display name") },
                            singleLine = true,
                            supportingText = { Text("Use the display name for #folio_data. Progress is shared in the Calibre library.") },
                        )
                        Row(
                            Modifier.fillMaxWidth().padding(top = 8.dp)
                                .toggleable(mirrorReadStatus, role = Role.Switch) { mirrorReadStatus = it },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Mark finished books as Read on Calibre-Web", Modifier.weight(1f))
                            Switch(mirrorReadStatus, onCheckedChange = null)
                        }
                    }
                    if (server != null) TextButton(
                        remove, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 8.dp),
                        colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
                    ) {
                        FolioButtonLabel("Remove saved server", FolioIcon.Trash)
                    }
                }
            }
        },
        confirmButton = { Button(::submit) { Text("Save and browse") } },
        dismissButton = { TextButton(close) { Text("Cancel") } },
    )
}
