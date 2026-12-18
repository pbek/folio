package app.folio.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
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
        HorizontalDivider(color = colors.outlineVariant)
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
            LazyColumn(
                Modifier.weight(1f), state = list,
                contentPadding = PaddingValues(horizontal = 26.dp, vertical = 26.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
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
                        fontSize = 20.sp, lineHeight = 32.sp)
                }
            }
        }
        Surface(color = colors.surfaceContainerLow) {
            Column {
                HorizontalDivider(color = colors.outlineVariant)
                BookmarkControls(book, books, playback.canReturnFromBookmark, onJump = { follow = true })
                Row(
                    Modifier.fillMaxWidth().background(colors.surfaceContainer)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    IconButton({ browseChapter = index - 1; follow = false }, enabled = index > 0) {
                        FolioGlyph(FolioIcon.Previous, LocalContentColor.current, Modifier.size(21.dp), label = "Previous chapter")
                    }
                    FilledTonalButton(
                        toggle, shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
                    ) {
                        FolioButtonLabel(
                            if (playback.playRequested) "Pause audio" else "Play audio",
                            if (playback.playRequested) FolioIcon.Pause else FolioIcon.Play, iconSize = 17,
                        )
                    }
                    IconButton({ browseChapter = index + 1; follow = false }, enabled = index < book.chapters.lastIndex) {
                        FolioGlyph(FolioIcon.Next, LocalContentColor.current, Modifier.size(21.dp), label = "Next chapter")
                    }
                }
            }
        }
    }
}
