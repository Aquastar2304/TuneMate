package com.tunemate.app.record

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.IOException
import java.nio.ByteOrder
import kotlin.math.min

/**
 * Float PCM (mono) → AAC-LC in an MPEG-4 (.m4a) file, with the platform MediaCodec encoder and
 * MediaMuxer. The server accepts it as audio/mp4. Runs on the calling thread (call it from
 * Dispatchers.Default / IO).
 */
object AacEncoder {

    const val MIME_TYPE = "audio/mp4"
    private const val CODEC = MediaFormat.MIMETYPE_AUDIO_AAC
    private const val TIMEOUT_US = 10_000L
    private const val FRAMES_PER_BUFFER = 4096

    /**
     * Encodes samples[0 until length] at [sampleRate] into [dest] (replaced atomically).
     * [onProgress] gets 0..1; [checkCancelled] may throw to stop early. Returns the file size.
     */
    fun encode(
        samples: FloatArray,
        sampleRate: Int,
        dest: File,
        bitrate: Int = 128_000,
        length: Int = samples.size,
        onProgress: (Double) -> Unit = {},
        checkCancelled: () -> Unit = {},
    ): Long {
        val tmp = File(dest.parentFile, dest.name + ".part")
        tmp.delete()
        val format = MediaFormat.createAudioFormat(CODEC, sampleRate, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, FRAMES_PER_BUFFER * 2)
        }
        val codec = try {
            MediaCodec.createEncoderByType(CODEC)
        } catch (e: Exception) {
            throw IOException("This phone has no AAC encoder", e)
        }
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val m = MediaMuxer(tmp.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = m
            var track = -1
            val info = MediaCodec.BufferInfo()
            var fed = 0
            var inputDone = false
            var outputDone = false
            var lastReported = -1
            while (!outputDone) {
                checkCancelled()
                if (!inputDone) {
                    val inIndex = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (inIndex >= 0) {
                        val buffer = codec.getInputBuffer(inIndex) ?: throw IOException("No input buffer")
                        buffer.clear()
                        buffer.order(ByteOrder.LITTLE_ENDIAN)
                        val frames = min(min(buffer.remaining() / 2, FRAMES_PER_BUFFER), length - fed)
                        val ptsUs = fed.toLong() * 1_000_000L / sampleRate
                        if (frames <= 0) {
                            codec.queueInputBuffer(inIndex, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            for (k in 0 until frames) {
                                val v = samples[fed + k].coerceIn(-1f, 1f)
                                val s = if (v < 0) v * 32768f else v * 32767f
                                buffer.putShort(s.toInt().toShort())
                            }
                            codec.queueInputBuffer(inIndex, 0, frames * 2, ptsUs, 0)
                            fed += frames
                            val pct = (fed * 100L / length.coerceAtLeast(1)).toInt()
                            if (pct != lastReported) { lastReported = pct; onProgress(fed.toDouble() / length) }
                        }
                    }
                }
                val outIndex = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                when {
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (muxerStarted) throw IOException("Encoder format changed twice")
                        track = m.addTrack(codec.outputFormat)
                        m.start()
                        muxerStarted = true
                    }
                    outIndex >= 0 -> {
                        val out = codec.getOutputBuffer(outIndex) ?: throw IOException("No output buffer")
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                        if (info.size > 0 && muxerStarted) {
                            out.position(info.offset)
                            out.limit(info.offset + info.size)
                            m.writeSampleData(track, out, info)
                        }
                        codec.releaseOutputBuffer(outIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                    else -> Unit // INFO_TRY_AGAIN_LATER
                }
            }
            if (!muxerStarted) throw IOException("The encoder produced no audio")
            m.stop()
            muxerStarted = false
            m.release()
            muxer = null
            onProgress(1.0)
        } catch (e: Throwable) {
            tmp.delete()
            throw e
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            muxer?.let { m ->
                if (muxerStarted) runCatching { m.stop() }
                runCatching { m.release() }
            }
        }
        if (dest.exists()) dest.delete()
        if (!tmp.renameTo(dest)) {
            tmp.copyTo(dest, overwrite = true)
            tmp.delete()
        }
        return dest.length()
    }
}
