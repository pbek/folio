package app.folio.reader

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    val heroShape = RoundedCornerShape(26.dp)
    Surface(Modifier.fillMaxSize(), color = colors.background) {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            listOf(colors.surface, colors.background, colors.background),
        )), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 540.dp).fillMaxWidth().safeDrawingPadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(close, contentPadding = PaddingValues(horizontal = 4.dp)) {
                        SourceArrow(Modifier.size(18.dp), colors.primary, back = true)
                        Spacer(Modifier.width(8.dp))
                        Text("Back")
                    }
                    Text("F O L I O   /   L I B R A R Y", color = colors.onSurfaceVariant,
                        fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                }
                Surface(shape = heroShape, border = BorderStroke(1.dp, colors.outline)) {
                    Row(
                        Modifier.fillMaxWidth().background(Brush.horizontalGradient(
                            listOf(Color(0xFF3B3048), Color(0xFF26283A)),
                        )).padding(22.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            SourceLabel("ADD TO FOLIO", colors.primary)
                            Text("Book sources", fontFamily = FontFamily.Serif, color = colors.onSurface,
                                fontSize = 34.sp, lineHeight = 38.sp,
                                modifier = Modifier.padding(top = 6.dp).semantics { heading() })
                            Text("Bring your next listen to Folio.", color = colors.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 7.dp))
                        }
                        SourceGlyph(SourceIcon.Books, colors.primary, Modifier.padding(start = 10.dp).size(54.dp))
                    }
                }
                Spacer(Modifier.height(26.dp))
                SourceLabel("CHOOSE A SOURCE", colors.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                SourceCard(SourceIcon.File, "On this device", "Open a DRM-free EPUB from Files.",
                    "LOCAL FILE", colors.primary, openFile)
                Spacer(Modifier.height(12.dp))
                SourceCard(SourceIcon.Server, "Calibre-Web",
                    server ?: "Browse and download from your own library.",
                    if (server == null) "SETUP REQUIRED" else "SAVED SERVER",
                    Color(0xFFCEC0F3), openCalibre)
                Spacer(Modifier.height(22.dp))
                Text("Once imported, books are narrated on this device. No connection is needed to listen.",
                    color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 4.dp))
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun SourceCard(
    icon: SourceIcon, title: String, subtitle: String, status: String, accent: Color, open: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    Surface(shape = shape, color = colors.surface, border = BorderStroke(1.dp, colors.outline)) {
        Row(
            Modifier.fillMaxWidth().clip(shape).clickable(role = Role.Button, onClick = open).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(Modifier.size(48.dp).background(accent.copy(alpha = 0.13f), RoundedCornerShape(15.dp)),
                contentAlignment = Alignment.Center) {
                SourceGlyph(icon, accent, Modifier.size(23.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, color = colors.onSurface, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
                Box(Modifier.padding(top = 8.dp).background(accent.copy(alpha = 0.1f), CircleShape)
                    .padding(horizontal = 8.dp, vertical = 3.dp)) {
                    SourceLabel(status, accent)
                }
            }
            SourceArrow(Modifier.size(18.dp), colors.onSurfaceVariant)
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
    AlertDialog(
        onDismissRequest = close,
        icon = {
            Box(Modifier.size(48.dp).background(colors.primary.copy(alpha = 0.12f), RoundedCornerShape(15.dp)),
                contentAlignment = Alignment.Center) {
                SourceGlyph(SourceIcon.Server, colors.primary, Modifier.size(23.dp))
            }
        },
        title = { Text("Calibre-Web", fontFamily = FontFamily.Serif) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Enter your Calibre-Web server address to browse its library.")
                OutlinedTextField(
                    draft, { draft = it; error = null }, Modifier.fillMaxWidth().padding(top = 14.dp),
                    label = { Text("Server URL") },
                    placeholder = { Text("https://books.example.com") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { if (draft.isNotBlank()) submit() }),
                    singleLine = true, isError = error != null,
                    supportingText = { Text(error ?: "Use plain HTTP only on a trusted network.") },
                )
                if (url != null) TextButton(remove, contentPadding = PaddingValues(0.dp)) {
                    Text("Remove saved server", color = colors.error)
                }
            }
        },
        confirmButton = { Button(::submit, enabled = draft.isNotBlank()) { Text("Save and browse") } },
        dismissButton = { TextButton(close) { Text("Cancel") } },
    )
}

@Composable
private fun SourceLabel(text: String, color: Color) {
    Text(text, color = color, fontSize = 10.sp, letterSpacing = 1.25.sp, fontWeight = FontWeight.SemiBold)
}

private enum class SourceIcon { File, Server, Books }

@Composable
private fun SourceGlyph(icon: SourceIcon, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val u = size.minDimension / 24
        val origin = Offset((size.width - u * 24) / 2, (size.height - u * 24) / 2)
        fun p(x: Int, y: Int) = origin + Offset(x * u, y * u)
        fun line(x: Int, y: Int, endX: Int, endY: Int) =
            drawLine(color, p(x, y), p(endX, endY), 1.4f * u, StrokeCap.Round)
        fun box(x: Int, y: Int, w: Int, h: Int) =
            drawRoundRect(color, p(x, y), Size(w * u, h * u), CornerRadius(1.3f * u), style = Stroke(1.4f * u))
        when (icon) {
            SourceIcon.File -> {
                box(5, 3, 14, 18)
                line(8, 9, 16, 9)
                line(8, 13, 16, 13)
                line(8, 17, 12, 17)
            }
            SourceIcon.Server -> {
                box(3, 4, 18, 6)
                box(3, 14, 18, 6)
                for (y in listOf(7, 17)) {
                    drawCircle(color, 0.85f * u, p(7, y))
                    line(14, y, 17, y)
                }
            }
            SourceIcon.Books -> {
                box(3, 4, 5, 15)
                box(8, 6, 5, 13)
                line(16, 5, 21, 18)
                line(2, 21, 22, 21)
            }
        }
    }
}

@Composable
private fun SourceArrow(modifier: Modifier, color: Color, back: Boolean = false) {
    Canvas(modifier) {
        fun p(x: Float, y: Float) = Offset(size.width * (if (back) 1 - x else x), size.height * y)
        if (back) drawLine(color, p(.23f, .5f), p(.75f, .5f), 1.5.dp.toPx(), StrokeCap.Round)
        drawLine(color, p(.42f, .25f), p(.75f, .5f), 1.5.dp.toPx(), StrokeCap.Round)
        drawLine(color, p(.42f, .75f), p(.75f, .5f), 1.5.dp.toPx(), StrokeCap.Round)
    }
}
