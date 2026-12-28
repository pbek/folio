package app.folio.reader

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

internal data class NarrationAudio(val file: File, val durationMs: Long)

internal data class CachedNarrationAhead(
    val passageIndex: Int,
    val voice: NarrationVoice,
    val durationMs: Long,
    val firstPassageMs: Long,
) {
    fun remainingMs(offsetMs: Long): Long = durationMs - offsetMs.coerceIn(0, firstPassageMs)
}

internal data class NarrationCacheActivity(val bookId: String, val voice: NarrationVoice)

internal enum class NarrationEncoding(val extension: String) {
    WAV("wav"),
    AAC("m4a");

    companion object {
        fun preferred(context: Context): NarrationEncoding =
            if (preferences(context).getBoolean("compressAudio", false)) AAC else WAV

        fun save(context: Context, encoding: NarrationEncoding) {
            preferences(context).edit().putBoolean("compressAudio", encoding == AAC).apply()
            Narrator.invalidateCacheReadout()
        }

        fun allowAacOnBattery(context: Context): Boolean =
            preferences(context).getBoolean("allowAacOnBattery", false)

        fun saveAllowAacOnBattery(context: Context, allowed: Boolean) {
            preferences(context).edit().putBoolean("allowAacOnBattery", allowed).apply()
        }

        private fun preferences(context: Context) =
            context.getSharedPreferences("narration", Context.MODE_PRIVATE)
    }
}

internal class NarrationCacheFormats(folder: File, voice: NarrationVoice, encoding: NarrationEncoding) {
    val wav = NarrationCache(folder, voice)
    val aac = NarrationCache(folder, voice, NarrationEncoding.AAC)
    private val preferred = if (encoding == NarrationEncoding.AAC) aac else wav
    private val other = if (encoding == NarrationEncoding.AAC) wav else aac

    fun find(passage: Passage): NarrationAudio? = preferred.find(passage) ?: other.find(passage)
}

internal class NarrationCache(
    private val folder: File,
    private val voice: NarrationVoice = heartVoice,
    private val encoding: NarrationEncoding = NarrationEncoding.WAV,
) {
    fun find(passage: Passage): NarrationAudio? = find(fileFor(passage))

    // The narrator serializes writes. Reads can run concurrently because files are published atomically.
    fun getOrRender(passage: Passage, render: (File) -> Unit): NarrationAudio {
        val file = fileFor(passage)
        find(file)?.let { return it }
        folder.mkdirs()
        // A process killed mid-write only leaves this temporary file, never a partial cache hit.
        val pending = File(folder, "pending.tmp")
        try {
            render(pending)
            val durationMs = checkNotNull(duration(pending)) { "The narrator returned invalid audio." }
            check(pending.renameTo(file)) { "Folio could not cache narration audio." }
            return NarrationAudio(file, durationMs)
        } finally {
            pending.delete()
        }
    }

    private fun fileFor(passage: Passage): File {
        // Bump the version when the model, voice, or audio format changes.
        val key = "${voice.cacheKey}:${passage.pauseMs}:${passage.text}"
        val hash = MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).toHexString()
        return File(folder, "$hash.${encoding.extension}")
    }

    private fun find(file: File): NarrationAudio? =
        if (file.isFile) duration(file)?.let { NarrationAudio(file, it) } else null

    private fun duration(file: File): Long? = when (encoding) {
        NarrationEncoding.WAV -> wavDuration(file)
        NarrationEncoding.AAC -> aacDuration(file)
    }

    // Read only the fixed header written by writeWav, rather than loading the samples.
    private fun wavDuration(file: File): Long? = try {
        RandomAccessFile(file, "r").use { input ->
            val header = ByteArray(44)
            input.readFully(header)
            val wav = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            val rate = wav.getInt(24)
            val bytes = wav.getInt(40)
            if (String(header, 0, 4, Charsets.US_ASCII) == "RIFF" &&
                String(header, 8, 8, Charsets.US_ASCII) == "WAVEfmt " &&
                String(header, 36, 4, Charsets.US_ASCII) == "data" &&
                rate > 0 && bytes > 0 && bytes % 2 == 0 && input.length() == header.size + bytes.toLong()
            ) {
                (bytes * 1_000L / (2L * rate)).coerceAtLeast(1)
            } else null
        }
    } catch (_: IOException) {
        null
    }

    private fun aacDuration(file: File): Long? {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.path)
            if (extractor.trackCount != 1) return null
            val format = extractor.getTrackFormat(0)
            if (format.getString(MediaFormat.KEY_MIME) != MediaFormat.MIMETYPE_AUDIO_AAC ||
                !format.containsKey(MediaFormat.KEY_DURATION)
            ) return null
            extractor.selectTrack(0)
            val durationUs = format.getLong(MediaFormat.KEY_DURATION)
            if (durationUs > 0 && extractor.sampleSize > 0) (durationUs / 1_000).coerceAtLeast(1)
            else null
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            null
        } finally {
            extractor.release()
        }
    }
}

internal fun writeWav(file: File, samples: FloatArray, rate: Int, pauseMs: Int) {
    val count = samples.size + rate * pauseMs / 1000
    val pcm = ByteBuffer.allocate(44 + count * 2).order(ByteOrder.LITTLE_ENDIAN)
    pcm.put("RIFF".toByteArray()).putInt(36 + count * 2).put("WAVEfmt ".toByteArray())
    pcm.putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
    pcm.put("data".toByteArray()).putInt(count * 2)
    for (sample in samples) {
        pcm.putShort(sample.toPcm16())
    }
    file.writeBytes(pcm.array())
}

internal fun Float.toPcm16(): Short = (coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()
