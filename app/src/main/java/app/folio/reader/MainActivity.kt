package app.folio.reader

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.NumberFormat
import java.util.Locale
import kotlinx.coroutines.CancellationException

private val PlaybackSelectorHeight = 38.dp
private val PlaybackSelectorVerticalPadding = 7.dp

class MainActivity : ComponentActivity() {
    private val books by lazy { BookStorage(applicationContext) }
    private var pendingEpub by mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingEpub = if (savedInstanceState == null) intent.epubUri()
        else savedInstanceState.getString("pendingEpub")?.let(Uri::parse)
        val transparent = android.graphics.Color.TRANSPARENT
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(transparent),
            navigationBarStyle = SystemBarStyle.dark(transparent),
        )
        setContent {
            FolioTheme {
                ListeningScreen()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.epubUri()?.let { pendingEpub = it }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("pendingEpub", pendingEpub?.toString())
    }

    private fun Intent.epubUri(): Uri? = data?.takeIf {
        action == Intent.ACTION_VIEW &&
            (it.scheme == ContentResolver.SCHEME_CONTENT || it.scheme == ContentResolver.SCHEME_FILE)
    }

    @Composable
    private fun ListeningScreen() {
        val book by ListeningRoom.book.collectAsState()
        val playback by ListeningRoom.playback.collectAsState()
        val epub = pendingEpub
        var restoring by remember { mutableStateOf(book == null) }
        val loading = restoring || epub != null
        var importError by remember { mutableStateOf<String?>(null) }
        var sourcesOpen by rememberSaveable { mutableStateOf(false) }
        var libraryOpen by rememberSaveable { mutableStateOf(false) }
        var continueReadingOpen by rememberSaveable { mutableStateOf(false) }
        var readerOpen by rememberSaveable { mutableStateOf(false) }
        var voicesOpen by rememberSaveable { mutableStateOf(false) }
        var pronunciationsOpen by rememberSaveable { mutableStateOf(false) }
        var menuOpen by remember { mutableStateOf(false) }
        var aboutOpen by rememberSaveable { mutableStateOf(false) }
        var settingsTransferOpen by rememberSaveable { mutableStateOf(false) }
        var narrationStorageOpen by rememberSaveable { mutableStateOf(false) }
        var calibreSyncOpen by rememberSaveable { mutableStateOf(false) }
        fun showBook(value: Book) {
            books.select(value)
            ListeningRoom.book.value = value
            ListeningRoom.send(this, "open")
        }
        LaunchedEffect(epub) {
            if (epub != null) {
                sourcesOpen = false
                libraryOpen = false
                continueReadingOpen = false
                readerOpen = false
                voicesOpen = false
                pronunciationsOpen = false
                menuOpen = false
                aboutOpen = false
                settingsTransferOpen = false
                narrationStorageOpen = false
                calibreSyncOpen = false
                importError = null
                try {
                    val imported = books.import(epub)
                    if (pendingEpub == epub) showBook(imported)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    android.util.Log.w("Folio", "EPUB import failed", failure)
                    if (pendingEpub == epub) {
                        importError = failure.message?.takeIf { failure is IllegalStateException || failure is IllegalArgumentException }
                            ?: "Couldn't open this EPUB. Try another DRM-free book."
                    }
                }
                if (pendingEpub == epub) pendingEpub = null
            } else if (restoring) {
                try {
                    if (ListeningRoom.book.value == null) {
                        val restored = books.restore()
                        if (restored != null && ListeningRoom.book.value == null && pendingEpub == null) showBook(restored)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    android.util.Log.w("Folio", "Book restore failed", failure)
                    if (importError == null) importError = "Couldn't reopen the last book. You can import it again."
                }
                restoring = false
            }
        }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) pendingEpub = uri
        }
        val open: () -> Unit = { picker.launch(arrayOf("application/epub+zip", "application/octet-stream")) }
        if (sourcesOpen) {
            BookSourcesScreen(
                close = { sourcesOpen = false },
                openFile = open,
                importBook = { source, entry -> CalibreSync(applicationContext).import(source, entry) },
                openBook = { value ->
                    importError = null
                    showBook(value)
                    sourcesOpen = false
                    libraryOpen = false
                },
            )
            return
        }
        if (continueReadingOpen) {
            ContinueReadingScreen(
                close = { continueReadingOpen = false },
                open = { value ->
                    showBook(value)
                    continueReadingOpen = false
                    libraryOpen = false
                },
            )
            return
        }
        if (libraryOpen) {
            LibraryScreen(
                books = books,
                selected = book?.id,
                close = { libraryOpen = false },
                add = { sourcesOpen = true },
                continueReading = { continueReadingOpen = true },
                open = { value -> showBook(value); importError = null; libraryOpen = false },
            )
            return
        }
        val readingBook = book
        if (pronunciationsOpen) {
            key(readingBook?.id) {
                PronunciationScreen(readingBook, playback.voice, close = { pronunciationsOpen = false })
            }
            return
        }
        if (voicesOpen && readingBook != null) {
            key(readingBook.id) {
                VoicePicker(readingBook, playback, books, close = { voicesOpen = false })
            }
            return
        }
        if (readerOpen && readingBook != null) {
            key(readingBook.id) {
                ReaderScreen(readingBook, playback, books, close = { readerOpen = false },
                    send = { action, index -> ListeningRoom.send(this, action, index) })
            }
            return
        }
        val colors = MaterialTheme.colorScheme
        FolioScreen {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(start = FolioGutter, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FolioGlyph(FolioIcon.Mark, colors.primary, Modifier.size(28.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    "Folio", style = MaterialTheme.typography.headlineMedium, color = colors.onBackground,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 8.dp).semantics { heading() },
                )
                FilledTonalButton(
                    onClick = { libraryOpen = true }, enabled = !loading, shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    FolioButtonLabel("Library", FolioIcon.Books, iconSize = 17)
                }
                Box(Modifier.padding(start = 4.dp)) {
                    IconButton(onClick = { menuOpen = true }) {
                        FolioGlyph(FolioIcon.More, colors.onBackground, Modifier.size(22.dp), label = "App menu")
                    }
                    DropdownMenu(
                        expanded = menuOpen, onDismissRequest = { menuOpen = false },
                        shape = MaterialTheme.shapes.medium, containerColor = colors.surfaceContainerHigh,
                    ) {
                        DropdownMenuItem(
                            text = { Text("Pronunciations") },
                            leadingIcon = { FolioGlyph(FolioIcon.Speaker, colors.primary, Modifier.size(18.dp)) },
                            onClick = { menuOpen = false; pronunciationsOpen = true },
                        )
                        DropdownMenuItem(
                            text = { Text("Calibre-Web sync") },
                            leadingIcon = { FolioGlyph(FolioIcon.Server, colors.primary, Modifier.size(18.dp)) },
                            enabled = !loading,
                            onClick = { menuOpen = false; calibreSyncOpen = true },
                        )
                        DropdownMenuItem(
                            text = { Text("Narration storage") },
                            leadingIcon = { FolioGlyph(FolioIcon.Speaker, colors.primary, Modifier.size(18.dp)) },
                            onClick = { menuOpen = false; narrationStorageOpen = true },
                        )
                        DropdownMenuItem(
                            text = { Text("Transfer settings") },
                            leadingIcon = { FolioGlyph(FolioIcon.Clipboard, colors.primary, Modifier.size(18.dp)) },
                            onClick = { menuOpen = false; settingsTransferOpen = true },
                        )
                        DropdownMenuItem(
                            text = { Text("About") },
                            leadingIcon = { FolioGlyph(FolioIcon.Info, colors.primary, Modifier.size(18.dp)) },
                            onClick = { menuOpen = false; aboutOpen = true },
                        )
                    }
                }
            }
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(horizontal = FolioGutter),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val current = book
                if (current == null) {
                    Spacer(Modifier.height(10.dp))
                    Artwork(null, Modifier.widthIn(max = 310.dp).fillMaxWidth().aspectRatio(1.15f))
                    Spacer(Modifier.height(30.dp))
                    FolioEyebrow("THE LISTENING ROOM")
                    Text(
                        "Books, brought\nto voice.", style = MaterialTheme.typography.displayMedium,
                        color = colors.onBackground, textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 10.dp).semantics { heading() },
                    )
                    Text(
                        "Turn a DRM-free EPUB into an audiobook. Narration stays on your device.",
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.widthIn(max = 310.dp).padding(top = 14.dp, bottom = 26.dp),
                    )
                    Button(
                        { sourcesOpen = true }, enabled = !loading,
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    ) {
                        Text(
                            if (loading) "Opening book…" else "Choose a book source",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    TextButton(
                        onClick = { importError = null; showBook(sampleBook) }, enabled = !loading,
                        modifier = Modifier.padding(top = 4.dp),
                    ) {
                        Text("Try the sample book", style = MaterialTheme.typography.labelLarge)
                    }
                } else {
                    BookPlayer(current, playback, books, read = { readerOpen = true }, voices = { voicesOpen = true },
                        readEbook = if (current.id == sampleBook.id) null else {
                            { EbookReaderActivity.open(this@MainActivity, current.id, current.title) }
                        },
                        send = { action, index -> ListeningRoom.send(this@MainActivity, action, index) })
                }
                importError?.let { FolioNotice(it, Modifier.padding(top = 14.dp)) }
                if (current != null && loading) {
                    LinearProgressIndicator(
                        Modifier.fillMaxWidth().padding(top = 14.dp).clip(CircleShape),
                        trackColor = colors.outline,
                    )
                }
                Spacer(Modifier.height(28.dp))
            }
        }
        if (aboutOpen) AboutDialog { aboutOpen = false }
        if (settingsTransferOpen) SettingsTransferDialog(books) { settingsTransferOpen = false }
        if (narrationStorageOpen) NarrationStorageDialog { narrationStorageOpen = false }
        if (calibreSyncOpen) CalibreSyncDialog(book) { calibreSyncOpen = false }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun NarrationStorageDialog(close: () -> Unit) {
        var compressed by remember { mutableStateOf(NarrationEncoding.preferred(this) == NarrationEncoding.AAC) }
        var allowAacOnBattery by remember { mutableStateOf(NarrationEncoding.allowAacOnBattery(this)) }
        var prepareWhileCharging by remember { mutableStateOf(NarrationPreparation.enabled(this)) }
        var ahead by remember { mutableStateOf(NarrationPreparation.ahead(this)) }
        FolioDialog(
            onDismiss = close,
            title = "Narration storage",
            icon = FolioIcon.Speaker,
            confirmButton = { TextButton(onClick = close) { Text("Done") } },
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NarrationStorageOption(
                    "Compress new narration (AAC)",
                    "Saves space by compressing new audio. Already saved audio is reused.",
                    compressed,
                ) {
                    compressed = it
                    NarrationEncoding.save(this@MainActivity, if (it) NarrationEncoding.AAC else NarrationEncoding.WAV)
                }
                if (compressed) {
                    NarrationStorageOption(
                        "Allow AAC encoding on battery",
                        "When off, new narration is saved as WAV while unplugged.",
                        allowAacOnBattery,
                    ) {
                        allowAacOnBattery = it
                        NarrationEncoding.saveAllowAacOnBattery(this@MainActivity, it)
                    }
                }
                NarrationStorageOption(
                    "Prepare narration on external power",
                    "Prepares your current book on wired or wireless power, even at a battery charge limit. Playback takes priority.",
                    prepareWhileCharging,
                ) {
                    prepareWhileCharging = it
                    NarrationPreparation.save(this@MainActivity, it)
                }
                if (prepareWhileCharging) {
                    Text("Audio to prepare ahead", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (choice in NarrationAhead.entries) {
                            FilterChip(
                                selected = ahead == choice,
                                onClick = {
                                    if (ahead != choice) {
                                        ahead = choice
                                        NarrationPreparation.saveAhead(this@MainActivity, choice)
                                    }
                                },
                                label = { Text(choice.label) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NarrationStorageOption(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(description, style = MaterialTheme.typography.bodyMedium)
        }
        Switch(checked, onCheckedChange = null)
    }
}

@Composable
private fun BookPlayer(
    book: Book,
    state: Playback,
    books: BookStorage,
    read: () -> Unit,
    voices: () -> Unit,
    readEbook: (() -> Unit)?,
    send: (String, Int) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val chapterIndex = state.chapter.coerceIn(book.chapters.indices)
    val chapter = book.chapters[chapterIndex]
    val number = remember { NumberFormat.getIntegerInstance() }
    val speed = state.speed.toDouble()
    val chapterElapsedMs = if (state.finished) chapter.estimatedDurationMs
        else chapter.estimatedElapsedMs(state.passage, state.passageProgress, state.passageOffsetMs)
    val chapterTime = ListeningTime(chapter.estimatedDurationMs / speed, chapterElapsedMs / speed)
    val bookTime = book.listeningTime(chapterIndex, chapterElapsedMs, state.speed)
    val wordsRead = if (state.finished) chapter.words else chapter.wordsThrough(state.passage, state.passageProgress ?: 0f)
    Spacer(Modifier.height(4.dp))
    Artwork(book, Modifier.widthIn(max = 228.dp).fillMaxWidth().aspectRatio(1f))
    Spacer(Modifier.height(24.dp))
    FolioEyebrow("NOW LISTENING")
    Text(
        book.title, style = MaterialTheme.typography.displaySmall, color = colors.onBackground,
        textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = 8.dp).semantics { heading() },
    )
    Text(
        book.author, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
        textAlign = TextAlign.Center, modifier = Modifier.padding(top = 5.dp),
    )
    Spacer(Modifier.height(22.dp))
    FolioCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FolioEyebrow("CHAPTER ${chapterIndex + 1} OF ${book.chapters.size}", Modifier.weight(1f), letterSpacing = 1)
                Text(
                    when {
                        state.waiting -> "Preparing audio…"
                        state.finished -> "Book finished"
                        state.playing -> "Playing offline"
                        else -> "Offline narration"
                    },
                    color = if (state.playing) colors.primary else colors.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.End, modifier = Modifier.weight(1f),
                )
            }
            Text(
                chapter.title, color = colors.onSurface, style = MaterialTheme.typography.titleMedium,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
            ListeningProgressBar(chapterTime.progress, colors.primary, "Chapter progress", Modifier.padding(top = 14.dp))
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ListeningTimeStat("Elapsed", chapterTime.elapsedMs, Modifier.weight(1f))
                ListeningTimeStat("Chapter total", chapterTime.totalMs, Modifier.weight(1f),
                    alignment = Alignment.CenterHorizontally, textAlign = TextAlign.Center)
                ListeningTimeStat("Left in chapter", chapterTime.remainingMs, Modifier.weight(1f),
                    accent = colors.primary, alignment = Alignment.End, textAlign = TextAlign.End)
            }
            PlaybackControls(book, state, Modifier.padding(top = 16.dp), send = send)
            HorizontalDivider(Modifier.padding(top = 18.dp, bottom = 14.dp), color = colors.outlineVariant)
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(Modifier.weight(1f)) {
                    Surface(
                        onClick = voices, shape = CircleShape,
                        color = colors.primary.copy(alpha = .12f), contentColor = colors.primary,
                    ) {
                        Row(
                            Modifier.heightIn(min = PlaybackSelectorHeight).padding(start = 12.dp, end = 9.dp)
                                .padding(vertical = PlaybackSelectorVerticalPadding),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FolioGlyph(FolioIcon.Speaker, LocalContentColor.current, Modifier.size(15.dp))
                            Spacer(Modifier.width(7.dp))
                            Text(
                                "Narrator: ${state.voice.name}", style = MaterialTheme.typography.labelMedium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, false),
                            )
                            Spacer(Modifier.width(4.dp))
                            FolioGlyph(FolioIcon.Forward, LocalContentColor.current, Modifier.size(13.dp))
                        }
                    }
                }
                SpeedControl(state.speed, send)
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        "Passage ${state.passage.coerceIn(chapter.passages.indices) + 1} of ${chapter.passages.size}",
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium,
                    )
                    Text(
                        "≈ ${number.format(wordsRead)} / ${number.format(chapter.words)} words",
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium,
                    )
                }
                key(book.id) { NarrationCacheReadout(book, state, Modifier.weight(1f)) }
            }
        }
    }
    state.error?.let { FolioNotice(it, Modifier.padding(top = 14.dp)) }
    Row(
        Modifier.fillMaxWidth().padding(top = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val buttonPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
        FolioOutlinedButton(
            read, Modifier.weight(1f).heightIn(min = 52.dp),
            contentPadding = buttonPadding,
        ) {
            FolioButtonLabel("Read along", FolioIcon.Book, iconSize = 18)
        }
        if (readEbook != null) {
            FilledTonalButton(
                readEbook, Modifier.weight(1f).heightIn(min = 52.dp),
                shape = CircleShape, contentPadding = buttonPadding,
            ) {
                FolioButtonLabel("Read ebook", FolioIcon.Books, iconSize = 18)
            }
        }
    }
    key(book.id) { BookmarkControls(book, books, state.canReturnFromBookmark) }
    BookListeningProgress(bookTime, Modifier.fillMaxWidth().padding(top = 18.dp))
    Spacer(Modifier.height(26.dp))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "Chapters", style = MaterialTheme.typography.titleLarge, color = colors.onBackground,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        FolioTag("${book.chapters.size} IN BOOK")
    }
    Spacer(Modifier.height(10.dp))
    book.chapters.forEachIndexed { index, item ->
        val selected = index == chapterIndex
        val duration = remember(item, speed) { formatListeningTime(item.estimatedDurationMs / speed) }
        val background by animateColorAsState(
            if (selected) colors.primary.copy(alpha = .10f) else Color.Transparent, tween(200), label = "chapterRow",
        )
        Row(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(background)
                .clickable(role = Role.Button, onClickLabel = "Play chapter") { send("chapter", index) }
                .semantics { this.selected = selected }
                .heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.widthIn(min = 18.dp), contentAlignment = Alignment.CenterStart) {
                if (selected) {
                    FolioGlyph(FolioIcon.Play, colors.primary, Modifier.size(14.dp))
                } else {
                    Text((index + 1).toString().padStart(2, '0'), color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.labelMedium)
                }
            }
            Column(Modifier.weight(1f).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    item.title, color = if (selected) colors.primary else colors.onBackground,
                    style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${number.format(item.words)} words", color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            Text(
                "≈ $duration",
                color = if (selected) colors.primary else colors.onSurface,
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                textAlign = TextAlign.End, modifier = Modifier.widthIn(max = 112.dp),
            )
        }
    }
}

@Composable
private fun NarrationCacheReadout(book: Book, state: Playback, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    val cachedAhead by remember(context, book) { Narrator.observeCachedAhead(context, book) }
        .collectAsStateWithLifecycle(initialValue = null)
    val activity by Narrator.cacheActivity.collectAsStateWithLifecycle()
    val preparing = activity?.let { it.bookId == book.id && it.voice == state.voice } == true
    val index = book.timeline.index(BookPosition(state.chapter, state.passage))
    val remainingMs = cachedAhead?.takeIf { it.passageIndex == index && it.voice == state.voice }
        ?.remainingMs(state.passageOffsetMs)
    val label = when {
        state.finished -> "No audio cached ahead"
        remainingMs == null -> "Checking saved audio…"
        remainingMs == 0L -> "No audio cached ahead"
        else -> "${formatListeningTime(remainingMs / state.speed.toDouble())} cached ahead"
    }
    Column(
        modifier,
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(label, textAlign = TextAlign.End, style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (preparing) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp)
                Text("Preparing cache…", textAlign = TextAlign.End, style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun ListeningProgressBar(progress: Float, accent: Color, label: String, modifier: Modifier = Modifier) {
    val animated by animateFloatAsState(progress, tween(320), label = label)
    LinearProgressIndicator(
        progress = { animated },
        modifier = modifier.fillMaxWidth().height(6.dp).clip(CircleShape)
            .semantics { contentDescription = label },
        color = accent, trackColor = MaterialTheme.colorScheme.outline, gapSize = 0.dp, drawStopIndicator = {},
    )
}

@Composable
private fun ListeningTimeStat(
    label: String,
    milliseconds: Double,
    modifier: Modifier = Modifier,
    accent: Color = MaterialTheme.colorScheme.onSurface,
    alignment: Alignment.Horizontal = Alignment.Start,
    textAlign: TextAlign = TextAlign.Start,
) {
    Column(
        modifier.semantics(mergeDescendants = true) {},
        horizontalAlignment = alignment, verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            "≈ ${formatListeningTime(milliseconds)}", color = accent, textAlign = textAlign,
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
        )
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = textAlign,
            style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun BookListeningProgress(time: ListeningTime, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    FolioCard(modifier) {
        Column(Modifier.fillMaxWidth().background(FolioFeatureWash).padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FolioIconTile(FolioIcon.Clock, accent = colors.secondary, size = 42)
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    FolioEyebrow("BOOK PROGRESS", Modifier.semantics { heading() }, color = colors.secondary)
                    Text(
                        "≈ ${formatListeningTime(time.remainingMs)} left",
                        color = colors.onSurface,
                        style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum"),
                    )
                }
            }
            ListeningProgressBar(time.progress, colors.secondary, "Book progress", Modifier.padding(top = 14.dp))
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ListeningTimeStat("Elapsed", time.elapsedMs, Modifier.weight(1f))
                ListeningTimeStat("Book total", time.totalMs, Modifier.weight(1f),
                    alignment = Alignment.End, textAlign = TextAlign.End)
            }
            Text(
                "Estimated at your playback speed", color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 12.dp),
            )
        }
    }
}

@Composable
private fun SpeedControl(speed: Float, send: (String, Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.clip(CircleShape).background(colors.surfaceContainerLowest).border(1.dp, colors.outline, CircleShape)
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton({ send("speed", -1) }, Modifier.size(PlaybackSelectorHeight), enabled = speed > MIN_PLAYBACK_SPEED) {
            FolioGlyph(FolioIcon.Minus, LocalContentColor.current, Modifier.size(16.dp), label = "Decrease playback speed")
        }
        Text(
            String.format(Locale.US, "%.2f×", speed), color = colors.onSurface,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.widthIn(min = 44.dp).padding(vertical = PlaybackSelectorVerticalPadding).semantics {
                contentDescription = "Playback speed $speed times"
            },
            textAlign = TextAlign.Center,
        )
        IconButton({ send("speed", 1) }, Modifier.size(PlaybackSelectorHeight), enabled = speed < MAX_PLAYBACK_SPEED) {
            FolioGlyph(FolioIcon.Plus, LocalContentColor.current, Modifier.size(16.dp), label = "Increase playback speed")
        }
    }
}

@Composable
private fun Artwork(book: Book?, modifier: Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    val shape = MaterialTheme.shapes.large
    Box(
        modifier.clip(shape).background(FolioCoverWash).border(1.dp, accent.copy(alpha = .35f), shape),
        contentAlignment = Alignment.Center,
    ) {
        if (book?.cover != null) {
            Image(book.cover.asImageBitmap(), "Cover of ${book.title}", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        } else {
            Canvas(Modifier.fillMaxSize()) {
                val unit = size.minDimension
                val center = Offset(size.width / 2, size.height * .44f)
                for (i in 0..6) drawCircle(
                    accent.copy(alpha = .26f - i * .025f), unit * (.15f + i * .041f), center,
                    style = Stroke(1.dp.toPx()),
                )
                val horizon = size.height * .74f
                for (i in 0..4) {
                    val y = horizon + i * unit * .035f
                    drawLine(accent.copy(alpha = .25f - i * .032f), Offset(unit * .15f, y),
                        Offset(size.width - unit * .15f, y), 1.dp.toPx())
                }
                for ((x, y) in listOf(.19f to .28f, .76f to .21f, .82f to .54f, .28f to .58f)) {
                    drawCircle(accent.copy(alpha = .8f), 1.6.dp.toPx(), Offset(size.width * x, size.height * y))
                }
            }
            FolioGlyph(
                FolioIcon.Mark, accent,
                Modifier.offset(y = (-12).dp).size(if (book == null) 72.dp else 58.dp),
            )
            FolioEyebrow(
                if (book == null) "FOLIO / 01" else "FOLIO EDITION",
                Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp).alpha(.9f),
                letterSpacing = 3,
            )
        }
    }
}
