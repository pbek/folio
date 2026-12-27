package app.folio.reader

import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NarrationEncodingTest {
    @Test fun preparesAacAndReusesAudioAfterChangingFormat() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(context.packageName.endsWith(".screenshots"))
        val bookId = UUID.randomUUID().toString()
        val previous = NarrationEncoding.preferred(context)
        try {
            val first = Passage("The lantern was still burning.", 250)
            NarrationEncoding.save(context, NarrationEncoding.AAC)
            val compressed = Narrator.prepare(context, bookId, first, heartVoice)
            assertEquals("m4a", compressed.file.extension)
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(compressed.file.path)
                val track = extractor.getTrackFormat(0)
                assertEquals(MediaFormat.MIMETYPE_AUDIO_AAC, track.getString(MediaFormat.KEY_MIME))
                assertEquals(1, track.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
                assertTrue(compressed.durationMs > first.pauseMs)
            } finally {
                extractor.release()
            }
            withContext(Dispatchers.Main) {
                val player = ExoPlayer.Builder(context).build()
                try {
                    player.volume = 0f
                    player.setMediaItem(MediaItem.fromUri(Uri.fromFile(compressed.file)))
                    player.prepare()
                    player.play()
                    withTimeout(10_000) {
                        while (player.currentPosition < 100) {
                            player.playerError?.let { throw it }
                            delay(25)
                        }
                    }
                } finally {
                    player.release()
                }
            }

            NarrationEncoding.save(context, NarrationEncoding.WAV)
            assertEquals(compressed, Narrator.prepare(context, bookId, first, heartVoice))
            val second = Passage("Nobody was in the room.", 0)
            val wav = Narrator.prepare(context, bookId, second, heartVoice)
            assertEquals("wav", wav.file.extension)
            NarrationEncoding.save(context, NarrationEncoding.AAC)
            assertEquals(wav, Narrator.prepare(context, bookId, second, heartVoice))
        } finally {
            NarrationEncoding.save(context, previous)
            Narrator.clear(context, bookId)
        }
    }
}
