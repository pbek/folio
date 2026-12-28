package app.folio.reader

import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.BatteryManager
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
    @Test fun respectsBatteryEncodingSettingAndReusesBothFormats() = runBlocking {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(target.packageName.endsWith(".screenshots"))
        val context = object : ContextWrapper(target) {
            var plugged = BatteryManager.BATTERY_PLUGGED_WIRELESS

            override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter): Intent? {
                if (receiver != null || !filter.hasAction(Intent.ACTION_BATTERY_CHANGED)) {
                    return super.registerReceiver(receiver, filter)
                }
                return Intent(Intent.ACTION_BATTERY_CHANGED)
                    .putExtra(BatteryManager.EXTRA_PLUGGED, plugged)
                    .putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_NOT_CHARGING)
                    .putExtra(BatteryManager.EXTRA_LEVEL, 80)
            }
        }
        val bookId = UUID.randomUUID().toString()
        val previous = NarrationEncoding.preferred(context)
        val previouslyAllowedOnBattery = NarrationEncoding.allowAacOnBattery(context)
        try {
            val first = Passage("The lantern was still burning.", 250)
            NarrationEncoding.save(context, NarrationEncoding.AAC)
            NarrationEncoding.saveAllowAacOnBattery(context, false)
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

            context.plugged = 0
            assertEquals(compressed, Narrator.prepare(context, bookId, first, heartVoice))
            val second = Passage("Nobody was in the room.", 0)
            val wav = Narrator.prepare(context, bookId, second, heartVoice)
            assertEquals("wav", wav.file.extension)
            context.plugged = BatteryManager.BATTERY_PLUGGED_AC
            assertEquals(wav, Narrator.prepare(context, bookId, second, heartVoice))

            context.plugged = 0
            NarrationEncoding.saveAllowAacOnBattery(context, true)
            val third = Passage("The room was dark.", 0)
            assertEquals("m4a", Narrator.prepare(context, bookId, third, heartVoice).file.extension)

            NarrationEncoding.save(context, NarrationEncoding.WAV)
            val fourth = Passage("She opened the curtains.", 0)
            assertEquals("wav", Narrator.prepare(context, bookId, fourth, heartVoice).file.extension)
        } finally {
            NarrationEncoding.save(context, previous)
            NarrationEncoding.saveAllowAacOnBattery(context, previouslyAllowedOnBattery)
            Narrator.clear(context, bookId)
        }
    }
}
