package app.folio.reader

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.NumberFormat
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val Ink = Color(0xFF141925)
private val Panel = Color(0xFF202636)
private val Line = Color(0xFF3B4050)
private val Paper = Color(0xFFFFF1E3)
private val Muted = Color(0xFFB8B7C4)
private val Gold = Color(0xFFEFC294)

class MainActivity : ComponentActivity() {
    private val books by lazy { BookStorage(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val transparent = android.graphics.Color.TRANSPARENT
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(transparent),
            navigationBarStyle = SystemBarStyle.dark(transparent),
        )
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Gold, onPrimary = Ink, background = Ink, onBackground = Paper,
                surface = Panel, onSurface = Paper, onSurfaceVariant = Muted, outline = Line,
            )) {
                ListeningScreen()
            }
        }
    }

    @Composable
    private fun ListeningScreen() {
        val book by ListeningRoom.book.collectAsState()
        val playback by ListeningRoom.playback.collectAsState()
        val scope = rememberCoroutineScope()
        var loading by remember { mutableStateOf(book == null) }
        var importError by remember { mutableStateOf<String?>(null) }
        var sourcesOpen by rememberSaveable { mutableStateOf(false) }
        var libraryOpen by rememberSaveable { mutableStateOf(false) }
        var readerOpen by rememberSaveable { mutableStateOf(false) }
        var voicesOpen by rememberSaveable { mutableStateOf(false) }
        fun showBook(value: Book) {
            books.select(value)
            ListeningRoom.book.value = value
            ListeningRoom.send(this, "open")
        }
        LaunchedEffect(Unit) {
            try {
                if (ListeningRoom.book.value == null) {
                    val restored = books.restore()
                    if (restored != null && ListeningRoom.book.value == null) showBook(restored)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                android.util.Log.w("Folio", "Book restore failed", failure)
                importError = "Couldn't reopen the last book. You can import it again."
            } finally {
                loading = false
            }
        }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) scope.launch {
                sourcesOpen = false
                libraryOpen = false
                loading = true
                importError = null
                try {
                    showBook(books.import(uri))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    android.util.Log.w("Folio", "EPUB import failed", failure)
                    importError = failure.message?.takeIf { failure is IllegalStateException || failure is IllegalArgumentException }
                        ?: "Couldn't open this EPUB. Try another DRM-free book."
                } finally {
                    loading = false
                }
            }
        }
        val open: () -> Unit = { picker.launch(arrayOf("application/epub+zip", "application/octet-stream")) }
        if (sourcesOpen) {
            BookSourcesScreen(
                close = { sourcesOpen = false },
                openFile = open,
                importBook = { source, entry -> books.import { source.download(entry) } },
                openBook = { value ->
                    importError = null
                    showBook(value)
                    sourcesOpen = false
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
                open = { value -> showBook(value); importError = null; libraryOpen = false },
            )
            return
        }
        val readingBook = book
        if (voicesOpen && readingBook != null) {
            key(readingBook.id) {
                VoicePicker(readingBook, playback, books, close = { voicesOpen = false })
            }
            return
        }
        if (readerOpen && readingBook != null) {
            key(readingBook.id) {
                ReaderScreen(readingBook, playback, books, close = { readerOpen = false },
                    toggle = { ListeningRoom.send(this, "toggle") })
            }
            return
        }
        Surface(color = Ink, modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF292234), Ink, Ink)))) {
                Column(
                    Modifier.align(Alignment.TopCenter).widthIn(max = 540.dp).fillMaxWidth()
                        .safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 70.dp), verticalAlignment = Alignment.CenterVertically) {
                        CoverMark(Modifier.size(30.dp), Gold)
                        Spacer(Modifier.width(9.dp))
                        Text("Folio", color = Paper, fontSize = 29.sp, fontFamily = FontFamily.Serif)
                        Spacer(Modifier.weight(1f))
                        OutlinedButton({ libraryOpen = true }, enabled = !loading) { Text("Library") }
                    }
                    Spacer(Modifier.height(10.dp))
                    val current = book
                    if (current == null) {
                        Artwork(null, Modifier.widthIn(max = 322.dp).fillMaxWidth().aspectRatio(1.15f))
                        Spacer(Modifier.height(29.dp))
                        Eyebrow("THE LISTENING ROOM")
                        Text("Books, brought\nto voice.", titleStyle(45), textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 8.dp).semantics { heading() })
                        Text("Turn a DRM-free EPUB into an audiobook. Narration stays on your device.",
                            color = Muted, fontSize = 16.sp, lineHeight = 24.sp, textAlign = TextAlign.Center,
                            modifier = Modifier.widthIn(max = 300.dp).padding(top = 14.dp, bottom = 23.dp))
                        Button({ sourcesOpen = true }, enabled = !loading,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                            Text(if (loading) "Opening book…" else "Choose a book source", fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(onClick = { importError = null; showBook(sampleBook) }, enabled = !loading) {
                            Text("Try the sample book")
                        }
                    } else {
                        BookPlayer(current, playback, books, read = { readerOpen = true }, voices = { voicesOpen = true },
                            send = { action, index -> ListeningRoom.send(this@MainActivity, action, index) })
                    }
                    importError?.let { ErrorCard(it) }
                    if (current != null && loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 14.dp))
                    Spacer(Modifier.height(25.dp))
                }
            }
        }
    }
}

@Composable
private fun BookPlayer(book: Book, state: Playback, books: BookStorage, read: () -> Unit, voices: () -> Unit, send: (String, Int) -> Unit) {
    val chapterIndex = state.chapter.coerceIn(book.chapters.indices)
    val chapter = book.chapters[chapterIndex]
    val number = remember { NumberFormat.getIntegerInstance() }
    val wordsRead = if (state.finished) chapter.words else chapter.wordsThrough(state.passage, state.passageProgress)
    Artwork(book, Modifier.widthIn(max = 235.dp).fillMaxWidth().aspectRatio(1f))
    Spacer(Modifier.height(23.dp))
    Eyebrow("NOW LISTENING")
    Text(book.title, titleStyle(33), textAlign = TextAlign.Center, maxLines = 3,
        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp).semantics { heading() })
    Text(book.author, color = Muted, fontSize = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
    Spacer(Modifier.height(20.dp))
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Panel)
            .border(1.dp, Line, RoundedCornerShape(26.dp)).padding(18.dp),
    ) {
        Text(chapter.title, color = Paper, fontWeight = FontWeight.Medium, fontSize = 17.sp, maxLines = 2,
            overflow = TextOverflow.Ellipsis)
        val progress = if (state.finished) 1f else if (chapter.words > 0) wordsRead.toFloat() / chapter.words
            else (state.passage + state.passageProgress) / chapter.passages.size
        LinearProgressIndicator(
            progress = { progress }, modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
            color = Gold, trackColor = Line,
        )
        Row(Modifier.fillMaxWidth().padding(top = 9.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Chapter ${chapterIndex + 1} of ${book.chapters.size}", color = Muted, fontSize = 12.sp)
            Text(when {
                state.waiting -> "Preparing audio…"
                state.finished -> "Book finished"
                state.playing -> "Playing offline"
                else -> "Offline narration"
            }, color = Muted, fontSize = 12.sp)
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 10.dp),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton({ send("chapter", chapterIndex - 1) }, enabled = chapterIndex > 0) {
                Transport("Previous chapter", "previous", if (chapterIndex > 0) Paper else Muted.copy(alpha = 0.45f))
            }
            Spacer(Modifier.width(13.dp))
            FilledIconButton(
                { send("toggle", 0) }, Modifier.size(68.dp),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = Gold, contentColor = Ink),
            ) {
                if (state.waiting) {
                    CircularProgressIndicator(Modifier.size(23.dp).semantics { contentDescription = "Pause narration" },
                        color = Ink, strokeWidth = 2.dp)
                } else {
                    Transport(if (state.playRequested) "Pause narration" else "Play narration",
                        if (state.playRequested) "pause" else "play", Ink)
                }
            }
            Spacer(Modifier.width(13.dp))
            IconButton({ send("chapter", chapterIndex + 1) }, enabled = chapterIndex < book.chapters.lastIndex) {
                Transport("Next chapter", "next", if (chapterIndex < book.chapters.lastIndex) Paper else Muted.copy(alpha = 0.45f))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { send("skip", -1) }, enabled = state.canSkipBack) {
                Text("Back a passage")
            }
            TextButton(onClick = { send("skip", 1) }, enabled = state.canSkipForward) {
                Text("Skip passage")
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                TextButton(onClick = voices, contentPadding = PaddingValues(0.dp)) {
                    Text("Narrator: ${state.voice.name}", fontSize = 13.sp)
                }
                Text("Passage ${state.passage.coerceIn(chapter.passages.indices) + 1} of ${chapter.passages.size}",
                    color = Muted, fontSize = 12.sp)
                Text("≈ ${number.format(wordsRead)} / ${number.format(chapter.words)} words",
                    color = Muted, fontSize = 12.sp)
            }
            IconButton(onClick = { send("speed", -1) }, enabled = state.speed > MIN_PLAYBACK_SPEED) {
                Text("−", fontSize = 20.sp, modifier = Modifier.semantics {
                    contentDescription = "Decrease playback speed"
                })
            }
            Text(String.format(Locale.US, "%.2f×", state.speed), color = Paper, modifier = Modifier.semantics {
                contentDescription = "Playback speed ${state.speed} times"
            })
            IconButton(onClick = { send("speed", 1) }, enabled = state.speed < MAX_PLAYBACK_SPEED) {
                Text("+", fontSize = 20.sp, modifier = Modifier.semantics {
                    contentDescription = "Increase playback speed"
                })
            }
        }
    }
    state.error?.let { ErrorCard(it) }
    OutlinedButton(read, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Text("Read along")
    }
    key(book.id) { BookmarkControls(book, books, state.canReturnFromBookmark) }
    Spacer(Modifier.height(24.dp))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Chapters", titleStyle(25), modifier = Modifier.weight(1f).semantics { heading() })
        Tag("${book.chapters.size} IN BOOK")
    }
    Spacer(Modifier.height(8.dp))
    book.chapters.forEachIndexed { index, item ->
        val selected = index == chapterIndex
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .background(if (selected) Gold.copy(alpha = 0.10f) else Color.Transparent)
                .clickable(role = Role.Button) { send("chapter", index) }.heightIn(min = 54.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text((index + 1).toString().padStart(2, '0'), color = if (selected) Gold else Muted, fontSize = 12.sp)
            Column(Modifier.weight(1f).padding(horizontal = 13.dp, vertical = 10.dp)) {
                Text(item.title, color = if (selected) Gold else Paper, fontSize = 15.sp)
                Text("${number.format(item.words)} words", color = Muted, fontSize = 12.sp)
            }
            if (selected) Transport("Selected chapter", "play", Gold, Modifier.size(15.dp))
        }
    }
}

private fun titleStyle(size: Int) = androidx.compose.ui.text.TextStyle(
    fontFamily = FontFamily.Serif, color = Paper, fontSize = size.sp, lineHeight = (size * 1.06).sp,
)

@Composable
private fun Eyebrow(value: String) {
    Text(value, color = Gold, fontSize = 11.sp, letterSpacing = 2.2.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun Tag(value: String) {
    Text(value, color = Gold, fontSize = 9.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.border(1.dp, Gold.copy(alpha = .28f), CircleShape).padding(horizontal = 10.dp, vertical = 6.dp))
}

@Composable
private fun ErrorCard(value: String) {
    Text(value, color = Color(0xFFFFCCC4), fontSize = 14.sp, modifier = Modifier.padding(top = 12.dp)
        .fillMaxWidth().background(Color(0xFF472F39), RoundedCornerShape(14.dp)).padding(13.dp))
}

@Composable
private fun Artwork(book: Book?, modifier: Modifier) {
    val shape = RoundedCornerShape(23.dp)
    Box(modifier.clip(shape).background(Brush.linearGradient(listOf(Color(0xFF4D3A52), Color(0xFF22283B))))
        .border(1.dp, Gold.copy(alpha = 0.35f), shape), contentAlignment = Alignment.Center) {
        if (book?.cover != null) {
            Image(book.cover.asImageBitmap(), "Cover of ${book.title}", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        } else {
            Canvas(Modifier.fillMaxSize()) {
                val unit = size.minDimension
                val center = Offset(size.width / 2, size.height * .44f)
                for (i in 0..6) drawCircle(
                    Gold.copy(alpha = .26f - i * .025f), unit * (.15f + i * .041f), center,
                    style = Stroke(1.dp.toPx()),
                )
                val horizon = size.height * .74f
                for (i in 0..4) {
                    val y = horizon + i * unit * .035f
                    drawLine(Gold.copy(alpha = .25f - i * .032f), Offset(unit * .15f, y),
                        Offset(size.width - unit * .15f, y), 1.dp.toPx())
                }
                for ((x, y) in listOf(.19f to .28f, .76f to .21f, .82f to .54f, .28f to .58f)) {
                    drawCircle(Gold.copy(alpha = .8f), 1.6.dp.toPx(), Offset(size.width * x, size.height * y))
                }
            }
            CoverMark(Modifier.offset(y = (-12).dp).size(if (book == null) 74.dp else 59.dp), Gold)
            Text(if (book == null) "F O L I O   /   0 1" else "F O L I O   E D I T I O N", color = Gold,
                fontSize = 8.sp, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp))
        }
    }
}

@Composable
private fun CoverMark(modifier: Modifier, color: Color) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * .5f, h * .32f)
            cubicTo(w * .38f, h * .21f, w * .23f, h * .18f, w * .08f, h * .21f)
            lineTo(w * .08f, h * .73f)
            cubicTo(w * .23f, h * .70f, w * .39f, h * .73f, w * .5f, h * .84f)
            cubicTo(w * .61f, h * .73f, w * .77f, h * .70f, w * .92f, h * .73f)
            lineTo(w * .92f, h * .21f)
            cubicTo(w * .77f, h * .18f, w * .62f, h * .21f, w * .5f, h * .32f)
            lineTo(w * .5f, h * .84f)
        }
        drawPath(path, color, style = Stroke((w * .027f).coerceAtLeast(1.5.dp.toPx()), cap = StrokeCap.Round))
    }
}

@Composable
private fun Transport(label: String, kind: String, color: Color, modifier: Modifier = Modifier.size(24.dp)) {
    Canvas(modifier.semantics { contentDescription = label }) {
        val u = size.width / 24
        fun line(x: Number, y: Number, end: Number) = drawLine(
            color, Offset(x.toFloat() * u, y.toFloat() * u), Offset(x.toFloat() * u, end.toFloat() * u),
            2.5f * u, StrokeCap.Round,
        )
        fun triangle(left: Boolean, inset: Float) = drawPath(Path().apply {
            moveTo((if (left) 16f + inset else 7f + inset) * u, 4.5f * u)
            lineTo((if (left) 5f + inset else 19f + inset) * u, 12f * u)
            lineTo((if (left) 16f + inset else 7f + inset) * u, 19.5f * u)
            close()
        }, color)
        when (kind) {
            "pause" -> { line(9, 5, 19); line(15, 5, 19) }
            "previous" -> { line(4, 5, 19); triangle(true, 2f) }
            "next" -> { line(20, 5, 19); triangle(false, -2f) }
            else -> triangle(false, 0f)
        }
    }
}

@Composable
private fun Text(value: String, style: androidx.compose.ui.text.TextStyle, modifier: Modifier = Modifier,
    textAlign: TextAlign? = null, maxLines: Int = Int.MAX_VALUE, overflow: TextOverflow = TextOverflow.Clip) {
    androidx.compose.material3.Text(value, modifier = modifier, style = style, textAlign = textAlign,
        maxLines = maxLines, overflow = overflow)
}
