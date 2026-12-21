package app.folio.reader

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
internal fun SettingsTransferDialog(books: BookStorage, close: () -> Unit) {
    val context = LocalContext.current
    val store = remember(context, books) { GlobalSettingsStore(context, books) }
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    var pendingImport by remember { mutableStateOf<GlobalSettings?>(null) }
    var notice by remember { mutableStateOf<Pair<String, FolioNoticeTone>?>(null) }
    val incoming = pendingImport
    if (incoming != null) {
        var options by remember(incoming) { mutableStateOf(SettingsImportOptions()) }
        FolioDialog(
            onDismiss = { pendingImport = null },
            title = "Import settings",
            icon = FolioIcon.Clipboard,
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("Choose which settings to replace on this device.")
                    val pronunciationCount = incoming.pronunciations.size
                    ImportOption(
                        "All-books pronunciations",
                        if (pronunciationCount == 0) "None in export; clears saved entries" else "$pronunciationCount in the export",
                        options.pronunciations,
                    ) { options = options.copy(pronunciations = it) }
                    val narratorCount = incoming.favoriteVoiceIds.size
                    ImportOption(
                        "Favorite narrators",
                        if (narratorCount == 0) "None in export; clears saved favorites" else "$narratorCount in the export",
                        options.favoriteNarrators,
                    ) { options = options.copy(favoriteNarrators = it) }
                    ImportOption("Ebook appearance", "Theme and text size", options.ebookAppearance) {
                        options = options.copy(ebookAppearance = it)
                    }
                }
            },
            confirmButton = {
                Button(enabled = options.hasSelection, onClick = {
                    store.save(incoming, options)
                    pendingImport = null
                    notice = "Imported Folio settings." to FolioNoticeTone.Success
                }) { Text("Import") }
            },
            dismissButton = { TextButton({ pendingImport = null }) { Text("Cancel") } },
        )
    } else {
        FolioDialog(
            onDismiss = close,
            title = "Transfer settings",
            icon = FolioIcon.Clipboard,
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Transfer all-books pronunciations, favorite narrators, and ebook appearance between Folio installations.")
                    Text("Book data and Calibre-Web settings stay on this device.")
                    OutlinedButton(onClick = {
                        notice = try {
                            clipboard.setPrimaryClip(ClipData.newPlainText("Folio settings", store.load().toJson()))
                            "Copied Folio settings." to FolioNoticeTone.Success
                        } catch (invalid: IllegalArgumentException) {
                            (invalid.message ?: "Couldn’t copy Folio settings.") to FolioNoticeTone.Error
                        } catch (_: SecurityException) {
                            "Couldn’t write to the clipboard." to FolioNoticeTone.Error
                        }
                    }) { Text("Copy settings") }
                    OutlinedButton(onClick = {
                        notice = null
                        try {
                            val clip = clipboard.primaryClip
                            val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text
                            require(!text.isNullOrBlank()) { "Copy a Folio settings export first." }
                            pendingImport = GlobalSettings.fromJson(text)
                        } catch (invalid: IllegalArgumentException) {
                            notice = (invalid.message ?: "Couldn’t read Folio settings.") to FolioNoticeTone.Error
                        } catch (_: SecurityException) {
                            notice = "Couldn’t read the clipboard." to FolioNoticeTone.Error
                        }
                    }) { Text("Paste settings") }
                    notice?.let { (text, tone) -> FolioNotice(text, tone = tone) }
                }
            },
            confirmButton = { TextButton(onClick = close) { Text("Close") } },
        )
    }
}
