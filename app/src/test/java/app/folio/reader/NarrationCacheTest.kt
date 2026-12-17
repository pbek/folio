package app.folio.reader

import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NarrationCacheTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun `a fresh cache instance reuses audio including its pause duration`() {
        val folder = temporary.newFolder()
        val passage = Passage("Hello", 250)
        val rendered = NarrationCache(folder).getOrRender(passage) { render(it, passage.pauseMs) }
        val reused = NarrationCache(folder).find(passage)

        assertEquals(350L, reused?.durationMs)
        assertEquals(rendered, reused)
        val longerPause = passage.copy(pauseMs = 500)
        val differentPause = NarrationCache(folder).getOrRender(longerPause) { render(it, longerPause.pauseMs) }
        assertEquals(600L, differentPause.durationMs)
    }

    @Test fun `earlier passages remain reusable after more than 32 MiB of audio`() {
        val folder = temporary.newFolder()
        val cache = NarrationCache(folder)
        val earlier = Passage("Earlier chapter", 0)
        val audio = cache.getOrRender(earlier, ::render)
        val samples = FloatArray(512 * 1024)
        repeat(33) { index ->
            cache.getOrRender(Passage("Later passage $index", 0)) {
                writeWav(it, samples, rate = 24_000, pauseMs = 0)
            }
        }

        assertEquals(audio, NarrationCache(folder).find(earlier))
    }

    @Test fun `a failed write or truncated cached file can be rendered again`() {
        val folder = temporary.newFolder()
        val cache = NarrationCache(folder)
        val passage = Passage("Hello", 0)
        assertThrows(IOException::class.java) {
            cache.getOrRender(passage) {
                it.writeText("partial audio")
                assertNull(cache.find(passage))
                throw IOException("Write interrupted")
            }
        }
        assertEquals(0, folder.listFiles().orEmpty().size)
        val audio = cache.getOrRender(passage, ::render)
        audio.file.writeText("truncated audio")
        assertEquals(audio, cache.getOrRender(passage, ::render))
        assertEquals(244L, audio.file.length())
    }

    @Test fun `voice changes keep the original Heart cache and isolate other narrators`() {
        val folder = temporary.newFolder()
        val passage = Passage("Hello", 0)
        val heart = NarrationCache(folder).getOrRender(passage, ::render)
        assertEquals("8bc1fcc1ff2280320fa5a8e99c066564bdf109566bc5757608c080a373eb353a.wav",
            heart.file.name)
        val bella = NarrationCache(folder, checkNotNull(narrationVoice("kokoro:bella")))
        assertNull(bella.find(passage))
        bella.getOrRender(passage, ::render)
        assertEquals(heart, NarrationCache(folder, heartVoice).find(passage))
        val english = NarrationCache(folder, checkNotNull(narrationVoice("supertonic:en:F1")))
        val german = NarrationCache(folder, checkNotNull(narrationVoice("supertonic:de:F1")))
        english.getOrRender(passage, ::render)
        assertNull(german.find(passage))
    }

    private fun render(file: File, pauseMs: Int = 0) = writeWav(file, FloatArray(100), rate = 1_000, pauseMs = pauseMs)
}
