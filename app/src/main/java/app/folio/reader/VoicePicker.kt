package app.folio.reader

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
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
    var favoriteIds by remember(books) { mutableStateOf(books.favoriteVoiceIds()) }
    var favoritesOnly by rememberSaveable { mutableStateOf(narrationVoices.any { it.id in favoriteIds }) }
    val favorites = remember(favoriteIds) { narrationVoices.filter { it.id in favoriteIds } }
    val browseVoices = remember(language, supertonicOnly) {
        narrationVoices.filter {
            (!supertonicOnly || it.downloadable) && (language == null || it.language.substringBefore('-') == language)
        }
    }
    val browseListState = rememberLazyListState()
    val favoritesListState = rememberLazyListState()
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
    val colors = MaterialTheme.colorScheme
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
                    Narrator.preview(context, passage, voice, temporary, book.id)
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

    FolioScreen {
        FolioTopBar(back = { if (manage) manage = false else close() }) {
            if (!manage) TextButton(
                onClick = { stopPreview(); manage = true },
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            ) {
                FolioButtonLabel("Manage downloads", FolioIcon.Download)
            }
        }
        Column(Modifier.fillMaxSize().padding(horizontal = FolioGutter)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FolioIconTile(if (manage) FolioIcon.Download else FolioIcon.Speaker, size = 42)
                Column(Modifier.weight(1f)) {
                    Text(
                        if (manage) "Voice downloads" else "Choose narrator",
                        style = MaterialTheme.typography.headlineSmall, color = colors.onBackground,
                    )
                    Text(
                        book.title, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (manage) {
                Spacer(Modifier.height(18.dp))
                FolioCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Supertonic 3", style = MaterialTheme.typography.titleMedium, color = colors.onSurface,
                        )
                        Text(
                            "10 voices · 31 languages", color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 2.dp)) {
                            FolioTag("129 MB DOWNLOAD", accent = colors.secondary)
                            FolioTag("145 MB INSTALLED", accent = colors.secondary)
                        }
                        if (installed) TextButton(
                            onClick = { confirmRemoval = true }, enabled = !removing,
                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 8.dp),
                            colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
                        ) {
                            FolioButtonLabel(if (removing) "Removing…" else "Remove model", FolioIcon.Trash)
                        }
                        if (!installed && transfer?.busy != true) Text(
                            "Choose a Supertonic voice to download this model.",
                            color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            } else {
                Row(
                    Modifier.padding(top = 16.dp).fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(
                        selected = favoritesOnly, onClick = { favoritesOnly = !favoritesOnly },
                        label = { Text("Favorites") }, shape = CircleShape,
                        leadingIcon = {
                            FolioGlyph(if (favoritesOnly) FolioIcon.StarFilled else FolioIcon.Star,
                                LocalContentColor.current, Modifier.size(16.dp))
                        },
                    )
                    if (!favoritesOnly) {
                        Box {
                            FilterChip(
                                selected = language != null,
                                onClick = { languagesOpen = true },
                                label = { Text(language?.let(::languageName) ?: "All voices") },
                                trailingIcon = {
                                    FolioGlyph(FolioIcon.Expand, LocalContentColor.current, Modifier.size(15.dp))
                                },
                                shape = CircleShape,
                            )
                            DropdownMenu(
                                expanded = languagesOpen, onDismissRequest = { languagesOpen = false },
                                modifier = Modifier.heightIn(max = 360.dp),
                                shape = MaterialTheme.shapes.medium,
                                containerColor = colors.surfaceContainerHigh,
                            ) {
                                DropdownMenuItem(text = { Text("All voices") },
                                    onClick = { language = null; languagesOpen = false })
                                languages.forEach {
                                    DropdownMenuItem(text = { Text(languageName(it)) },
                                        onClick = { language = it; languagesOpen = false })
                                }
                            }
                        }
                        FilterChip(selected = supertonicOnly, onClick = { supertonicOnly = !supertonicOnly },
                            label = { Text("Supertonic 3") }, shape = CircleShape)
                    }
                    FilterChip(selected = previewPassage, onClick = { stopPreview(); previewPassage = !previewPassage },
                        label = { Text("Preview this passage") }, shape = CircleShape)
                }
            }
            transfer?.let { update ->
                Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (update.busy && update.percent == null) {
                        LinearProgressIndicator(
                            Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                            trackColor = colors.outlineVariant,
                        )
                    }
                    update.percent?.let {
                        LinearProgressIndicator(
                            progress = { it / 100f },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                            trackColor = colors.outlineVariant, gapSize = 0.dp, drawStopIndicator = {},
                        )
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            update.message, color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f),
                        )
                        update.percent?.let {
                            Text("$it%", color = colors.primary, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    if (update.busy) TextButton(
                        onClick = { ModelDownloads.cancel(context) },
                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 6.dp),
                    ) {
                        FolioButtonLabel("Cancel download", FolioIcon.Close)
                    }
                }
            }
            previewError?.let { FolioNotice(it, Modifier.padding(top = 12.dp)) }
            error?.let { FolioNotice(it, Modifier.padding(top = 12.dp)) }
            if (!manage) {
                val chapter = book.chapters[playback.chapter.coerceIn(book.chapters.indices)]
                val passage = chapter.passages[playback.passage.coerceIn(chapter.passages.indices)]
                LazyColumn(
                    Modifier.weight(1f),
                    state = if (favoritesOnly) favoritesListState else browseListState,
                    contentPadding = PaddingValues(top = 16.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (favoritesOnly && favorites.isEmpty()) item {
                        FolioCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("No favorite narrators yet", style = MaterialTheme.typography.titleMedium,
                                    color = colors.onSurface)
                                Text("Tap the star beside a narrator to save it here.",
                                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                                TextButton(onClick = { favoritesOnly = false }) { Text("Browse voices") }
                            }
                        }
                    }
                    items(if (favoritesOnly) favorites else browseVoices, key = { it.id }) { voice ->
                        val selected = playback.voice == voice
                        val favorite = voice.id in favoriteIds
                        val voiceLanguage = languageName(voice.language)
                        val keep = selected && requested?.takeIf { it != voice } != null
                        val localPassage = passage.takeIf {
                            previewPassage && it.text.isNotBlank() && (!voice.downloadable || installed)
                        }
                        val playing = previewVoice == voice.id
                        val label = when {
                            keep -> "Keep current voice"
                            selected -> "Selected"
                            !voice.downloadable || installed -> "Use voice"
                            transfer?.busy == true && requested == voice -> "Selected when ready"
                            transfer?.busy == true -> "Use when ready"
                            else -> "Download & use"
                        }
                        FolioCard(Modifier.fillMaxWidth(), accented = selected) {
                            Row(
                                Modifier.fillMaxWidth().padding(start = 14.dp, top = 12.dp, bottom = 8.dp, end = 10.dp),
                            ) {
                                Box(
                                    Modifier.size(40.dp).clip(CircleShape)
                                        .background(
                                            if (selected) colors.primary.copy(alpha = .16f)
                                            else colors.surfaceContainerHighest,
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        voice.name.take(2), color = if (selected) colors.primary else colors.onSurfaceVariant,
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                }
                                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                voice.name, style = MaterialTheme.typography.titleMedium,
                                                color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                "$voiceLanguage · ${voice.model}",
                                                color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium,
                                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        IconToggleButton(
                                            checked = favorite,
                                            onCheckedChange = { favoriteIds = books.setVoiceFavorite(voice, it) },
                                        ) {
                                            FolioGlyph(
                                                if (favorite) FolioIcon.StarFilled else FolioIcon.Star,
                                                if (favorite) colors.primary else colors.onSurfaceVariant,
                                                Modifier.size(22.dp), label = "Favorite ${voice.name}, $voiceLanguage",
                                            )
                                        }
                                    }
                                    Row(
                                        Modifier.padding(top = 6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        TextButton(
                                            onClick = { preview(voice, localPassage) }, enabled = !removing,
                                            shape = CircleShape,
                                            colors = ButtonDefaults.textButtonColors(
                                                contentColor = if (playing) colors.primary else colors.onSurfaceVariant,
                                            ),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                        ) {
                                            FolioButtonLabel(
                                                if (playing) "Stop preview" else "Preview",
                                                if (playing) FolioIcon.Stop else FolioIcon.Speaker,
                                                iconSize = 15, style = MaterialTheme.typography.labelMedium,
                                            )
                                        }
                                        TextButton(
                                            enabled = (!selected || keep) && !removing,
                                            onClick = {
                                                if (!voice.downloadable || installed) {
                                                    stopPreview()
                                                    useVoice(voice)
                                                } else if (transfer?.busy == true) useVoice(voice)
                                                else downloadVoice = voice
                                            },
                                            shape = CircleShape,
                                            colors = if (selected && !keep) {
                                                ButtonDefaults.textButtonColors(disabledContentColor = colors.primary)
                                            } else ButtonDefaults.textButtonColors(),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                        ) {
                                            FolioButtonLabel(
                                                label,
                                                when {
                                                    selected && !keep -> FolioIcon.Check
                                                    voice.downloadable && !installed -> FolioIcon.Download
                                                    else -> null
                                                },
                                                iconSize = 15, style = MaterialTheme.typography.labelMedium,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    downloadVoice?.let { voice ->
        FolioDialog(
            onDismiss = { downloadVoice = null },
            title = "Download Supertonic 3?",
            icon = FolioIcon.Download,
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "129 MB download · 145 MB installed. All 10 presets will be available offline.",
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                    )
                    FolioInset {
                        Text(
                            "By downloading, you agree to the Supertonic 3 OpenRAIL-M license and its use restrictions.",
                            color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                        )
                        TextButton(
                            onClick = {
                                try {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(
                                        "https://huggingface.co/Supertone/supertonic-3/blob/main/LICENSE",
                                    )))
                                } catch (_: android.content.ActivityNotFoundException) {
                                    error = "No browser is available to open the license."
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 6.dp),
                        ) { Text("Read the model license", style = MaterialTheme.typography.labelLarge) }
                    }
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = if (mobile) colors.primary.copy(alpha = .08f) else colors.surfaceContainerLow,
                    ) {
                        Row(
                            Modifier.fillMaxWidth()
                                .toggleable(value = mobile, role = Role.Checkbox, onValueChange = { mobile = it })
                                .heightIn(min = 52.dp).padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = mobile, onCheckedChange = null)
                            Text(
                                "Allow mobile data", Modifier.padding(start = 10.dp),
                                style = MaterialTheme.typography.titleSmall, color = colors.onSurface,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    downloadVoice = null
                    useVoice(voice)
                    ModelDownloads.start(context, mobile)
                    if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED
                    ) notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                }) { Text("Agree and download") }
            },
            dismissButton = { TextButton(onClick = { downloadVoice = null }) { Text("Cancel") } },
        )
    }
    if (confirmRemoval) FolioDialog(
        onDismiss = { confirmRemoval = false },
        title = "Remove Supertonic 3?",
        icon = FolioIcon.Trash,
        accent = colors.error,
        text = {
            Text(
                "Books using Supertonic 3 will switch to Heart and keep their saved passage.",
                color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
            )
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError),
                onClick = {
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
                },
            ) { Text("Remove and switch to Heart") }
        },
        dismissButton = { TextButton(onClick = { confirmRemoval = false }) { Text("Cancel") } },
    )
}
