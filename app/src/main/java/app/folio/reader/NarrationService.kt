package app.folio.reader

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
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
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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
    val waiting: Boolean = false,
    val finished: Boolean = false,
    val speed: Float = 1f,
    val error: String? = null,
)

internal object ListeningRoom {
    val book = MutableStateFlow<Book?>(null)
    val playback = MutableStateFlow(Playback())

    fun send(context: Context, action: String, chapter: Int = 0) {
        context.startService(Intent(context, NarrationService::class.java).setAction(action)
            .putExtra("chapter", chapter))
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
    private var book: Book? = null
    private var chapterIndex = 0
    private var next = 0
    private var generation: Job? = null
    private var directory: File? = null
    private var error: String? = null
    private var cuttingOver = false
    private val chapter get() = book?.chapters?.getOrNull(chapterIndex)

    override fun onCreate() {
        super.onCreate()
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
                    publish()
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
        session = MediaSession.Builder(this, player).setSessionActivity(openApp).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession = session

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            "open" -> reset()
            "chapter" -> startChapter(intent.getIntExtra("chapter", 0))
            "toggle" -> when {
                player.playWhenReady && !isFinished() -> player.pause()
                chapter == null || isFinished() || error != null -> startChapter(
                    if (book?.id == ListeningRoom.book.value?.id) chapterIndex else 0,
                )
                else -> player.play()
            }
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

    private fun reset() {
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
        book = null
        chapterIndex = 0
        next = 0
        error = null
        cuttingOver = false
        publish()
    }

    private fun startChapter(index: Int) {
        val current = ListeningRoom.book.value ?: return
        if (index !in current.chapters.indices) return
        reset()
        book = current
        chapterIndex = index
        directory = File(cacheDir, "narration/${UUID.randomUUID()}").apply { mkdirs() }
        player.play()
        publish()
        fillQueue()
    }

    private fun fillQueue() {
        val chapter = chapter ?: return
        val folder = directory ?: return
        if (generation?.isActive == true || error != null || !player.playWhenReady ||
            next >= min(chapter.passages.size, player.currentMediaItemIndex + 3)
        ) return
        generation = scope.launch {
            try {
                while (isActive && player.playWhenReady &&
                    next < min(chapter.passages.size, player.currentMediaItemIndex + 3)
                ) {
                    val file = File(folder, "$next.wav")
                    Narrator.render(applicationContext, chapter.passages[next], file)
                    val item = MediaItem.Builder()
                        .setMediaId(next.toString())
                        .setUri(Uri.fromFile(file))
                        .setMediaMetadata(MediaMetadata.Builder()
                            .setTitle(chapter.title)
                            .setArtist(book?.title)
                            .build())
                        .build()
                    val ranDry = player.mediaItemCount > 0 && player.playbackState == Player.STATE_ENDED
                    next++
                    player.addMediaItem(item)
                    // Don't race a short chapter heading against synthesis of the first paragraph.
                    if (player.playbackState == Player.STATE_IDLE && next >= min(2, chapter.passages.size)) {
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

    private fun isFinished(): Boolean = chapter?.let {
        next == it.passages.size && player.playbackState == Player.STATE_ENDED
    } ?: false

    private fun publish() {
        val finished = isFinished()
        ListeningRoom.playback.value = Playback(
            chapter = chapterIndex,
            passage = player.currentMediaItem?.mediaId?.toIntOrNull() ?: 0,
            playing = player.isPlaying,
            waiting = book != null && player.playWhenReady && !player.isPlaying && !finished && error == null &&
                (player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_BUFFERING ||
                    player.playbackState == Player.STATE_ENDED),
            finished = finished,
            speed = player.playbackParameters.speed,
            error = error,
        )
    }

    override fun onDestroy() {
        cuttingOver = true
        val previous = generation
        val oldDir = directory
        scope.cancel()
        CoroutineScope(Dispatchers.IO).launch { previous?.join(); oldDir?.deleteRecursively() }
        session.release()
        player.release()
        ListeningRoom.playback.value = Playback()
        super.onDestroy()
    }
}
