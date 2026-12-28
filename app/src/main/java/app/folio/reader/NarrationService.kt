package app.folio.reader

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.k2fsa.sherpa.onnx.GeneratedAudio
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal const val DEFAULT_PLAYBACK_SPEED = 0.95f
internal const val MIN_PLAYBACK_SPEED = 0.50f
internal const val MAX_PLAYBACK_SPEED = 2.00f

internal data class Playback(
    val chapter: Int = 0,
    val passage: Int = 0,
    val playing: Boolean = false,
    val playRequested: Boolean = false,
    val waiting: Boolean = false,
    val finished: Boolean = false,
    val canSkipBack: Boolean = false,
    val canSkipForward: Boolean = false,
    val speed: Float = DEFAULT_PLAYBACK_SPEED,
    val voice: NarrationVoice = heartVoice,
    val passageProgress: Float? = null,
    val passageOffsetMs: Long = 0,
    val error: String? = null,
    val canReturnFromBookmark: Boolean = false,
)

internal object ListeningRoom {
    val book = MutableStateFlow<Book?>(null)
    val playback = MutableStateFlow(Playback())
    val playbackNeedsAudio = MutableStateFlow(false)
    var service: NarrationService? = null
    private val clearingAudio = MutableStateFlow(emptySet<String>())

    fun isClearingAudio(id: String) = id in clearingAudio.value

    fun refreshSavedPlayback(current: Book, storage: BookStorage, positionChanged: Boolean) {
        val playerService = service
        if (playerService != null && playerService.hasLoaded(current.id)) {
            if (positionChanged) playerService.reloadProgress(current.id)
            else playerService.reloadSpeed(current.id)
        } else if (book.value?.id == current.id) {
            val saved = storage.position(current)
            val index = current.timeline.index(saved)
            val position = current.timeline.position(index)
            val voice = storage.availableVoice(current)
            playback.value = Playback(
                chapter = position.chapter,
                passage = position.passage,
                finished = saved.finished,
                canSkipBack = index > 0,
                canSkipForward = index < current.timeline.size - 1,
                speed = storage.speed(current),
                voice = voice,
                passageOffsetMs = if (voice == storage.voice(current)) saved.offsetMs else 0,
                canReturnFromBookmark = storage.hasBookmarkReturn(current),
            )
        }
    }

    suspend fun clearAudio(context: Context, id: String, afterClear: suspend () -> Unit = {}) {
        withContext(Dispatchers.Main.immediate + NonCancellable) {
            check(!isClearingAudio(id))
            clearingAudio.value += id
            try {
                if (NarrationPreparation.enabled(context) && BookStorage(context).selectedBookId() == id) {
                    NarrationPreparation.cancel(context)
                }
                service?.releaseCachedAudio(id)
                Narrator.clear(context, id)
                afterClear()
            } finally {
                clearingAudio.value -= id
            }
        }
    }

    fun unselect(context: Context, id: String) {
        service?.unload(id)
        if (book.value?.id == id) {
            book.value = null
            playback.value = Playback()
        }
        PlaybackWidget.clear(context, id)
    }

    fun send(context: Context, action: String, argument: Int = 0, bookId: String? = null) {
        context.startService(Intent(context, NarrationService::class.java).setAction(action)
            .putExtra("argument", argument).putExtra("bookId", bookId))
    }

    fun jumpToBookmark(context: Context, bookId: String, bookmarkId: String) {
        context.startService(Intent(context, NarrationService::class.java).setAction("bookmark")
            .putExtra("bookId", bookId).putExtra("bookmarkId", bookmarkId))
    }

    fun jumpToBookmark(context: Context, bookId: String, passageIndex: Int) {
        send(context, "bookmark", argument = passageIndex, bookId = bookId)
    }
}

/** Retains one native model per process, and never runs inference concurrently. */
internal object Narrator {
    private data class CacheRevision(val writes: Long = 0, val invalidations: Long = 0)

    private val lock = Mutex()
    private val cacheRevision = MutableStateFlow(CacheRevision())
    private val activeWrite = MutableStateFlow<NarrationCacheActivity?>(null)
    val cacheActivity = activeWrite.asStateFlow()
    private var engine: OfflineTts? = null
    private var downloadedEngine = false

    private fun audioFolder(context: Context) = File(context.filesDir, "narration")

    fun invalidateCacheReadout() {
        cacheRevision.update { it.copy(invalidations = it.invalidations + 1) }
    }

    fun observeCachedAhead(context: Context, book: Book) = flow {
        val starts = ListeningRoom.playback.map {
            val index = book.timeline.index(BookPosition(it.chapter, it.passage))
            Triple(index, it.voice, it.finished)
        }.distinctUntilChanged()
        var window = PreparedNarrationWindow(0)
        var lastVoice: NarrationVoice? = null
        var lastInvalidation = -1L
        var rules = emptyMap<String, String>()

        starts.combine(cacheRevision) { start, revision -> start to revision }
            .collect { (start, revision) ->
                val (index, voice, finished) = start
                if (finished) {
                    emit(CachedNarrationAhead(index, voice, 0, 0))
                    return@collect
                }
                if (lastVoice != voice || lastInvalidation != revision.invalidations) {
                    window = PreparedNarrationWindow(index)
                    lastVoice = voice
                    lastInvalidation = revision.invalidations
                    rules = rulesFor(context, book.id, voice)
                }

                // Keep the already validated range and only inspect newly reachable files.
                window.moveTo(index, 0)
                val cache = caches(context, book.id, voice)
                while (window.next < book.timeline.size) {
                    currentCoroutineContext().ensureActive()
                    val position = book.timeline.position(window.next)
                    val passage = book.chapters[position.chapter].passages[position.passage]
                    val audio = cache.find(passage.forSynthesis(rules)) ?: break
                    window.append(audio.durationMs)
                }
                emit(CachedNarrationAhead(index, voice, window.moveTo(index, 0), window.firstPassageMs))
            }
    }.flowOn(Dispatchers.IO)

    suspend fun clear(context: Context, bookId: String) = withContext(Dispatchers.IO) {
        lock.withLock {
            try {
                check(File(audioFolder(context), bookId).deleteRecursively()) { "Could not clear saved audio." }
            } finally {
                invalidateCacheReadout()
            }
        }
    }

    suspend fun pruneAudio(context: Context, shouldRemove: (File) -> Boolean) = withContext(Dispatchers.IO) {
        val candidates = audioFolder(context).listFiles().orEmpty().filter { it.isDirectory && shouldRemove(it) }
        if (candidates.isNotEmpty()) lock.withLock {
            for (folder in candidates) {
                if (shouldRemove(folder)) {
                    if (!folder.deleteRecursively()) android.util.Log.w("Folio", "Could not clean up saved audio")
                    invalidateCacheReadout()
                }
            }
        }
    }

    suspend fun prepare(context: Context, bookId: String, passage: Passage, voice: NarrationVoice): NarrationAudio =
        checkNotNull(prepareAudio(context, bookId, passage, voice) { true })

    suspend fun prepareAhead(
        context: Context,
        bookId: String,
        passage: Passage,
        voice: NarrationVoice,
        checkSupply: (startingPassage: Boolean) -> Boolean,
    ): NarrationAudio? = prepareAudio(context, bookId, passage, voice, checkSupply)

    private suspend fun prepareAudio(
        context: Context,
        bookId: String,
        passage: Passage,
        voice: NarrationVoice,
        checkSupply: (startingPassage: Boolean) -> Boolean,
    ): NarrationAudio? = withContext(Dispatchers.IO) {
        if (!checkSupply(true)) return@withContext null
        val spoken = passage.forSynthesis(rulesFor(context, bookId, voice))
        val cache = caches(context, bookId, voice)
        cache.find(spoken)?.let { return@withContext it }
        lock.withLock {
            if (!checkSupply(true)) return@withLock null
            cache.find(spoken)?.let { return@withLock it }
            activeWrite.value = NarrationCacheActivity(bookId, voice)
            try {
                val audio = synthesize(context, spoken, voice)
                if (!checkSupply(false)) return@withLock null
                val workContext = currentCoroutineContext()
                val saved = cache.write(context, spoken, audio) {
                    workContext.ensureActive()
                    checkSupply(false)
                } ?: return@withLock null
                cacheRevision.update { it.copy(writes = it.writes + 1) }
                saved
            } finally {
                activeWrite.value = null
            }
        }
    }

    private fun caches(context: Context, bookId: String, voice: NarrationVoice) =
        NarrationCacheFormats(File(audioFolder(context), bookId), voice, NarrationEncoding.preferred(context))

    private fun NarrationCacheFormats.write(
        context: Context,
        passage: Passage,
        audio: GeneratedAudio,
        canSave: () -> Boolean,
    ): NarrationAudio? {
        fun canEncodeOnCurrentPower() =
            NarrationEncoding.allowAacOnBattery(context) || isOnExternalPower(context)

        if (NarrationEncoding.preferred(context) == NarrationEncoding.AAC && canEncodeOnCurrentPower()) {
            try {
                return aac.getOrRender(passage) { file ->
                    writeAac(file, audio.samples, audio.sampleRate, passage.pauseMs) {
                        canSave() && canEncodeOnCurrentPower()
                    }
                }
            } catch (_: AacEncodingInterrupted) {
                // Playback can fall back to WAV when AAC is no longer allowed on battery.
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                android.util.Log.w("Folio", "Could not cache AAC narration; using WAV", failure)
            }
        }
        if (!canSave()) return null
        return wav.getOrRender(passage) { file ->
            writeWav(file, audio.samples, audio.sampleRate, passage.pauseMs)
        }
    }

    suspend fun preview(context: Context, passage: Passage, voice: NarrationVoice, file: File, bookId: String? = null) =
        withContext(Dispatchers.IO) {
            val spoken = if (bookId == null) passage else passage.forSynthesis(rulesFor(context, bookId, voice))
            lock.withLock {
                val audio = synthesize(context, spoken, voice)
                writeWav(file, audio.samples, audio.sampleRate, spoken.pauseMs)
            }
        }

    // The cache keys the text sent to the narrator, so unaffected passages stay reusable.
    private fun rulesFor(context: Context, bookId: String, voice: NarrationVoice): Map<String, String> =
        if (voice.downloadable) emptyMap() else PronunciationStore(context).rules(bookId)

    private fun Passage.forSynthesis(rules: Map<String, String>): Passage =
        if (rules.isEmpty()) this else copy(text = spokenText(text, rules))

    suspend fun releaseDownloadedModel() = lock.withLock {
        if (downloadedEngine) {
            engine?.free()
            engine = null
        }
    }

    private fun synthesize(context: Context, passage: Passage, voice: NarrationVoice): GeneratedAudio {
        if (engine != null && downloadedEngine != voice.downloadable) {
            engine?.free()
            engine = null
        }
        val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)
        val tts = engine ?: if (voice.downloadable) {
            check(ModelDownloads.isInstalled(context))
            val directory = ModelDownloads.directory(context)
            OfflineTts(config = OfflineTtsConfig(model = OfflineTtsModelConfig(
                supertonic = OfflineTtsSupertonicModelConfig(
                    durationPredictor = File(directory, "duration_predictor.int8.onnx").path,
                    textEncoder = File(directory, "text_encoder.int8.onnx").path,
                    vectorEstimator = File(directory, "vector_estimator.int8.onnx").path,
                    vocoder = File(directory, "vocoder.int8.onnx").path,
                    ttsJson = File(directory, "tts.json").path,
                    unicodeIndexer = File(directory, "unicode_indexer.bin").path,
                    voiceStyle = File(directory, "voice.bin").path,
                ),
                numThreads = threads,
            )))
        } else {
            OfflineTts(
                context.assets,
                OfflineTtsConfig(
                    model = OfflineTtsModelConfig(
                        kokoro = OfflineTtsKokoroModelConfig(
                            model = "kokoro/model.onnx",
                            voices = "kokoro/voices.bin",
                            tokens = "kokoro/tokens.txt",
                            dataDir = phonemizer(context),
                            lexicon = "kokoro/lexicon-us-en.txt",
                            lang = "en-us",
                        ),
                        numThreads = threads,
                    ),
                ),
            )
        }
        engine = tts
        downloadedEngine = voice.downloadable
        val audio = passage.text.takeIf(String::isNotBlank)?.let {
            if (voice == heartVoice) tts.generate(it, sid = voice.speaker)
            else tts.generateWithConfig(it, GenerationConfig(
                sid = voice.speaker,
                numSteps = if (voice.downloadable) 8 else 5,
                extra = mapOf("lang" to if (voice.language == "en-GB") "en" else voice.language.lowercase()),
            ))
        }
        check(audio == null || audio.samples.isNotEmpty()) { "The narrator returned empty audio." }
        return audio ?: GeneratedAudio(FloatArray(0), tts.sampleRate())
    }

    // Sherpa reads the ONNX weights from assets, but eSpeak requires a real directory.
    private fun phonemizer(context: Context): String {
        val root = File(context.filesDir, "kokoro-v1.0")
        val data = File(root, "espeak-ng-data")
        val complete = File(root, ".ready")
        if (!complete.exists()) {
            fun copy(path: String, destination: File) {
                val entries = context.assets.list(path).orEmpty()
                if (entries.isEmpty()) {
                    context.assets.open(path).use { from -> destination.outputStream().use { from.copyTo(it) } }
                } else {
                    destination.mkdirs()
                    for (entry in entries) copy("$path/$entry", File(destination, entry))
                }
            }
            copy("kokoro/espeak-ng-data", data)
            complete.createNewFile()
        }
        return data.absolutePath
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
class NarrationService : MediaSessionService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var player: ExoPlayer
    private lateinit var session: MediaSession
    private lateinit var storage: BookStorage
    private var book: Book? = null
    private var voice = heartVoice
    private var cursor = 0
    private var offsetMs = 0L
    private var completed = false
    private var next = 0
    private var first = 0
    private val queuedDurations = mutableMapOf<Int, Long>()
    private var failedPassage: Int? = null
    private var generation: Job? = null
    private var progressUpdates: Job? = null
    private var error: String? = null
    private var cuttingOver = false
    private var persisted: Pair<String, BookPosition>? = null
    private var preparationTarget: Triple<String, Int, NarrationVoice>? = null
    private var lastPreparationTopUp = 0L
    private var lastListeningRecorded = 0L
    private var lastProgressSync = 0L
    private lateinit var notifications: NarrationNotification
    private lateinit var synthesisWakeLock: PowerManager.WakeLock
    private var restoringWidgetBook = false

    override fun onCreate() {
        super.onCreate()
        storage = BookStorage(applicationContext)
        synthesisWakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$packageName:narration").apply {
                setReferenceCounted(false)
            }
        // Older versions used temporary session directories under this cache.
        scope.launch(Dispatchers.IO) {
            File(cacheDir, "narration").listFiles().orEmpty().filter(File::isDirectory)
                .forEach { it.deleteRecursively() }
        }
        player = ExoPlayer.Builder(this).build().apply {
            setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(),
                true,
            )
            setHandleAudioBecomingNoisy(true)
            setWakeMode(C.WAKE_MODE_LOCAL)
            addListener(object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) {
                    if (cuttingOver) return
                    trimQueue()
                    maintainQueue()
                    if (events.containsAny(Player.EVENT_POSITION_DISCONTINUITY, Player.EVENT_PLAY_WHEN_READY_CHANGED,
                             Player.EVENT_PLAYBACK_STATE_CHANGED)) save()
                }

                override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                    if (cuttingOver) return
                    book?.let { storage.saveSpeed(it, playbackParameters.speed) }
                }

                override fun onPlayerError(error: PlaybackException) {
                    this@NarrationService.error = "Playback stopped. Tap play to retry."
                    player.pause()
                    publish()
                }
            })
        }
        val controls = object : ForwardingPlayer(player) {
            override fun play() = resumeNarration()
            override fun stop() = player.pause()
            override fun setPlayWhenReady(playWhenReady: Boolean) {
                if (playWhenReady) resumeNarration() else pause()
            }
            override fun seekToNext() = skip(1)
            override fun seekToNextMediaItem() = skip(1)
            override fun seekToPrevious() = skip(-1)
            override fun seekToPreviousMediaItem() = skip(-1)
            override fun getAvailableCommands(): Player.Commands = super.getAvailableCommands().buildUpon()
                .addAll(Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                    Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                .build()
            override fun isCommandAvailable(command: Int) = getAvailableCommands().contains(command)
        }
        notifications = NarrationNotification(this)
        session = MediaSession.Builder(this, controls).setSessionActivity(notifications.openApp).build()
        addSession(session)
        ListeningRoom.service = this
        scope.launch {
            ModelDownloads.status.collect { refreshVoice() }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession = session

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == PlaybackWidget.ACTION) {
            widgetControl(intent.getIntExtra("argument", 0))
            return START_NOT_STICKY
        }
        if (book == null && intent?.action in setOf("chapter", "skip", "toggle")) openSelection()
        when (intent?.action) {
            "open" -> openSelection()
            "chapter" -> selectChapter(intent.getIntExtra("argument", 0))
            "bookmark" -> selectBookmark(intent.getStringExtra("bookId"), intent.getStringExtra("bookmarkId"),
                intent.getIntExtra("argument", -1))
            "bookmark-return" -> returnFromBookmark(intent.getStringExtra("bookId"))
            "skip" -> skip(intent.getIntExtra("argument", 0))
            "toggle" -> toggle()
            "speed" -> stepSpeed(intent.getIntExtra("argument", 0))
            "voice" -> {
                openSelection()
                refreshVoice()
            }
            else -> return super.onStartCommand(intent, flags, startId)
        }
        return START_NOT_STICKY
    }

    private fun stepSpeed(direction: Int) {
        if (direction != -1 && direction != 1) return
        openSelection()
        if (book == null) return
        val percent = (player.playbackParameters.speed * 100).roundToInt()
        val speed = ((percent + direction * SPEED_STEP_PERCENT) / 100f)
            .coerceIn(MIN_PLAYBACK_SPEED, MAX_PLAYBACK_SPEED)
        player.setPlaybackSpeed(speed)
    }

    private fun toggle() {
        if (player.playWhenReady && !isFinished()) player.pause() else resumeNarration()
    }

    private fun widgetControl(command: Int) {
        if (restoringWidgetBook) return
        // Widget clicks may start us with no Activity or already-loaded book. Promote
        // before reading the EPUB so we meet the foreground service start deadline.
        if (!notifications.foreground) {
            notifications.update(session, book?.title ?: getString(R.string.widget_title),
                getString(R.string.widget_preparing), requested = true, preparing = false)
        }
        if (book != null) {
            if (command == 0) toggle() else skip(command)
            publish()
            return
        }
        restoringWidgetBook = true
        scope.launch {
            try {
                val restored = ListeningRoom.book.value ?: storage.restore()
                if (ListeningRoom.book.value == null) ListeningRoom.book.value = restored
                openSelection()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                android.util.Log.w("Folio", "Could not restore the widget's book", failure)
            } finally {
                restoringWidgetBook = false
            }
            if (book == null) {
                notifications.close()
                stopSelf()
            } else {
                if (command == 0) toggle() else skip(command)
                publish()
            }
        }
    }

    // Media3's default foreground decision requires READY or BUFFERING. We also need
    // foreground while the first passage is being generated or the local playlist runs dry.
    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) = Unit

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!notifications.foreground) stopSelf()
    }

    private fun resetPlayer(index: Int, offset: Long, finished: Boolean) {
        generation?.cancel()
        generation = null
        player.pause()
        player.stop()
        player.clearMediaItems()
        cursor = index
        offsetMs = offset
        completed = finished
        first = index
        next = index
        queuedDurations.clear()
        failedPassage = null
        error = null
    }

    internal fun releaseCachedAudio(id: String) {
        if (book?.id != id) return
        save()
        cuttingOver = true
        resetPlayer(currentIndex(), currentOffset(), isFinished())
        cuttingOver = false
        maintainQueue()
    }

    internal fun unload(id: String) {
        if (book?.id != id) return
        save(sync = true)
        cuttingOver = true
        book = null
        resetPlayer(0, 0, finished = false)
        cuttingOver = false
        ListeningRoom.playbackNeedsAudio.value = false
        updateProgressTimer()
        if (synthesisWakeLock.isHeld) synthesisWakeLock.release()
        notifications.close()
    }

    private fun openSelection() {
        val current = ListeningRoom.book.value ?: return
        if (book?.id == current.id) return
        save(sync = true)
        loadProgress(current)
    }

    internal fun savePosition(id: String) {
        if (book?.id == id) save()
    }

    internal fun hasLoaded(id: String): Boolean = book?.id == id

    internal fun listeningPosition(id: String): BookPosition? =
        book?.takeIf { it.id == id }?.let(::currentPosition)

    internal fun captureBookmark(id: String): BookBookmark? {
        val current = book?.takeIf { it.id == id } ?: return null
        val index = currentIndex()
        val offset = currentOffset()
        val duration = queuedDurations[index] ?: player.duration
        val fraction = when {
            isFinished() -> 1f
            duration > 0 -> offset.toFloat() / duration
            offset == 0L -> 0f
            else -> null
        }
        return BookBookmark.capture(current, current.timeline.position(index).copy(offsetMs = offset), voice.id, fraction)
    }

    internal fun reloadProgress(id: String) {
        val current = book ?: return
        if (current.id == id) loadProgress(current)
    }

    internal fun reloadSpeed(id: String) {
        val current = book?.takeIf { it.id == id } ?: return
        player.setPlaybackSpeed(storage.speed(current))
        publish()
    }

    private fun loadProgress(current: Book) {
        val selectedVoice = storage.availableVoice(current)
        val position = storage.position(current).let {
            if (selectedVoice == storage.voice(current)) it else {
                it.copy(offsetMs = 0).also { position -> storage.saveVoice(current, selectedVoice, position) }
            }
        }
        cuttingOver = true
        book = current
        voice = selectedVoice
        lastListeningRecorded = 0L
        lastProgressSync = 0L
        resetPlayer(current.timeline.index(position), position.offsetMs, position.finished)
        player.setPlaybackSpeed(storage.speed(current))
        persisted = current.id to position
        cuttingOver = false
        maintainQueue()
    }

    internal fun pauseForPreview() {
        player.pause()
    }

    internal fun refreshPronunciations(bookId: String?) {
        val current = book ?: return
        if (voice.downloadable || (bookId != null && current.id != bookId)) return
        val finished = isFinished()
        startAt(currentIndex(), currentOffset(), player.playWhenReady && !finished, finished)
    }

    internal fun refreshVoice() {
        val current = book ?: return
        val selected = storage.availableVoice(current)
        if (selected == voice) return
        val index = currentIndex()
        val finished = isFinished()
        val resume = player.playWhenReady && !finished
        val position = current.timeline.position(index).copy(finished = finished)
        voice = selected
        storage.saveVoice(current, voice, position)
        persisted = current.id to position
        cuttingOver = true
        resetPlayer(index, 0, finished)
        if (resume) requestPlayback()
        cuttingOver = false
        maintainQueue()
        schedulePreparation(current, position)
    }

    private fun selectChapter(chapter: Int) {
        val current = book ?: return
        if (chapter !in current.chapters.indices) return
        jump(current.timeline.index(BookPosition(chapter)), autoplay = player.playWhenReady && !isFinished())
    }

    private fun selectBookmark(id: String?, bookmarkId: String?, passageIndex: Int) {
        if (ListeningRoom.book.value?.id != id) return
        openSelection()
        val current = book?.takeIf { it.id == id } ?: return
        val bookmark = storage.savedBookmarks(current).firstOrNull { it.id == bookmarkId }?.bookmark
        val position = bookmark?.position ?: passageIndex.takeIf { it in 0 until current.timeline.size }
            ?.let(current.timeline::position) ?: return
        storage.rememberBookmarkReturn(current, currentPosition(current), voice)
        val offset = position.offsetMs.takeIf { bookmark?.voiceId == voice.id } ?: 0
        jump(current.timeline.index(position), autoplay = player.playWhenReady && !isFinished(), offset = offset)
    }

    private fun returnFromBookmark(id: String?) {
        if (ListeningRoom.book.value?.id != id) return
        openSelection()
        val current = book?.takeIf { it.id == id } ?: return
        val point = storage.bookmarkReturn(current) ?: return
        val position = if (point.voiceId == voice.id) point.position else point.position.copy(offsetMs = 0)
        val target = current.timeline.index(position)
        storage.completeBookmarkReturn(current, position)
        persisted = current.id to position
        if (position.finished) {
            startAt(target, position.offsetMs, autoplay = false, finished = true)
        } else {
            jump(target, autoplay = player.playWhenReady && !isFinished(), offset = position.offsetMs)
        }
    }

    private fun skip(delta: Int) {
        val timeline = book?.timeline ?: return
        val target = currentIndex() + delta
        if ((delta != -1 && delta != 1) || target !in 0 until timeline.size) return
        jump(target, autoplay = player.playWhenReady && !isFinished())
    }

    private fun jump(target: Int, autoplay: Boolean, offset: Long = 0) {
        if (error == null && !completed && player.playbackState != Player.STATE_IDLE &&
            target in first until next && player.mediaItemCount > 0
        ) {
            player.seekTo(target - first, offset.coerceAtMost(queuedDurations.getValue(target)))
            if (autoplay) requestPlayback() else player.pause()
            maintainQueue()
            save()
        } else {
            startAt(target, offset, autoplay)
        }
        if (autoplay && book?.id == storage.selectedBookId()) {
            NarrationPreparation.schedule(this, replace = false)
        }
    }

    private fun resumeNarration() {
        if (book == null) openSelection()
        val current = book ?: return
        if (ListeningRoom.isClearingAudio(current.id)) return
        when {
            isFinished() -> startAt(0, 0, true)
            error != null -> startAt(currentIndex(), currentOffset(), true)
            else -> {
                requestPlayback()
                maintainQueue()
            }
        }
    }

    private fun startAt(index: Int, offset: Long, autoplay: Boolean, finished: Boolean = false) {
        cuttingOver = true
        resetPlayer(index, offset, finished)
        if (autoplay) requestPlayback()
        cuttingOver = false
        maintainQueue()
        save()
    }

    private fun requestPlayback() {
        if (book?.let { ListeningRoom.isClearingAudio(it.id) } == true) return
        // Since Android 15, background audio focus requires an already foreground service.
        if (!notifications.foreground) {
            try {
                updateNotification(requested = true)
            } catch (denied: IllegalStateException) {
                android.util.Log.w("Folio", "Android rejected starting foreground playback", denied)
                error = "Android couldn't start background playback. Open Folio and tap play."
                return
            }
        }
        player.play()
    }

    private fun currentIndex(): Int = player.currentMediaItem?.mediaId?.toIntOrNull() ?: cursor
    private fun currentOffset(): Long =
        if (player.playbackState == Player.STATE_IDLE && currentIndex() == cursor) offsetMs
        else player.currentPosition.coerceAtLeast(0)

    private fun trimQueue() {
        if (player.playbackState == Player.STATE_IDLE) return
        val count = player.currentMediaItemIndex - 3
        if (count <= 0) return
        cuttingOver = true
        repeat(count) { queuedDurations.remove(first + it) }
        first += count
        player.removeMediaItems(0, count)
        cuttingOver = false
    }

    private fun appendPrepared(current: Book, index: Int, audio: NarrationAudio) {
        val chapter = current.chapters[current.timeline.position(index).chapter]
        val item = MediaItem.Builder()
            .setMediaId(index.toString())
            .setUri(Uri.fromFile(audio.file))
            .setMediaMetadata(MediaMetadata.Builder()
                .setTitle(chapter.title)
                .setArtist(current.author)
                .setAlbumTitle(current.title)
                .build())
            .build()
        cuttingOver = true
        try {
            val oldCount = player.mediaItemCount
            val ranDry = oldCount > 0 && player.playbackState == Player.STATE_ENDED
            queuedDurations[index] = audio.durationMs
            next++
            player.addMediaItem(item)
            when {
                oldCount == 0 -> {
                    player.seekTo(0, offsetMs.coerceAtMost(audio.durationMs))
                    player.prepare()
                }
                ranDry -> player.seekToDefaultPosition(oldCount)
            }
        } finally {
            cuttingOver = false
        }
    }

    private fun maintainQueue() {
        val selected = book ?: return
        if (player.isPlaying) {
            val now = System.currentTimeMillis()
            // The progress timer runs every second; retention only needs an occasional write.
            if (lastListeningRecorded == 0L || now - lastListeningRecorded >= TimeUnit.HOURS.toMillis(1)) {
                storage.recordListening(selected, now)
                lastListeningRecorded = now
            }
        }
        if (error == null && failedPassage == next &&
            (player.mediaItemCount == 0 || player.playbackState == Player.STATE_ENDED)
        ) {
            error = "Could not generate narration. Tap play to retry."
            player.pause()
        }
        val generating = generation?.isActive == true
        val refill = needsAudio(REFILL_MS)
        ListeningRoom.playbackNeedsAudio.value = refill || (generating && needsAudio(TARGET_BUFFER_MS))
        publish()
        updateProgressTimer()
        if (generating || !refill) return
        generation = scope.launch(start = CoroutineStart.LAZY) {
            while (isActive && needsAudio(TARGET_BUFFER_MS)) {
                val current = book ?: break
                val index = next
                val selectedVoice = voice
                val position = current.timeline.position(index)
                val passage = current.chapters[position.chapter].passages[position.passage]
                val audio = try {
                    Narrator.prepare(applicationContext, current.id, passage, selectedVoice)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    if (book === current && voice == selectedVoice && next == index) {
                        android.util.Log.e("Folio", "Narration failed for passage $index", failure)
                        failedPassage = index
                    }
                    null
                } catch (failure: LinkageError) {
                    if (book === current && voice == selectedVoice && next == index) {
                        android.util.Log.e("Folio", "Narrator unavailable", failure)
                        error = "This device could not load the offline narrator."
                        player.pause()
                    }
                    null
                }
                // A pause keeps this passage; a jump or book switch may have changed the target.
                if (audio != null && book === current && voice == selectedVoice && next == index) {
                    appendPrepared(current, index, audio)
                }
                maintainQueue()
            }
        }
        generation?.start()
    }

    private fun needsAudio(thresholdMs: Long): Boolean {
        val current = book ?: return false
        if (!player.playWhenReady || player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE ||
            error != null || isFinished() || failedPassage == next || next >= current.timeline.size ||
            ListeningRoom.isClearingAudio(current.id)
        ) return false

        val index = currentIndex()
        if (player.playbackState == Player.STATE_ENDED) return true
        if (next - index >= MAX_BUFFER_PASSAGES) return false
        val audioMs = (index until next).sumOf { queuedDurations.getValue(it) }
        val remainingMs = (audioMs - currentOffset()).coerceAtLeast(0)
        return remainingMs < thresholdMs * player.playbackParameters.speed
    }

    private fun updateProgressTimer() {
        if (!player.isPlaying) {
            progressUpdates?.cancel()
            progressUpdates = null
        } else if (progressUpdates == null) {
            progressUpdates = scope.launch {
                while (isActive) {
                    delay(1_000)
                    maintainQueue()
                    save()
                }
            }
        }
    }

    private fun isFinished(): Boolean = completed ||
        (book?.timeline?.size == next && player.playbackState == Player.STATE_ENDED &&
            currentIndex() == next - 1)

    private fun currentPosition(current: Book): BookPosition =
        current.timeline.position(currentIndex()).copy(offsetMs = currentOffset(),
            finished = isFinished())

    private fun save(sync: Boolean = false) {
        val current = book ?: return
        val position = currentPosition(current)
        val entry = current.id to position
        if (entry != persisted) {
            storage.save(current, position)
            persisted = entry
        }
        schedulePreparation(current, position)
        val now = android.os.SystemClock.elapsedRealtime()
        if (sync || !player.isPlaying || now - lastProgressSync >= 60_000L) {
            storage.syncChanged(current.id)
            lastProgressSync = now
        }
    }

    private fun schedulePreparation(current: Book, position: BookPosition) {
        if (!NarrationPreparation.enabled(this) || position.finished ||
            ListeningRoom.isClearingAudio(current.id) || storage.selectedBookId() != current.id
        ) return

        if (player.playWhenReady) {
            preparationTarget = null
            val now = android.os.SystemClock.elapsedRealtime()
            if (lastPreparationTopUp == 0L || now - lastPreparationTopUp >= PREPARATION_TOP_UP_MS) {
                lastPreparationTopUp = now
                NarrationPreparation.schedule(this, replace = false)
            }
        } else {
            val target = Triple(current.id, current.timeline.index(position), voice)
            if (target != preparationTarget) {
                preparationTarget = target
                NarrationPreparation.schedule(this, replace = false)
            }
        }
    }

    private fun publish() {
        val finished = isFinished()
        val index = currentIndex()
        val position = book?.timeline?.position(index) ?: BookPosition()
        val offset = currentOffset()
        val duration = queuedDurations[index] ?: player.duration
        val waiting = book != null && player.playWhenReady && !player.isPlaying && !finished && error == null &&
            (player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_BUFFERING ||
                player.playbackState == Player.STATE_ENDED)
        if (waiting && !synthesisWakeLock.isHeld) synthesisWakeLock.acquire(10 * 60_000L)
        if (!waiting && synthesisWakeLock.isHeld) synthesisWakeLock.release()
        ListeningRoom.playback.value = Playback(
            chapter = position.chapter,
            passage = position.passage,
            playing = player.isPlaying,
            playRequested = player.playWhenReady && !finished,
            waiting = waiting,
            finished = finished,
            canSkipBack = index > 0,
            canSkipForward = book?.let { index < it.timeline.size - 1 } ?: false,
            speed = player.playbackParameters.speed,
            voice = voice,
            passageProgress = duration.takeIf { it > 0 }?.let { (offset.toFloat() / it).coerceIn(0f, 1f) },
            passageOffsetMs = offset,
            error = error,
            canReturnFromBookmark = book?.let(storage::hasBookmarkReturn) == true,
        )
        book?.let { PlaybackWidget.publish(this, it, ListeningRoom.playback.value) }
        if (!restoringWidgetBook) updateNotification()
    }

    private fun updateNotification(requested: Boolean = ListeningRoom.playback.value.playRequested) {
        val current = book ?: return
        val chapter = current.chapters[current.timeline.position(currentIndex()).chapter].title
        notifications.update(session, current.title, chapter, requested,
            requested && (player.playbackState != Player.STATE_READY))
    }

    override fun onDestroy() {
        if (ListeningRoom.service === this) ListeningRoom.service = null
        save(sync = true)
        cuttingOver = true
        scope.cancel()
        if (synthesisWakeLock.isHeld) synthesisWakeLock.release()
        notifications.close()
        session.release()
        player.release()
        ListeningRoom.playbackNeedsAudio.value = false
        ListeningRoom.playback.value = ListeningRoom.playback.value.copy(
            playing = false, playRequested = false, waiting = false,
        )
        book?.let { PlaybackWidget.publish(this, it, ListeningRoom.playback.value) }
        super.onDestroy()
    }

    private companion object {
        const val SPEED_STEP_PERCENT = 5
        const val REFILL_MS = 45_000L
        const val TARGET_BUFFER_MS = 90_000L
        const val MAX_BUFFER_PASSAGES = 64
        const val PREPARATION_TOP_UP_MS = 5 * 60_000L
    }
}
