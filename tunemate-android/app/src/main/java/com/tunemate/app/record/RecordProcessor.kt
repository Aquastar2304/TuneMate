package com.tunemate.app.record

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream

/** A processing failure the screen explains. code: short | too-big | silent | decode | encode | failed */
class ProcessException(val code: String, message: String) : Exception(message)

/**
 * From what the microphone captured to the two versions the listener compares (web
 * record/process.js): read the PCM, keep the original (AAC), clean a copy (Dsp), encode it.
 * Only one full copy of the audio is alive at a time: the original is encoded first, then the same
 * samples are cleaned in place.
 */
object RecordProcessor {

    /** Progress stages, in order (the step list on screen). */
    val STEPS = listOf(
        "Reducing background noise", "Balancing the tone", "Trimming silence",
        "Evening out the loudness", "Finishing",
    )

    /**
     * Processes the raw draft in [drafts]. Blocking and CPU heavy: call on Dispatchers.Default.
     * [checkCancelled] is called often and may throw CancellationException.
     * Returns the processed meta (already saved; raw.pcm is deleted).
     */
    fun process(
        drafts: RecordDrafts,
        meta: DraftMeta,
        maxFileBytes: Long,
        onProgress: (stage: String, progress: Double) -> Unit,
        checkCancelled: () -> Unit,
    ): DraftMeta {
        val sr = meta.sampleRate
        onProgress("Preparing", 0.02)
        // Held only through this array, so Dsp.clean can swap in the trimmed copy and free the rest.
        val audio = arrayOf(readPcm(drafts.rawFile))
        val samples = audio[0]
        if (samples.size < sr) throw ProcessException("short", "Record at least a second of music.")
        checkCancelled()
        val durationMs = samples.size * 1000L / sr
        val originalPeaks = Dsp.peaks(arrayOf(samples))

        // The original, as recorded.
        onProgress("Keeping the original", 0.06)
        val originalBytes = try {
            AacEncoder.encode(
                samples, sr, drafts.originalFile,
                onProgress = { p -> onProgress("Keeping the original", 0.06 + 0.1 * p) },
                checkCancelled = checkCancelled,
            )
        } catch (e: java.io.IOException) {
            throw ProcessException("encode", "This recording couldn't be saved on this phone. Try recording again.")
        }
        if (originalBytes > maxFileBytes) {
            drafts.originalFile.delete()
            throw ProcessException("too-big", "This recording is too large to save. Try a shorter one.")
        }

        // The cleaned copy (works on the samples in place).
        var report: CleanReport? = null
        var cleanedPeaks: List<Double> = emptyList()
        var cleanedBytes = 0L
        var cleanedDurationMs = 0L
        var hasCleaned = false
        try {
            val result = Dsp.clean(audio, sr) { stage, p ->
                checkCancelled()
                onProgress(if (stage == "Done") "Finishing" else stage, 0.18 + 0.67 * p)
            }
            val out = result.channels[0]
            report = result.report.copy(originalDurationMs = durationMs)
            cleanedPeaks = Dsp.peaks(result.channels)
            cleanedDurationMs = result.report.durationMs
            onProgress("Finishing", 0.86)
            val bytes = try {
                AacEncoder.encode(
                    out, sr, drafts.cleanedFile,
                    onProgress = { p -> onProgress("Finishing", 0.86 + 0.13 * p) },
                    checkCancelled = checkCancelled,
                )
            } catch (e: java.io.IOException) {
                -1L
            }
            if (bytes in 1..maxFileBytes) {
                cleanedBytes = bytes
                hasCleaned = true
            } else {
                drafts.cleanedFile.delete()
            }
        } catch (e: SilentRecordingException) {
            throw ProcessException("silent", e.message ?: "We couldn't hear anything in this recording")
        } catch (e: OutOfMemoryError) {
            // A very long take on a small phone: keep the original only.
            drafts.cleanedFile.delete()
        }
        onProgress("Ready", 1.0)

        val processed = meta.copy(
            stage = RecordDrafts.STAGE_PROCESSED,
            durationMs = durationMs,
            title = meta.title ?: RecordDrafts.defaultTitle(meta.recordedAt),
            preferred = if (hasCleaned) RecordDrafts.VERSION_CLEANED else RecordDrafts.VERSION_ORIGINAL,
            hasCleaned = hasCleaned,
            cleanedDurationMs = if (hasCleaned) cleanedDurationMs else 0,
            originalBytes = originalBytes,
            cleanedBytes = cleanedBytes,
            report = report,
            peaksOriginal = originalPeaks,
            peaksCleaned = if (hasCleaned) cleanedPeaks else emptyList(),
        )
        drafts.save(processed)
        drafts.rawFile.delete()
        return processed
    }

    /** 16-bit little-endian mono PCM → floats in [-1, 1). */
    fun readPcm(file: File): FloatArray {
        val count = (file.length() / 2).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val out = FloatArray(count)
        if (count == 0) return out
        DataInputStream(BufferedInputStream(FileInputStream(file), 64 * 1024)).use { input ->
            val bytes = ByteArray(64 * 1024)
            var i = 0
            while (i < count) {
                val want = minOf(bytes.size, (count - i) * 2)
                val read = try {
                    input.read(bytes, 0, want)
                } catch (_: EOFException) {
                    -1
                }
                if (read <= 0) break
                var b = 0
                while (b + 1 < read && i < count) {
                    val lo = bytes[b].toInt() and 0xFF
                    val hi = bytes[b + 1].toInt()
                    out[i] = ((hi shl 8) or lo).toShort() / 32768f
                    i += 1
                    b += 2
                }
                // An odd byte count leaves half a sample: read it with the next chunk.
                if (read % 2 == 1) {
                    val lo = bytes[read - 1].toInt() and 0xFF
                    val next = input.read()
                    if (next < 0) break
                    out[i] = ((next shl 8) or lo).toShort() / 32768f
                    i += 1
                }
            }
            return if (i == count) out else out.copyOf(i)
        }
    }
}
