package app.folio.reader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
internal fun PlaybackControls(
    book: Book,
    state: Playback,
    modifier: Modifier = Modifier,
    send: (String, Int) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val chapter = state.chapter.coerceIn(book.chapters.indices)
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        TransportButton(FolioIcon.Previous, "Previous chapter", chapter > 0) {
            send("chapter", chapter - 1)
        }
        Spacer(Modifier.width(6.dp))
        TransportButton(FolioIcon.SkipBack, "Back a passage", state.canSkipBack) { send("skip", -1) }
        Spacer(Modifier.width(10.dp))
        FilledIconButton(
            { send("toggle", 0) }, Modifier.size(72.dp),
            shape = CircleShape,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = colors.primary, contentColor = colors.onPrimary,
            ),
        ) {
            if (state.waiting) {
                CircularProgressIndicator(
                    Modifier.size(24.dp).semantics { contentDescription = "Pause narration" },
                    color = LocalContentColor.current, strokeWidth = 2.5.dp,
                )
            } else {
                FolioGlyph(
                    if (state.playRequested) FolioIcon.Pause else FolioIcon.Play,
                    LocalContentColor.current, Modifier.size(28.dp),
                    label = if (state.playRequested) "Pause narration" else "Play narration",
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        TransportButton(FolioIcon.SkipForward, "Skip passage", state.canSkipForward) { send("skip", 1) }
        Spacer(Modifier.width(6.dp))
        TransportButton(FolioIcon.Next, "Next chapter", chapter < book.chapters.lastIndex) {
            send("chapter", chapter + 1)
        }
    }
}

@Composable
private fun TransportButton(icon: FolioIcon, label: String, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick, Modifier.size(48.dp), enabled = enabled) {
        FolioGlyph(icon, LocalContentColor.current, Modifier.size(22.dp), label = label)
    }
}
