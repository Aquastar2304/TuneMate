package com.tunemate.app.record

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.OffsetDateTime

/** The on-device draft slot (F-093) and the PCM reader used to process it. */
class RecordDraftsTest {

    private fun tempDir(): File = Files.createTempDirectory("drafts").toFile().also { it.deleteOnExit() }

    @Test
    fun aDraftIsKeptPerAccountUntilCleared() {
        val files = tempDir()
        val mine = RecordDrafts(files, 7)
        val other = RecordDrafts(files, 8)
        val meta = mine.begin(OffsetDateTime.parse("2026-12-06T10:15:30+05:30"), 48_000)
        assertEquals(RecordDrafts.STAGE_RECORDING, meta.stage)
        assertEquals("2026-12-06T10:15:30+05:30", mine.load()?.recordedAt)
        // Another account never sees it.
        assertNull(other.load())

        val processed = meta.copy(
            stage = RecordDrafts.STAGE_PROCESSED, durationMs = 61_000, hasCleaned = true, cleanedDurationMs = 58_500,
            report = CleanReport(trimmedStartS = 1.25), peaksOriginal = listOf(0.1, 1.0), peaksCleaned = listOf(0.5, 1.0),
        )
        mine.save(processed)
        val back = mine.load()!!
        assertTrue(back.isProcessed)
        assertEquals(1.25, back.trimSeconds, 0.0)
        assertEquals(58_500, back.durationOf(RecordDrafts.VERSION_CLEANED))
        assertEquals(61_000, back.durationOf(RecordDrafts.VERSION_ORIGINAL))
        assertEquals(listOf(0.5, 1.0), back.peaks(RecordDrafts.VERSION_CLEANED))

        mine.clear()
        assertNull(mine.load())
        assertFalse(mine.dir.exists())
    }

    @Test
    fun aNewRecordingReplacesTheOldDraft() {
        val drafts = RecordDrafts(tempDir(), 1)
        drafts.begin(OffsetDateTime.parse("2026-12-01T09:00:00Z"), 48_000)
        drafts.rawFile.writeBytes(ByteArray(96_000))
        assertEquals(1000, drafts.rawDurationMs(drafts.load()!!))
        drafts.begin(OffsetDateTime.parse("2026-12-02T09:00:00Z"), 48_000)
        assertFalse(drafts.rawFile.exists())
        assertEquals("2026-12-02T09:00Z", drafts.load()?.recordedAt)
    }

    @Test
    fun anUnreadableMetaFileMeansNoDraft() {
        val drafts = RecordDrafts(tempDir(), 3)
        drafts.dir.mkdirs()
        File(drafts.dir, "meta.json").writeText("{not json")
        assertNull(drafts.load())
    }

    @Test
    fun readsLittleEndian16BitPcm() {
        val f = File(tempDir(), "raw.pcm")
        val values = shortArrayOf(0, 16384, -16384, Short.MAX_VALUE, Short.MIN_VALUE)
        val bytes = ByteArray(values.size * 2)
        values.forEachIndexed { i, v ->
            bytes[2 * i] = (v.toInt() and 0xFF).toByte()
            bytes[2 * i + 1] = ((v.toInt() shr 8) and 0xFF).toByte()
        }
        f.writeBytes(bytes)
        val out = RecordProcessor.readPcm(f)
        assertEquals(values.size, out.size)
        assertEquals(0f, out[0], 0f)
        assertEquals(0.5f, out[1], 1e-6f)
        assertEquals(-0.5f, out[2], 1e-6f)
        assertEquals(32767f / 32768f, out[3], 1e-6f)
        assertEquals(-1f, out[4], 0f)
    }

    @Test
    fun defaultTitleNamesTheDayAndTime() {
        val title = RecordDrafts.defaultTitle("2026-12-06T16:45:00Z")
        assertTrue(title, title.startsWith("Recording · "))
    }
}
