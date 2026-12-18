package app.folio.reader

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
internal fun AboutDialog(close: () -> Unit) {
    val context = LocalContext.current
    @Suppress("DEPRECATION")
    val installed = remember(context) { context.packageManager.getPackageInfo(context.packageName, 0) }
    val appName = remember(context) { context.applicationInfo.loadLabel(context.packageManager).toString() }
    val debug = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    val colors = MaterialTheme.colorScheme
    var linkError by remember { mutableStateOf(false) }

    FolioDialog(
        onDismiss = close,
        title = "About $appName",
        icon = FolioIcon.Mark,
        confirmButton = { TextButton(onClick = close) { Text("Close") } },
        dismissButton = {
            TextButton(onClick = {
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/pbek/folio")))
                    linkError = false
                } catch (_: ActivityNotFoundException) {
                    linkError = true
                }
            }) { Text("View on GitHub") }
        },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    "Turn DRM-free EPUBs into audiobooks with narration that runs on your device.",
                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                )
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        FolioCard(Modifier.fillMaxWidth()) {
                            Column(
                                Modifier.fillMaxWidth().background(FolioFeatureWash).padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                FolioEyebrow("INSTALLED VERSION", color = colors.secondary, letterSpacing = 1)
                                Text(
                                    installed.versionName.orEmpty().ifBlank { "Unknown" }, color = colors.onSurface,
                                    style = MaterialTheme.typography.headlineMedium,
                                )
                            }
                        }
                        FolioInset {
                            AboutDetail("Build type", if (debug) "Debug" else "Release")
                            AboutDetail("Version code", installed.longVersionCode.toString())
                            AboutDetail("License", "GPL-3.0-only")
                            HorizontalDivider(Modifier.padding(vertical = 3.dp), color = colors.outlineVariant)
                            Text("Application ID", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                            Text(installed.packageName, color = colors.onSurface, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (linkError) FolioNotice("No browser is available to open the project page.")
            }
        },
    )
}

@Composable
private fun AboutDetail(label: String, value: String) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            label, Modifier.weight(.42f), color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            value, Modifier.weight(.58f), color = colors.onSurface, textAlign = TextAlign.End,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
