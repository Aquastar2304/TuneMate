package com.tunemate.app.playback

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class QueueStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun item(id: Long) = NowPlaying(mediaId = id.toString(), trackId = id, title = "T$id")

    @Test fun saveLoadDeletePerOwner() = runTest {
        val store = QueueStore(tmp.root)
        store.save(1, SavedQueue(listOf(item(1), item(2)), index = 1, positionMs = 42_000, repeat = RepeatMode.All))
        val loaded = store.load(1)!!
        assertEquals(2, loaded.items.size)
        assertEquals(1, loaded.index)
        assertEquals(42_000L, loaded.positionMs)
        assertEquals(RepeatMode.All, loaded.repeat)
        assertNull(store.load(2))
        store.delete(1)
        assertNull(store.load(1))
    }

    @Test fun emptyQueueRemovesTheFile() = runTest {
        val store = QueueStore(tmp.root)
        store.save(1, SavedQueue(listOf(item(1))))
        store.save(1, SavedQueue(emptyList()))
        assertNull(store.load(1))
    }

    private fun rec(id: Long) = NowPlaying(mediaId = "rec:$id", trackId = -id, kind = NowPlaying.KIND_RECORDING, audioUrl = "https://x/rec?t=signed")

    @Test fun recordingsAreNeverRestored() = runTest {
        // Their signed links expire after 12 hours (review-correctness #5).
        val store = QueueStore(tmp.root)
        store.save(1, SavedQueue(listOf(rec(9), rec(8))))
        assertNull(store.load(1))
    }

    @Test fun withoutRecordingsKeepsTheCurrentSong() {
        val q = SavedQueue(listOf(rec(1), item(2), rec(3), item(4)), index = 3, positionMs = 5_000)
        val out = q.withoutRecordings()
        assertEquals(listOf(2L, 4L), out.items.map { it.trackId })
        assertEquals(1, out.index)
        assertEquals(5_000L, out.positionMs)
    }

    @Test fun withoutRecordingsMovesToTheNextSongWhenTheCurrentWasARecording() {
        val q = SavedQueue(listOf(item(1), rec(2), item(3)), index = 1, positionMs = 9_000)
        val out = q.withoutRecordings()
        assertEquals(listOf(1L, 3L), out.items.map { it.trackId })
        assertEquals(1, out.index)
        assertEquals(0L, out.positionMs)
        val last = SavedQueue(listOf(item(1), rec(2)), index = 1).withoutRecordings()
        assertEquals(0, last.index)
    }

    @Test fun laterWritesWin() = runTest {
        val store = QueueStore(tmp.root)
        (1..20).forEach { n -> store.save(1, SavedQueue(listOf(item(n.toLong())))) }
        assertEquals(20L, store.load(1)!!.items.single().trackId)
    }
}
