package app.folio.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.ceil
import kotlin.math.floor

@Composable
internal fun ReaderScreen(
    book: Book,
    playback: Playback,
    books: BookStorage,
    close: () -> Unit,
    send: (String, Int) -> Unit,
) {
    BackHandler(onBack = close)
    val audioChapter = playback.chapter.coerceIn(book.chapters.indices)
    var browseChapter by rememberSaveable { mutableIntStateOf(audioChapter) }
    var follow by rememberSaveable { mutableStateOf(true) }
    val index = if (follow) audioChapter else browseChapter.coerceIn(book.chapters.indices)
    val chapter = book.chapters[index]
    val current = playback.passage.takeIf { index == audioChapter }
    val paragraph = chapter.readingParagraphs.indexOfFirst { current != null && current in it }
    val colors = MaterialTheme.colorScheme
    FolioScreen(maxWidth = 640) {
        FolioTopBar(back = close, backLabel = "Player", title = book.title) {
            FilterChip(
                modifier = Modifier.padding(end = 12.dp),
                selected = follow,
                onClick = {
                    if (follow) browseChapter = index
                    follow = !follow
                },
                label = { Text("Follow audio", style = MaterialTheme.typography.labelMedium) },
                leadingIcon = if (follow) {
                    { FolioGlyph(FolioIcon.Check, LocalContentColor.current, Modifier.size(15.dp)) }
                } else null,
                shape = CircleShape,
            )
        }
        if (!follow && book.chapters.size > 1) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton({ browseChapter = index - 1 }, enabled = index > 0) {
                    FolioGlyph(
                        FolioIcon.Previous, LocalContentColor.current, Modifier.size(21.dp),
                        label = "Browse previous chapter",
                    )
                }
                Text("Browse chapters", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                IconButton({ browseChapter = index + 1 }, enabled = index < book.chapters.lastIndex) {
                    FolioGlyph(
                        FolioIcon.Next, LocalContentColor.current, Modifier.size(21.dp),
                        label = "Browse next chapter",
                    )
                }
            }
        }
        HorizontalDivider(color = colors.outlineVariant)
        key(index) {
            val list = rememberLazyListState(initialFirstVisibleItemIndex = if (follow && paragraph > 0) paragraph + 1 else 0)
            var spokenLines by remember(follow, current) { mutableStateOf<Pair<Int, Int>?>(null) }
            if (follow && paragraph >= 0) {
                LaunchedEffect(current) {
                    val item = paragraph + 1
                    snapshotFlow {
                        val layout = list.layoutInfo
                        if (layout.totalItemsCount == 0) return@snapshotFlow 0
                        val visibleItem = layout.visibleItemsInfo.firstOrNull { it.index == item }
                            ?: return@snapshotFlow null
                        val (lineTop, lineBottom) = spokenLines ?: return@snapshotFlow 0
                        val top = visibleItem.offset + lineTop
                        val bottom = visibleItem.offset + lineBottom
                        val viewportHeight = layout.viewportEndOffset - layout.viewportStartOffset
                        when {
                            // If the passage cannot fit, show its beginning.
                            lineBottom - lineTop > viewportHeight || top < layout.viewportStartOffset ->
                                top - layout.viewportStartOffset
                            bottom > layout.viewportEndOffset -> bottom - layout.viewportEndOffset
                            else -> 0
                        }
                    }.collect { distance ->
                        if (distance == null) list.scrollToItem(item)
                        else if (distance != 0) list.scrollBy(distance.toFloat())
                    }
                }
            }
            LazyColumn(
                Modifier.weight(1f), state = list,
                contentPadding = PaddingValues(horizontal = 26.dp, vertical = 26.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                userScrollEnabled = !follow,
            ) {
                item {
                    Column(Modifier.padding(bottom = 6.dp)) {
                        FolioEyebrow("CHAPTER ${index + 1} / ${book.chapters.size}")
                        Text(
                            chapter.title, style = MaterialTheme.typography.displaySmall, color = colors.onBackground,
                            modifier = Modifier.padding(top = 10.dp).semantics { heading() },
                        )
                        HorizontalDivider(
                            Modifier.padding(top = 18.dp).width(56.dp),
                            thickness = 2.dp, color = colors.primary.copy(alpha = .5f),
                        )
                    }
                }
                items(chapter.readingParagraphs) { range ->
                    var spokenText: TextRange? = null
                    val content = buildAnnotatedString {
                        for (passage in range) {
                            if (passage != range.first) append(" ")
                            val text = chapter.passages[passage].text.ifBlank { "•  •  •" }
                            if (passage == current) {
                                spokenText = TextRange(length, length + text.length)
                                withStyle(SpanStyle(color = colors.primary,
                                    background = colors.primary.copy(alpha = .13f))) { append(text) }
                            } else append(text)
                        }
                    }
                    var textLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
                    Text(content, fontFamily = FontFamily.Serif, color = colors.onSurface,
                        fontSize = 20.sp, lineHeight = 32.sp, onTextLayout = { textLayout = it })
                    val highlighted = spokenText
                    val layout = textLayout
                    if (follow && highlighted != null && layout != null) {
                        // The highlight can move without changing the paragraph's layout.
                        val firstLine = layout.getLineForOffset(highlighted.start)
                        val lastLine = layout.getLineForOffset(highlighted.end - 1)
                        SideEffect {
                            spokenLines = floor(layout.getLineTop(firstLine)).toInt() to
                                ceil(layout.getLineBottom(lastLine)).toInt()
                        }
                    }
                }
            }
        }
        Surface(color = colors.surfaceContainerLow) {
            Column {
                HorizontalDivider(color = colors.outlineVariant)
                BookmarkControls(book, books, playback.canReturnFromBookmark, onJump = { follow = true })
                PlaybackControls(
                    book, playback,
                    Modifier.background(colors.surfaceContainer).padding(vertical = 8.dp),
                    send = { action, argument ->
                        if (action != "toggle") follow = true
                        send(action, argument)
                    },
                )
            }
        }
    }
}
