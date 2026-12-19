package app.folio.reader

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.floor
import org.readium.r2.navigator.preferences.Theme
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Locator

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EbookReaderScreen(
    title: String,
    contents: List<Link>,
    locator: Locator?,
    ready: Boolean,
    appearance: EbookAppearance,
    error: String?,
    externalLink: Uri?,
    close: () -> Unit,
    previous: () -> Unit,
    next: () -> Unit,
    jump: (Link) -> Unit,
    jumpToListening: (() -> Unit)?,
    jumpingToListening: Boolean,
    notices: SnackbarHostState,
    fullScreen: Boolean,
    showFullScreenExit: Boolean,
    enterFullScreen: () -> Unit,
    exitFullScreen: () -> Unit,
    setAppearance: (EbookAppearance) -> Unit,
    dismissLink: () -> Unit,
    openLink: () -> Unit,
    bookmarks: @Composable (dismiss: () -> Unit) -> Unit,
    pages: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var panel by rememberSaveable { mutableStateOf<ReaderPanel?>(null) }
    var showingBookmarks by rememberSaveable { mutableStateOf(false) }
    val entries = remember(contents) { flattenContents(contents) }
    val section = remember(entries, locator) { currentEntry(entries, locator) }
    val progress = locator?.locations?.totalProgression?.coerceIn(0.0, 1.0)
    val pageColor = if (error == null) Color(appearance.theme.backgroundColor) else colors.surfaceContainerLow
    FolioScreen(
        modifier = if (fullScreen) Modifier.background(pageColor) else Modifier,
        maxWidth = if (fullScreen) null else 920,
    ) {
        if (!fullScreen) {
            FolioTopBar(back = close, title = title, compactBack = true) {
                if (jumpToListening != null) {
                    val label = "Jump to listening position"
                    TooltipBox(
                        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
                        tooltip = { PlainTooltip { Text(label) } },
                        state = rememberTooltipState(),
                    ) {
                        FilledTonalIconButton(
                            onClick = jumpToListening,
                            enabled = ready && !jumpingToListening,
                            modifier = Modifier.semantics { contentDescription = label },
                        ) {
                            if (jumpingToListening) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                FolioGlyph(FolioIcon.Headphones, LocalContentColor.current, Modifier.size(20.dp))
                            }
                        }
                    }
                }
                EbookBookmarkButton(ready) { showingBookmarks = true }
                TextButton(
                    { panel = ReaderPanel.Appearance }, enabled = ready,
                    modifier = Modifier.padding(end = 4.dp).semantics { contentDescription = "Reading appearance" },
                ) {
                    Text("Aa", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        val frame = if (fullScreen) Modifier else Modifier.padding(horizontal = 10.dp).clip(MaterialTheme.shapes.large)
        Box(
            Modifier.weight(1f).fillMaxWidth().then(frame).background(pageColor),
        ) {
            pages()
            if (error != null) {
                FolioNotice(error, Modifier.align(Alignment.Center).padding(20.dp))
            } else if (!ready) {
                Column(
                    Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    val ink = Color(appearance.theme.contentColor)
                    CircularProgressIndicator(Modifier.size(26.dp), color = ink, strokeWidth = 2.dp)
                    Text("Opening ebook…", style = MaterialTheme.typography.labelLarge, color = ink)
                }
            }
            SnackbarHost(notices, Modifier.align(Alignment.BottomCenter).padding(horizontal = 10.dp))
            if (fullScreen) {
                EbookFullScreenActions(
                    modifier = Modifier.align(Alignment.TopEnd).padding(10.dp),
                    visible = showFullScreenExit,
                    bookmarks = { showingBookmarks = true },
                    exit = exitFullScreen,
                )
            }
        }
        if (!fullScreen) {
            Column(Modifier.fillMaxWidth().padding(start = FolioGutter, end = FolioGutter, top = 10.dp, bottom = 5.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        locator?.title?.takeIf { it.isNotBlank() } ?: entries.getOrNull(section)?.title ?: "Read ebook",
                        Modifier.weight(1f), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (progress != null) {
                        Text("${floor(progress * 100).toInt()}%", Modifier.padding(start = 10.dp),
                            color = colors.primary, style = MaterialTheme.typography.labelMedium)
                    }
                }
                LinearProgressIndicator(
                    progress = { progress?.toFloat() ?: 0f },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(3.dp).clip(CircleShape),
                    trackColor = colors.outlineVariant,
                )
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(previous, enabled = ready) {
                        FolioGlyph(FolioIcon.Back, LocalContentColor.current, Modifier.size(20.dp), label = "Previous page")
                    }
                    Row(
                        Modifier.weight(1f),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton({ panel = ReaderPanel.Contents }, enabled = ready && entries.isNotEmpty(),
                            modifier = Modifier.weight(1f, fill = false)) {
                            FolioButtonLabel("Contents", FolioIcon.Books)
                        }
                        EbookFullScreenButton(fullScreen = false, onClick = enterFullScreen, enabled = ready)
                    }
                    IconButton(next, enabled = ready) {
                        FolioGlyph(FolioIcon.Forward, LocalContentColor.current, Modifier.size(20.dp), label = "Next page")
                    }
                }
            }
        }
    }

    if (showingBookmarks && ready) bookmarks { showingBookmarks = false }
    panel?.takeIf { ready }?.let { visible ->
        ModalBottomSheet(onDismissRequest = { panel = null }, containerColor = colors.surfaceContainerHigh) {
            when (visible) {
                ReaderPanel.Contents -> EbookContents(entries, section) { link ->
                    jump(link)
                    panel = null
                }
                ReaderPanel.Appearance -> EbookAppearanceControls(appearance, setAppearance)
            }
        }
    }
    if (externalLink != null) {
        FolioDialog(
            onDismiss = dismissLink,
            title = "Open link in browser?",
            icon = FolioIcon.Forward,
            text = { Text(externalLink.host ?: externalLink.toString()) },
            confirmButton = { Button(openLink) { Text("Open link") } },
            dismissButton = { TextButton(dismissLink) { Text("Cancel") } },
        )
    }
}

@Composable
private fun EbookFullScreenActions(modifier: Modifier, visible: Boolean, bookmarks: () -> Unit, exit: () -> Unit) {
    AnimatedVisibility(visible = visible, modifier = modifier, enter = fadeIn(), exit = fadeOut()) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            EbookBookmarkButton(enabled = true, onClick = bookmarks)
            EbookFullScreenButton(fullScreen = true, onClick = exit)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EbookBookmarkButton(enabled: Boolean, onClick: () -> Unit) {
    val label = "Bookmarks"
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState(),
    ) {
        FilledTonalIconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.semantics { contentDescription = label },
        ) {
            FolioGlyph(FolioIcon.Bookmark, LocalContentColor.current, Modifier.size(20.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EbookFullScreenButton(
    fullScreen: Boolean,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    val label = if (fullScreen) "Exit full screen" else "Full screen"
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
            if (fullScreen) TooltipAnchorPosition.Below else TooltipAnchorPosition.Above,
        ),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState(),
    ) {
        FilledTonalIconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.semantics { contentDescription = label },
        ) {
            FolioGlyph(
                if (fullScreen) FolioIcon.ExitFullScreen else FolioIcon.FullScreen,
                LocalContentColor.current, Modifier.size(20.dp),
            )
        }
    }
}

private enum class ReaderPanel { Contents, Appearance }

private data class ContentsEntry(val link: Link, val title: String, val depth: Int)

private fun flattenContents(links: List<Link>): List<ContentsEntry> = buildList {
    fun append(entries: List<Link>, depth: Int) {
        for (link in entries) {
            val label = link.title?.takeIf { it.isNotBlank() } ?: "Section ${size + 1}"
            add(ContentsEntry(link, label, depth))
            append(link.children, depth + 1)
        }
    }
    append(links, 0)
}

private fun currentEntry(entries: List<ContentsEntry>, locator: Locator?): Int {
    val href = locator?.href?.toString()?.substringBefore('#') ?: return -1
    val fragment = locator.locations.fragments.firstOrNull()
    if (fragment != null) {
        val exact = entries.indexOfFirst { it.link.href.toString() == "$href#$fragment" }
        if (exact >= 0) return exact
    }
    return entries.indexOfFirst { it.link.href.toString().substringBefore('#') == href }
}

@Composable
private fun EbookContents(entries: List<ContentsEntry>, current: Int, jump: (Link) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = FolioGutter)) {
        FolioEyebrow("BROWSE THE BOOK")
        Text("Contents", style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp).semantics { heading() })
        LazyColumn(
            state = rememberLazyListState(initialFirstVisibleItemIndex = current.coerceAtLeast(0)),
            contentPadding = PaddingValues(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            itemsIndexed(entries) { index, entry ->
                val active = index == current
                Surface(
                    onClick = { jump(entry.link) },
                    modifier = Modifier.fillMaxWidth().semantics { selected = active },
                    shape = MaterialTheme.shapes.medium,
                    color = if (active) colors.primary.copy(alpha = .14f) else Color.Transparent,
                    contentColor = if (active) colors.primary else colors.onSurface,
                ) {
                    Row(
                        Modifier.padding(start = (14 + 12 * entry.depth.coerceAtMost(5)).dp, end = 12.dp)
                            .heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(entry.title, Modifier.weight(1f).padding(vertical = 10.dp),
                            style = MaterialTheme.typography.bodyMedium)
                        if (active) FolioGlyph(FolioIcon.Check, colors.primary, Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun EbookAppearanceControls(appearance: EbookAppearance, update: (EbookAppearance) -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
        .padding(start = FolioGutter, end = FolioGutter, bottom = 24.dp)) {
        FolioEyebrow("MAKE IT YOURS")
        Text("Reading appearance", style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(top = 4.dp, bottom = 14.dp).semantics { heading() })
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Text size", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            IconButton({ update(appearance.copy(textSize = appearance.textSize - 10)) }, enabled = appearance.textSize > 80) {
                FolioGlyph(FolioIcon.Minus, LocalContentColor.current, Modifier.size(18.dp), label = "Smaller text")
            }
            Text("${appearance.textSize}%", style = MaterialTheme.typography.labelLarge)
            IconButton({ update(appearance.copy(textSize = appearance.textSize + 10)) }, enabled = appearance.textSize < 200) {
                FolioGlyph(FolioIcon.Plus, LocalContentColor.current, Modifier.size(18.dp), label = "Larger text")
            }
        }
        Text("Page color", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 10.dp))
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((theme, name) in listOf(Theme.LIGHT to "Paper", Theme.SEPIA to "Sepia", Theme.DARK to "Night")) {
                FilterChip(
                    selected = appearance.theme == theme,
                    onClick = { update(appearance.copy(theme = theme)) },
                    label = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = {
                        Box(Modifier.size(12.dp).clip(CircleShape).background(Color(theme.backgroundColor)))
                    },
                )
            }
        }
    }
}
