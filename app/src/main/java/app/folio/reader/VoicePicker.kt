package app.folio.reader

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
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
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private fun languageName(tag: String): String = Locale.forLanguageTag(tag).getDisplayName(Locale.getDefault())
    .replaceFirstChar { it.titlecase(Locale.getDefault()) }

@Composable
internal fun VoicePicker(book: Book, playback: Playback, books: BookStorage, close: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val transfer by ModelDownloads.status.collectAsState()
    val installed = remember(transfer) { ModelDownloads.isInstalled(context) }
    val languages = remember { narrationVoices.map { it.language.substringBefore('-') }.distinct().sortedBy(::languageName) }
    val bookLanguage = book.language?.substringBefore('-')?.lowercase()?.takeIf { it in languages }
    var language by rememberSaveable { mutableStateOf<String?>(bookLanguage ?: "en") }
    var supertonicOnly by rememberSaveable { mutableStateOf(false) }
    val voices = remember(language, supertonicOnly) {
        narrationVoices.filter {
            (!supertonicOnly || it.downloadable) && (language == null || it.language.substringBefore('-') == language)
        }
    }
    var languagesOpen by remember { mutableStateOf(false) }
    var downloadVoice by remember { mutableStateOf<NarrationVoice?>(null) }
    var mobile by rememberSaveable { mutableStateOf(false) }
    var manage by rememberSaveable { mutableStateOf(false) }
    var confirmRemoval by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var previewError by remember { mutableStateOf<String?>(null) }
    var previewVoice by remember { mutableStateOf<String?>(null) }
    var previewJob by remember { mutableStateOf<Job?>(null) }
    var previewFile by remember { mutableStateOf<File?>(null) }
    var requested by remember { mutableStateOf(books.requestedVoice(book)) }
    var previewPassage by rememberSaveable { mutableStateOf(false) }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
            setHandleAudioBecomingNoisy(true)
        }
    }
    fun stopPreview() {
        previewJob?.cancel()
        previewJob = null
        player.stop()
        player.clearMediaItems()
        previewFile?.delete()
        previewFile = null
        previewVoice = null
    }
    DisposableEffect(player, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) stopPreview()
        }
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) stopPreview()
            }
            override fun onPlayerError(error: PlaybackException) {
                previewError = "Couldn't play the preview. Try again."
                stopPreview()
            }
        }
        player.addListener(listener)
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            player.removeListener(listener)
            stopPreview()
            player.release()
        }
    }
    LaunchedEffect(Unit) { ModelDownloads.restoreStatus(context) }
    LaunchedEffect(playback.playRequested) { if (playback.playRequested && previewVoice != null) stopPreview() }
    BackHandler {
        if (manage) manage = false else close()
    }

    fun preview(voice: NarrationVoice, passage: Passage? = null) {
        val wasPlaying = previewVoice == voice.id
        stopPreview()
        if (wasPlaying) return
        previewError = null
        ListeningRoom.service?.pauseForPreview()
        previewVoice = voice.id
        previewJob = scope.launch {
            var temporary: File? = null
            try {
                if (passage == null && voice.downloadable) {
                    val base = "https://k2-fsa.github.io/sherpa/onnx/tts/all/supertonic/v3/mp3/${voice.language}"
                    val samples = if (voice.language == "en") 10..12 else 3..5
                    player.setMediaItems(samples.map {
                        MediaItem.fromUri("$base/sid-${voice.speaker}-${voice.language}-$it.mp3")
                    })
                } else if (passage != null) {
                    temporary = File.createTempFile("voice-preview-", ".wav", context.cacheDir)
                    Narrator.preview(context, passage, voice, temporary)
                    player.setMediaItem(MediaItem.fromUri(Uri.fromFile(temporary)))
                    previewFile = temporary
                    temporary = null
                } else {
                    player.setMediaItem(MediaItem.fromUri("asset:///voice-previews/kokoro-${voice.speaker}.mp3"))
                }
                player.prepare()
                player.play()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                previewError = "Couldn't prepare the preview. Try again."
                previewVoice = null
            } catch (failure: LinkageError) {
                previewError = "This device couldn't load the offline narrator."
                previewVoice = null
            } finally {
                temporary?.delete()
            }
        }
    }

    fun useVoice(voice: NarrationVoice) {
        books.requestVoice(book, voice)
        requested = voice
        ListeningRoom.send(context, "voice")
    }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { if (manage) manage = false else close() }) { Text("Back") }
                if (!manage) TextButton(onClick = { stopPreview(); manage = true }) { Text("Manage downloads") }
            }
            Text(if (manage) "Voice downloads" else "Choose narrator", style = MaterialTheme.typography.headlineMedium)
            Text(book.title, style = MaterialTheme.typography.bodyMedium)
            if (manage) {
                Spacer(Modifier.height(16.dp))
                Text("Supertonic 3 · 10 voices · 31 languages")
                Text("129 MB download · 145 MB installed")
                if (installed) TextButton(onClick = { confirmRemoval = true }, enabled = !removing) {
                    Text(if (removing) "Removing…" else "Remove model")
                }
                if (!installed && transfer?.busy != true) Text("Choose a Supertonic voice to download this model.")
            } else {
                Box {
                    TextButton(onClick = { languagesOpen = true }) {
                        Text(language?.let(::languageName) ?: "All voices")
                    }
                    DropdownMenu(expanded = languagesOpen, onDismissRequest = { languagesOpen = false },
                        modifier = Modifier.heightIn(max = 360.dp)) {
                        DropdownMenuItem(text = { Text("All voices") }, onClick = { language = null; languagesOpen = false })
                        languages.forEach {
                            DropdownMenuItem(text = { Text(languageName(it)) },
                                onClick = { language = it; languagesOpen = false })
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = supertonicOnly, onClick = { supertonicOnly = !supertonicOnly },
                        label = { Text("Supertonic 3") })
                    FilterChip(selected = previewPassage, onClick = { stopPreview(); previewPassage = !previewPassage },
                        label = { Text("Preview this passage") })
                }
            }
            transfer?.let { update ->
                if (update.busy && update.percent == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                update.percent?.let { LinearProgressIndicator(progress = { it / 100f }, Modifier.fillMaxWidth()) }
                Text(update.message)
                if (update.busy) TextButton(onClick = { ModelDownloads.cancel(context) }) { Text("Cancel download") }
            }
            previewError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (!manage) LazyColumn(Modifier.weight(1f)) {
                val chapter = book.chapters[playback.chapter.coerceIn(book.chapters.indices)]
                val passage = chapter.passages[playback.passage.coerceIn(chapter.passages.indices)]
                items(voices, key = { it.id }) { voice ->
                    HorizontalDivider()
                    Text(voice.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 10.dp))
                    Text("${languageName(voice.language)} · ${voice.model}")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val localPassage = passage.takeIf { previewPassage && it.text.isNotBlank() &&
                            (!voice.downloadable || installed) }
                        TextButton(onClick = { preview(voice, localPassage) }, enabled = !removing) {
                            Text(if (previewVoice == voice.id) "Stop preview" else "Preview")
                        }
                        val keep = playback.voice == voice && requested?.takeIf { it != voice } != null
                        TextButton(enabled = (playback.voice != voice || keep) && !removing, onClick = {
                            if (!voice.downloadable || installed) {
                                stopPreview()
                                useVoice(voice)
                            } else if (transfer?.busy == true) useVoice(voice)
                            else downloadVoice = voice
                        }) {
                            Text(when {
                                keep -> "Keep current voice"
                                playback.voice == voice -> "Selected"
                                !voice.downloadable || installed -> "Use voice"
                                transfer?.busy == true && requested == voice -> "Selected when ready"
                                transfer?.busy == true -> "Use when ready"
                                else -> "Download & use"
                            })
                        }
                    }
                }
            }
        }
    }

    downloadVoice?.let { voice ->
        AlertDialog(
            onDismissRequest = { downloadVoice = null },
            title = { Text("Download Supertonic 3?") },
            text = {
                Column {
                    Text("129 MB download · 145 MB installed. All 10 presets will be available offline.")
                    TextButton(onClick = {
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(
                                "https://huggingface.co/Supertone/supertonic-3/blob/main/LICENSE",
                            )))
                        } catch (_: android.content.ActivityNotFoundException) {
                            error = "No browser is available to open the license."
                        }
                    }) { Text("Read the model license") }
                    Text("By downloading, you agree to the Supertonic 3 OpenRAIL-M license and its use restrictions.")
                    Row(Modifier.toggleable(value = mobile, role = Role.Checkbox, onValueChange = { mobile = it })
                        .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = mobile, onCheckedChange = null)
                        Text("Allow mobile data", Modifier.padding(start = 8.dp))
                    }
                }
            },
            confirmButton = { TextButton(onClick = {
                downloadVoice = null
                useVoice(voice)
                ModelDownloads.start(context, mobile)
                if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED
                ) notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }) { Text("Agree and download") } },
            dismissButton = { TextButton(onClick = { downloadVoice = null }) { Text("Cancel") } },
        )
    }
    if (confirmRemoval) AlertDialog(
        onDismissRequest = { confirmRemoval = false },
        title = { Text("Remove Supertonic 3?") },
        text = { Text("Books using Supertonic 3 will switch to Heart and keep their saved passage.") },
        confirmButton = { TextButton(onClick = {
            confirmRemoval = false
            removing = true
            stopPreview()
            books.forgetDownloadedVoices()
            requested = books.requestedVoice(book)
            ListeningRoom.service?.refreshVoice()
            scope.launch {
                try {
                    ModelDownloads.remove(context)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    error = "Couldn't remove Supertonic 3. Try again."
                } finally {
                    removing = false
                }
            }
        }) { Text("Remove and switch to Heart") } },
        dismissButton = { TextButton(onClick = { confirmRemoval = false }) { Text("Cancel") } },
    )
}
