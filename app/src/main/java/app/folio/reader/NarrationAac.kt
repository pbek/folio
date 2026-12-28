package app.folio.reader

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.SystemClock
import java.io.File
import java.io.IOException
import java.nio.ByteOrder

private const val AAC_BIT_RATE = 48_000
private const val CODEC_POLL_US = 1_000L
private const val CODEC_STALL_MS = 5_000L
private const val POWER_CHECK_MS = 250L

internal class AacEncodingInterrupted : IOException()

internal fun writeAac(file: File, samples: FloatArray, rate: Int, pauseMs: Int, canEncode: () -> Boolean) {
    if (!canEncode()) throw AacEncodingInterrupted()
    val sampleCount = samples.size + rate * pauseMs / 1_000
    require(sampleCount > 0)
    val mime = MediaFormat.MIMETYPE_AUDIO_AAC
    val format = MediaFormat.createAudioFormat(mime, rate, 1).apply {
        setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        setInteger(MediaFormat.KEY_BIT_RATE, AAC_BIT_RATE)
    }
    val encoder = MediaCodec.createEncoderByType(mime)
    try {
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        encoder.start()
        val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            encodePassage(encoder, muxer, samples, sampleCount, rate, canEncode)
            if (!canEncode()) throw AacEncodingInterrupted()
            muxer.stop()
        } finally {
            muxer.release()
        }
    } finally {
        encoder.release()
    }
}

private fun encodePassage(
    encoder: MediaCodec,
    muxer: MediaMuxer,
    samples: FloatArray,
    sampleCount: Int,
    rate: Int,
    canEncode: () -> Boolean,
) {
    val info = MediaCodec.BufferInfo()
    var position = 0
    var track = -1
    var lastProgress = SystemClock.elapsedRealtime()
    var lastPowerCheck = lastProgress
    while (true) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastProgress >= CODEC_STALL_MS) break
        if (now - lastPowerCheck >= POWER_CHECK_MS) {
            if (!canEncode()) throw AacEncodingInterrupted()
            lastPowerCheck = now
        }
        if (position < sampleCount) {
            val index = encoder.dequeueInputBuffer(0)
            if (index >= 0) {
                val input = checkNotNull(encoder.getInputBuffer(index)).order(ByteOrder.LITTLE_ENDIAN)
                val count = minOf(input.remaining() / Short.SIZE_BYTES, sampleCount - position)
                check(count > 0) { "The AAC encoder returned an empty input buffer." }
                for (i in position until position + count) {
                    input.putShort(if (i < samples.size) samples[i].toPcm16() else 0)
                }
                val timeUs = position * 1_000_000L / rate
                position += count
                val flags = if (position == sampleCount) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0
                encoder.queueInputBuffer(index, 0, count * Short.SIZE_BYTES, timeUs, flags)
                lastProgress = SystemClock.elapsedRealtime()
            }
        }
        when (val index = encoder.dequeueOutputBuffer(info, CODEC_POLL_US)) {
            MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                track = muxer.addTrack(encoder.outputFormat)
                muxer.start()
                lastProgress = SystemClock.elapsedRealtime()
            }
            in 0..Int.MAX_VALUE -> {
                try {
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        muxer.writeSampleData(track, checkNotNull(encoder.getOutputBuffer(index)), info)
                    }
                } finally {
                    encoder.releaseOutputBuffer(index, false)
                }
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                lastProgress = SystemClock.elapsedRealtime()
            }
        }
    }
    throw IOException("The AAC encoder stopped responding.")
}
