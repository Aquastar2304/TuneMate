package com.tunemate.app.record

import com.tunemate.app.core.net.TuneJson
import kotlinx.serialization.Serializable
import java.io.File
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The one unsaved recording kept on this device until Save or Delete (web: IndexedDB
 * `tunemate-record/drafts/current`). Files live under filesDir/recordings/<userId>/draft/, so each
 * account has its own slot and another account's draft is never shown:
 *
 *  - meta.json      [DraftMeta] (written atomically)
 *  - raw.pcm        16-bit little-endian mono PCM at [DraftMeta.sampleRate], streamed while
 *                   recording, so killing the app mid-recording keeps what was captured
 *  - original.m4a   the recording as captured (AAC-LC)
 *  - cleaned.m4a    the cleaned copy (absent when it did not fit or could not be made)
 */
class RecordDrafts(filesDir: File, userId: Long) {

    val dir: File = File(File(File(filesDir, "recordings"), userId.toString()), "draft")
    val rawFile: File get() = File(dir, "raw.pcm")
    val originalFile: File get() = File(dir, "original.m4a")
    val cleanedFile: File get() = File(dir, "cleaned.m4a")
    private val metaFile: File get() = File(dir, "meta.json")

    fun file(version: String): File = if (version == VERSION_CLEANED) cleanedFile else originalFile

    /** The current draft, or null. A missing or unreadable meta file means no draft. */
    fun load(): DraftMeta? {
        val f = metaFile
        if (!f.exists()) return null
        return try {
            TuneJson.decodeFromString(DraftMeta.serializer(), f.readText())
        } catch (_: Exception) {
            null
        }
    }

    fun save(meta: DraftMeta) {
        dir.mkdirs()
        val tmp = File(dir, "meta.json.part")
        tmp.writeText(TuneJson.encodeToString(DraftMeta.serializer(), meta))
        if (!tmp.renameTo(metaFile)) {
            tmp.copyTo(metaFile, overwrite = true)
            tmp.delete()
        }
    }

    /** Starts a fresh slot for a new recording (the previous draft, if any, is replaced). */
    fun begin(recordedAt: OffsetDateTime, sampleRate: Int): DraftMeta {
        clear()
        dir.mkdirs()
        val meta = DraftMeta(
            id = recordedAt.toString(),
            recordedAt = recordedAt.toString(),
            stage = STAGE_RECORDING,
            sampleRate = sampleRate,
        )
        save(meta)
        return meta
    }

    /** Captured duration from the PCM file's size. */
    fun rawDurationMs(meta: DraftMeta): Long {
        val samples = rawFile.length() / 2
        return samples * 1000L / meta.sampleRate.coerceAtLeast(1)
    }

    fun clear() {
        dir.listFiles()?.forEach { it.delete() }
        dir.delete()
    }

    companion object {
        const val STAGE_RECORDING = "recording"
        const val STAGE_RAW = "raw"
        const val STAGE_PROCESSED = "processed"
        const val VERSION_ORIGINAL = "original"
        const val VERSION_CLEANED = "cleaned"

        private val TITLE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM, h:mm a", Locale.getDefault())

        /** "Recording · 6 Dec, 4:45 pm" (same as the web's defaultTitle). */
        fun defaultTitle(recordedAt: String): String {
            val at = runCatching { OffsetDateTime.parse(recordedAt) }.getOrNull() ?: OffsetDateTime.now()
            return "Recording · " + TITLE_FORMAT.format(at.atZoneSameInstant(java.time.ZoneId.systemDefault()))
        }
    }
}

/** A draft's description. Processed fields are filled once cleaning finished. */
@Serializable
data class DraftMeta(
    val id: String,
    /** ISO-8601 with offset (sent as recorded_at). */
    val recordedAt: String,
    val stage: String,
    val sampleRate: Int = 48_000,
    val durationMs: Long = 0,
    val title: String? = null,
    val preferred: String = RecordDrafts.VERSION_CLEANED,
    val hasCleaned: Boolean = false,
    val cleanedDurationMs: Long = 0,
    val originalBytes: Long = 0,
    val cleanedBytes: Long = 0,
    val report: CleanReport? = null,
    val peaksOriginal: List<Double> = emptyList(),
    val peaksCleaned: List<Double> = emptyList(),
) {
    val isProcessed: Boolean get() = stage == RecordDrafts.STAGE_PROCESSED

    fun has(version: String): Boolean =
        if (version == RecordDrafts.VERSION_CLEANED) hasCleaned else isProcessed

    fun peaks(version: String): List<Double> =
        if (version == RecordDrafts.VERSION_CLEANED && hasCleaned) peaksCleaned else peaksOriginal

    fun durationOf(version: String): Long =
        if (version == RecordDrafts.VERSION_CLEANED && hasCleaned) cleanedDurationMs else durationMs

    fun bytesOf(version: String): Long =
        if (version == RecordDrafts.VERSION_CLEANED) cleanedBytes else originalBytes

    /** Where the cleaned copy starts in the original (seconds), for switching at the same moment. */
    val trimSeconds: Double get() = report?.trimmedStartS ?: 0.0
}
