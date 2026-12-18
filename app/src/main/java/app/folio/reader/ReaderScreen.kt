package app.folio.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun ReaderScreen(book: Book, playback: Playback, books: BookStorage, close: () -> Unit, toggle: () -> Unit) {
    BackHandler(onBack = close)
    val audioChapter = playback.chapter.coerceIn(book.chapters.indices)
    var browseChapter by rememberSaveable { mutableIntStateOf(audioChapter) }
    var follow by rememberSaveable { mutableStateOf(true) }
    val index = if (follow) audioChapter else browseChapter.coerceIn(book.chapters.indices)
    val chapter = book.chapters[index]
    val current = playback.passage.takeIf { index == audioChapter }
    val paragraph = chapter.readingParagraphs.indexOfFirst { current != null && current in it }
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().weight(1f)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(close) { Text("Player") }
                    Text(book.title, color = colors.onSurfaceVariant, fontSize = 13.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                    TextButton({
                        if (follow) browseChapter = index
                        follow = !follow
                    }) { Text(if (follow) "Free scroll" else "Follow audio") }
                }
                HorizontalDivider(color = colors.outline)
                key(index) {
                    val list = rememberLazyListState(initialFirstVisibleItemIndex = if (follow && paragraph > 0) paragraph + 1 else 0)
                    LaunchedEffect(follow, paragraph) {
                        if (follow && paragraph >= 0) {
                            val item = paragraph + 1
                            val layout = list.layoutInfo
                            val visible = layout.visibleItemsInfo.any {
                                it.index == item && it.offset >= layout.viewportStartOffset &&
                                    it.offset + it.size <= layout.viewportEndOffset
                            }
                            if (!visible) list.scrollToItem(if (paragraph == 0) 0 else item)
                        }
                    }
                    LazyColumn(Modifier.weight(1f), state = list,
                        contentPadding = PaddingValues(horizontal = 27.dp, vertical = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(17.dp)) {
                        item {
                            Column {
                                Text("CHAPTER ${index + 1} / ${book.chapters.size}", color = colors.primary,
                                    fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp, fontSize = 11.sp)
                                Text(chapter.title, fontFamily = FontFamily.Serif, fontSize = 34.sp, lineHeight = 37.sp,
                                    modifier = Modifier.padding(top = 8.dp).semantics { heading() })
                            }
                        }
                        items(chapter.readingParagraphs) { range ->
                            val content = buildAnnotatedString {
                                for (passage in range) {
                                    if (passage != range.first) append(" ")
                                    val text = chapter.passages[passage].text.ifBlank { "•  •  •" }
                                    if (passage == current) {
                                        withStyle(SpanStyle(color = colors.primary,
                                            background = colors.primary.copy(alpha = .13f))) { append(text) }
                                    } else append(text)
                                }
                            }
                            Text(content, fontFamily = FontFamily.Serif, color = colors.onSurface,
                                fontSize = 20.sp, lineHeight = 31.sp)
                        }
                    }
                }
                HorizontalDivider(color = colors.outline)
                BookmarkControls(book, books, playback.canReturnFromBookmark, onJump = { follow = true })
                Row(Modifier.fillMaxWidth().background(colors.surface).padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton({ browseChapter = index - 1; follow = false }, enabled = index > 0) { Text("Previous") }
                    FilledTonalButton(toggle) { Text(if (playback.playRequested) "Pause audio" else "Play audio") }
                    TextButton({ browseChapter = index + 1; follow = false }, enabled = index < book.chapters.lastIndex) { Text("Next") }
                }
            }
        }
    }
}
