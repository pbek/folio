package app.folio.reader

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NarrationCacheReadoutTest {
    @Test fun reportsContinuousAudioAndUpdatesWhenTheGapIsFilledOrAudioIsCleared() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(context.packageName.endsWith(".screenshots"))
        val passages = listOf(Passage("A quiet morning.", 0), Passage("The door opened.", 0), Passage("She stepped inside.", 0))
        val book = Book("Cache test", "Folio", listOf(Chapter("Chapter", passages)), id = UUID.randomUUID().toString())
        val previous = ListeningRoom.playback.value
        ListeningRoom.playback.value = Playback()
        val readout = MutableStateFlow<CachedNarrationAhead?>(null)
        val observer = launch { Narrator.observeCachedAhead(context, book).collect { readout.value = it } }
        try {
            withTimeout(15_000) {
                readout.first { it?.durationMs == 0L }
                val activity = async(start = CoroutineStart.UNDISPATCHED) {
                    Narrator.cacheActivity.first { it?.bookId == book.id }
                }
                val first = Narrator.prepare(context, book.id, passages[0], heartVoice)
                assertEquals(NarrationCacheActivity(book.id, heartVoice), activity.await())
                assertNull(Narrator.cacheActivity.value)

                val third = Narrator.prepare(context, book.id, passages[2], heartVoice)
                val initial = Narrator.observeCachedAhead(context, book).first()
                assertEquals(first.durationMs, initial.durationMs)
                assertEquals(first.durationMs - 250, initial.remainingMs(250))

                val second = Narrator.prepare(context, book.id, passages[1], heartVoice)
                val total = first.durationMs + second.durationMs + third.durationMs
                readout.first { it?.durationMs == total }
                ListeningRoom.playback.value = Playback(passage = 1)
                readout.first { it?.passageIndex == 1 && it.durationMs == second.durationMs + third.durationMs }

                Narrator.clear(context, book.id)
                assertEquals(0L, readout.first { it?.passageIndex == 1 && it.durationMs == 0L }?.durationMs)
            }
        } finally {
            observer.cancel()
            ListeningRoom.playback.value = previous
            Narrator.clear(context, book.id)
        }
    }
}
