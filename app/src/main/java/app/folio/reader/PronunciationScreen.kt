package app.folio.reader

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation

@Composable
internal fun PronunciationScreen(book: Book?, voice: NarrationVoice, startWithBook: Boolean, close: () -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { PronunciationStore(context) }
    var thisBook by rememberSaveable { mutableStateOf(startWithBook) }
    val bookId = book?.id?.takeIf { thisBook }
    var entries by remember(store, bookId) { mutableStateOf(store.entries(bookId)) }
    var editing by rememberSaveable(bookId) { mutableStateOf<String?>(null) }
    fun save(updated: List<Pronunciation>) {
        if (updated != entries) {
            store.save(bookId, updated)
            entries = updated
            ListeningRoom.service?.refreshPronunciations(bookId)
        }
        editing = null
    }

    BackHandler(onBack = close)
    FolioScreen {
        FolioTopBar(back = close) {
            TextButton(onClick = { editing = "" }) { Text("Add word") }
        }
        Column(Modifier.fillMaxSize().padding(horizontal = FolioGutter)) {
            Text(
                "Pronunciations", style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                "Change how Kokoro says a word while keeping its original spelling in the book.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp, bottom = 10.dp),
            )
            if (book != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !thisBook, onClick = { thisBook = false }, label = { Text("All books") })
                    FilterChip(selected = thisBook, onClick = { thisBook = true }, label = { Text("This book") })
                }
            }
            if (thisBook && book != null) {
                Text(book.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    "Entries here override the same words in the All books list.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
                )
            }
            if (entries.isEmpty()) {
                Text(
                    "No custom pronunciations yet.",
                    modifier = Modifier.padding(top = 12.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
                items(entries, key = { it.key }) { entry ->
                    Surface(
                        onClick = { editing = entry.key },
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    ) {
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Text(entry.written, style = MaterialTheme.typography.titleMedium)
                            Text(entry.spoken, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
    editing?.let { key ->
        val original = entries.firstOrNull { it.key == key }
        PronunciationEditor(
            original = original,
            voice = voice.takeUnless { it.downloadable } ?: heartVoice,
            isDuplicate = { candidate -> entries.any { it.key == candidate.key && it.key != key } },
            close = { editing = null },
            save = { entry -> save((entries.filterNot { it.key == key } + entry).sortedBy { it.key }) },
            remove = { save(entries.filterNot { it.key == key }) },
        )
    }
}

@Composable
private fun PronunciationEditor(
    original: Pronunciation?,
    voice: NarrationVoice,
    isDuplicate: (Pronunciation) -> Boolean,
    close: () -> Unit,
    save: (Pronunciation) -> Unit,
    remove: () -> Unit,
) {
    var written by rememberSaveable { mutableStateOf(original?.written.orEmpty()) }
    var spoken by rememberSaveable { mutableStateOf(original?.spoken.orEmpty()) }
    var preview by remember { mutableStateOf<String?>(null) }
    var previewError by remember { mutableStateOf<String?>(null) }
    val entry = Pronunciation.parse(written, spoken)
    val duplicate = entry != null && isDuplicate(entry)
    val playback by ListeningRoom.playback.collectAsState()
    LaunchedEffect(playback.playRequested) {
        if (playback.playRequested) preview = null
    }
    preview?.let { text ->
        PronunciationPreview(text, voice) {
            previewError = it
            preview = null
        }
    }

    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (original == null) "Add pronunciation" else "Edit pronunciation") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Enter a single word and spell it the way it sounds. Matching ignores capitalization.")
                OutlinedTextField(
                    value = written, onValueChange = { written = it; preview = null; previewError = null },
                    label = { Text("Word in the book") }, placeholder = { Text("Siobhan") }, singleLine = true,
                    isError = duplicate, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = spoken, onValueChange = { spoken = it; preview = null; previewError = null },
                    label = { Text("Say it like") }, placeholder = { Text("shi vawn") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                val error = when {
                    duplicate -> "This word already has an entry in this list."
                    entry == null && written.isNotBlank() && spoken.isNotBlank() ->
                        "Use one word (up to 80 characters) and a spoken spelling (up to 120 characters). Apostrophes and hyphens are allowed inside words."
                    else -> previewError
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                OutlinedButton(
                    enabled = entry != null,
                    onClick = {
                        if (preview != null) {
                            preview = null
                        } else if (entry != null) {
                            previewError = null
                            ListeningRoom.service?.pauseForPreview()
                            preview = spokenText("${entry.written}.", pronunciationRules(listOf(entry)))
                        }
                    },
                ) {
                    FolioButtonLabel(
                        if (preview == null) "Preview with ${voice.name}" else "Stop preview",
                        FolioIcon.Speaker,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = entry != null && !duplicate, onClick = { entry?.let(save) }) { Text("Save") }
        },
        dismissButton = {
            if (original != null) {
                TextButton(onClick = remove) { Text("Remove", color = MaterialTheme.colorScheme.error) }
            }
            TextButton(onClick = close) { Text("Cancel") }
        },
    )
}

@Composable
private fun PronunciationPreview(text: String, voice: NarrationVoice, finish: (String?) -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val onFinish by rememberUpdatedState(finish)
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) onFinish(null)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(text, voice) {
        var temporary: File? = null
        var player: ExoPlayer? = null
        try {
            val file = File.createTempFile("pronunciation-preview-", ".wav", context.cacheDir)
            temporary = file
            Narrator.preview(context, Passage(text, 150), voice, file)
            val previewPlayer = ExoPlayer.Builder(context).build()
            player = previewPlayer
            previewPlayer.setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(),
                true,
            )
            previewPlayer.setHandleAudioBecomingNoisy(true)
            previewPlayer.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_ENDED) onFinish(null)
                }

                override fun onPlayerError(error: PlaybackException) {
                    onFinish("Couldn't play the preview. Try again.")
                }
            })
            previewPlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            previewPlayer.prepare()
            previewPlayer.play()
            awaitCancellation()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            onFinish("Couldn't prepare the preview. Try again.")
        } catch (failure: LinkageError) {
            onFinish("This device couldn't load the offline narrator.")
        } finally {
            player?.release()
            temporary?.delete()
        }
    }
}
