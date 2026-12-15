package app.folio.reader

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class Playback(
    val chapter: Int = 0,
    val passage: Int = 0,
    val playing: Boolean = false,
    val playRequested: Boolean = false,
    val waiting: Boolean = false,
    val finished: Boolean = false,
    val canSkipBack: Boolean = false,
    val canSkipForward: Boolean = false,
    val speed: Float = 1f,
    val error: String? = null,
)

internal object ListeningRoom {
    val book = MutableStateFlow<Book?>(null)
    val playback = MutableStateFlow(Playback())

    fun send(context: Context, action: String, argument: Int = 0) {
        context.startService(Intent(context, NarrationService::class.java).setAction(action)
            .putExtra("argument", argument))
    }
}

/** Retains one native model per process, and never runs inference concurrently. */
private object Narrator {
    private val lock = Mutex()
    private var engine: OfflineTts? = null

    suspend fun render(context: Context, passage: Passage, file: File) = withContext(Dispatchers.IO) {
        lock.withLock {
            val tts = engine ?: OfflineTts(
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
                        numThreads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4),
                    ),
                ),
            ).also { engine = it }
            val audio = passage.text.takeIf(String::isNotBlank)?.let { tts.generate(it, sid = 3) }
            val rate = audio?.sampleRate ?: tts.sampleRate()
            val samples = audio?.samples ?: FloatArray(0)
            check(audio == null || samples.isNotEmpty()) { "The narrator returned empty audio." }
            writeWav(file, samples, rate, passage.pauseMs)
        }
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

private fun writeWav(file: File, samples: FloatArray, rate: Int, pauseMs: Int) {
    val count = samples.size + rate * pauseMs / 1000
    val pcm = java.nio.ByteBuffer.allocate(44 + count * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
    pcm.put("RIFF".toByteArray()).putInt(36 + count * 2).put("WAVEfmt ".toByteArray())
    pcm.putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
    pcm.put("data".toByteArray()).putInt(count * 2)
    for (sample in samples) {
        pcm.putShort((sample.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort())
    }
    file.writeBytes(pcm.array())
}

@androidx.annotation.OptIn(UnstableApi::class)
class NarrationService : MediaSessionService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var player: ExoPlayer
    private lateinit var session: MediaSession
    private lateinit var storage: BookStorage
    private var book: Book? = null
    private var cursor = 0
    private var offsetMs = 0L
    private var completed = false
    private var next = 0
    private var first = 0
    private val rendered = mutableSetOf<Int>()
    private var generation: Job? = null
    private var directory: File? = null
    private var error: String? = null
    private var cuttingOver = false
    private var persisted: Pair<String, BookPosition>? = null

    override fun onCreate() {
        super.onCreate()
        storage = BookStorage(applicationContext)
        val staleAudio = File(cacheDir, "narration").listFiles().orEmpty()
        scope.launch(Dispatchers.IO) { staleAudio.forEach { it.deleteRecursively() } }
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
                    publish()
                    if (events.containsAny(Player.EVENT_POSITION_DISCONTINUITY, Player.EVENT_PLAY_WHEN_READY_CHANGED,
                            Player.EVENT_PLAYBACK_STATE_CHANGED)) save()
                    fillQueue()
                }

                override fun onPlayerError(error: PlaybackException) {
                    this@NarrationService.error = "Playback stopped. Tap play to retry."
                    player.pause()
                    publish()
                }
            })
        }
        val openApp = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val controls = object : ForwardingPlayer(player) {
            override fun play() = resumeNarration()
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
        session = MediaSession.Builder(this, controls).setSessionActivity(openApp).build()
        scope.launch {
            while (isActive) {
                delay(3_000)
                save()
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession = session

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (book == null && intent?.action in setOf("chapter", "skip", "toggle", "speed")) openSelection()
        when (intent?.action) {
            "open" -> openSelection()
            "chapter" -> selectChapter(intent.getIntExtra("argument", 0))
            "skip" -> skip(intent.getIntExtra("argument", 0))
            "toggle" -> if (player.playWhenReady && !isFinished()) player.pause() else resumeNarration()
            "speed" -> {
                player.setPlaybackSpeed(when (player.playbackParameters.speed) {
                    1f -> 1.15f
                    1.15f -> 1.3f
                    1.3f -> 0.85f
                    else -> 1f
                })
                publish()
            }
            else -> return super.onStartCommand(intent, flags, startId)
        }
        return START_NOT_STICKY
    }

    private fun clearQueue() {
        cuttingOver = true
        val previous = generation
        previous?.cancel()
        generation = null
        val oldDir = directory
        directory = null
        scope.launch(Dispatchers.IO) {
            previous?.join()
            oldDir?.deleteRecursively()
        }
        player.pause()
        player.stop()
        player.clearMediaItems()
        rendered.clear()
        error = null
        cuttingOver = false
    }

    private fun openSelection() {
        val current = ListeningRoom.book.value ?: return
        save()
        val position = storage.position(current)
        clearQueue()
        book = current
        cursor = current.timeline.index(position)
        offsetMs = position.offsetMs
        completed = position.finished
        persisted = current.id to position
        publish()
    }

    private fun selectChapter(chapter: Int) {
        val current = book ?: return
        if (chapter !in current.chapters.indices) return
        jump(current.timeline.index(BookPosition(chapter)), autoplay = true)
    }

    private fun skip(delta: Int) {
        val timeline = book?.timeline ?: return
        val target = currentIndex() + delta
        if ((delta != -1 && delta != 1) || target !in 0 until timeline.size) return
        jump(target, autoplay = player.playWhenReady && !isFinished())
    }

    private fun jump(target: Int, autoplay: Boolean) {
        if (error == null && !completed && player.playbackState != Player.STATE_IDLE &&
            target in first until next && player.mediaItemCount > 0
        ) {
            player.seekToDefaultPosition(target - first)
            player.playWhenReady = autoplay
            publish()
            save()
        } else {
            startAt(target, 0, autoplay)
        }
    }

    private fun resumeNarration() {
        if (book == null) openSelection()
        if (book == null) return
        when {
            isFinished() -> startAt(0, 0, true)
            directory == null || error != null -> startAt(currentIndex(), currentOffset(), true)
            else -> {
                player.play()
                publish()
                fillQueue()
            }
        }
    }

    private fun startAt(index: Int, offset: Long, autoplay: Boolean) {
        clearQueue()
        cursor = index
        offsetMs = offset
        completed = false
        first = index
        next = index
        if (autoplay) {
            directory = File(cacheDir, "narration/${UUID.randomUUID()}").apply { mkdirs() }
            player.play()
        }
        publish()
        save()
        fillQueue()
    }

    private fun currentIndex(): Int = player.currentMediaItem?.mediaId?.toIntOrNull() ?: cursor
    private fun currentOffset(): Long =
        if (player.playbackState == Player.STATE_IDLE && currentIndex() == cursor) offsetMs
        else player.currentPosition.coerceAtLeast(0)

    private fun trimQueue() {
        if (player.playbackState == Player.STATE_IDLE) return
        val count = player.currentMediaItemIndex - 1
        if (count <= 0) return
        val obsolete = first until (first + count)
        first += count
        player.removeMediaItems(0, count)
        obsolete.forEach { index ->
            rendered.remove(index)
            directory?.let { File(it, "$index.wav").delete() }
        }
    }

    /** Keep the immediate queue full first; use spare synthesis time on the following chapter. */
    private fun nextWork(timeline: BookTimeline): Int? {
        val at = currentIndex()
        return timeline.nextToRender(at, next, rendered)
    }

    private fun fillQueue() {
        val current = book ?: return
        val folder = directory ?: return
        val timeline = current.timeline
        if (generation?.isActive == true || error != null || !player.playWhenReady ||
            nextWork(timeline) == null
        ) return
        generation = scope.launch {
            try {
                while (isActive && player.playWhenReady) {
                    val index = nextWork(timeline) ?: break
                    val position = timeline.position(index)
                    val chapter = current.chapters[position.chapter]
                    val file = File(folder, "$index.wav")
                    if (index !in rendered) {
                        Narrator.render(applicationContext, chapter.passages[position.passage], file)
                        rendered.add(index)
                    }
                    if (index != next || !timeline.needsQueueItem(currentIndex(), next)) continue
                    val item = MediaItem.Builder()
                        .setMediaId(index.toString())
                        .setUri(Uri.fromFile(file))
                        .setMediaMetadata(MediaMetadata.Builder()
                            .setTitle(chapter.title)
                            .setArtist(current.author)
                            .setAlbumTitle(current.title)
                            .build())
                        .build()
                    val ranDry = player.mediaItemCount > 0 && player.playbackState == Player.STATE_ENDED
                    next++
                    player.addMediaItem(item)
                    if (player.playbackState == Player.STATE_IDLE && next >= minOf(cursor + 2, timeline.size)) {
                        player.seekTo(0, offsetMs)
                        player.prepare()
                    }
                    if (ranDry) player.seekToDefaultPosition(player.mediaItemCount - 1)
                    publish()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                android.util.Log.e("Folio", "Narration failed", failure)
                error = "Could not generate narration. Tap play to retry."
                player.pause()
                publish()
            } catch (failure: LinkageError) {
                android.util.Log.e("Folio", "Narrator unavailable", failure)
                error = "This device could not load the offline narrator."
                player.pause()
                publish()
            }
        }
    }

    private fun isFinished(): Boolean = completed ||
        (book?.timeline?.size == next && player.playbackState == Player.STATE_ENDED &&
            currentIndex() == next - 1)

    private fun save() {
        val current = book ?: return
        val position = current.timeline.position(currentIndex()).copy(offsetMs = currentOffset(),
            finished = isFinished())
        val entry = current.id to position
        if (entry == persisted) return
        storage.save(current, position)
        persisted = entry
    }

    private fun publish() {
        val finished = isFinished()
        val index = currentIndex()
        val position = book?.timeline?.position(index) ?: BookPosition()
        ListeningRoom.playback.value = Playback(
            chapter = position.chapter,
            passage = position.passage,
            playing = player.isPlaying,
            playRequested = player.playWhenReady && !finished,
            waiting = book != null && player.playWhenReady && !player.isPlaying && !finished && error == null &&
                (player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_BUFFERING ||
                    player.playbackState == Player.STATE_ENDED),
            finished = finished,
            canSkipBack = index > 0,
            canSkipForward = book?.let { index < it.timeline.size - 1 } ?: false,
            speed = player.playbackParameters.speed,
            error = error,
        )
    }

    override fun onDestroy() {
        save()
        cuttingOver = true
        val previous = generation
        val oldDir = directory
        scope.cancel()
        CoroutineScope(Dispatchers.IO).launch { previous?.join(); oldDir?.deleteRecursively() }
        session.release()
        player.release()
        ListeningRoom.playback.value = ListeningRoom.playback.value.copy(
            playing = false, playRequested = false, waiting = false,
        )
        super.onDestroy()
    }
}
