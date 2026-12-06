package com.tunemate.app.offline

import com.tunemate.app.core.net.TrackOut
import com.tunemate.app.playback.NowPlaying
import com.tunemate.app.playback.QueueStore
import com.tunemate.app.playback.RepeatMode
import com.tunemate.app.playback.SavedQueue
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DownloadStoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: MockWebServer

    @Before fun setUp() { server = MockWebServer(); server.start() }
    @After fun tearDown() { server.shutdown() }

    private fun track(id: Long, downloadable: Boolean = true) =
        TrackOut(id = id, title = "T$id", artist = "A", playable = true, downloadable = downloadable, audioUrl = server.url("/audio/$id.mp3").toString())

    private fun audio(bytes: Int) = MockResponse().setHeader("Content-Type", "audio/mpeg").setBody(Buffer().write(ByteArray(bytes) { 7 }))

    @Test fun downloadsSavesIndexAndServesLocalFile() = runTest {
        val store = DownloadStore(tmp.root, OkHttpClient())
        store.setOwner(1)
        server.enqueue(audio(4096))
        val result = store.download(track(10))
        assertTrue(result is DownloadResult.Saved)
        assertTrue(store.isDownloaded(10))
        val file = store.localFile(10)!!
        assertEquals(4096L, file.length())
        assertEquals(File(File(tmp.root, "1"), "10"), file)
        assertTrue(File(File(tmp.root, "1"), "index.json").exists())
        assertFalse(File(File(tmp.root, "1"), "10.part").exists())
        assertTrue(store.progress.value.isEmpty())
    }

    @Test fun twoDownloadsOfTheSameTrackShareOneFetch() = runTest {
        // review-correctness #3: "Download all" and the actions sheet on the same song wrote the
        // same .part file from two streams.
        val store = DownloadStore(tmp.root, OkHttpClient())
        store.setOwner(1)
        server.enqueue(audio(256 * 1024).throttleBody(32 * 1024L, 50, java.util.concurrent.TimeUnit.MILLISECONDS))
        server.enqueue(audio(10)) // must never be fetched
        val a = async(kotlinx.coroutines.Dispatchers.Default) { store.download(track(40)) }
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            kotlinx.coroutines.withTimeout(5_000) { while (!store.isDownloading(40)) kotlinx.coroutines.delay(5) }
        }
        val b = async(kotlinx.coroutines.Dispatchers.Default) { store.download(track(40)) }
        val ra = a.await()
        val rb = b.await()
        assertTrue(ra is DownloadResult.Saved)
        assertTrue(rb is DownloadResult.Saved)
        assertEquals(1, server.requestCount)
        assertEquals(256L * 1024, store.localFile(40)!!.length())
        assertFalse(store.isDownloading(40))
    }

    @Test fun cancelStopsOnlyThatDownloadAndDeletesPart() = runTest {
        val store = DownloadStore(tmp.root, OkHttpClient())
        store.setOwner(1)
        // 512 KB sent 16 KB every 100 ms: slow enough to cancel mid-way.
        server.enqueue(audio(512 * 1024).throttleBody(16 * 1024L, 100, java.util.concurrent.TimeUnit.MILLISECONDS))
        val running = async(kotlinx.coroutines.Dispatchers.Default) { store.download(track(30)) }
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            kotlinx.coroutines.withTimeout(5_000) {
                while (store.progress.value[30L] == null || store.progress.value[30L] == 0f) kotlinx.coroutines.delay(10)
            }
        }
        store.cancel(30)
        val result = running.await()
        assertEquals(DownloadResult.Cancelled, result)
        assertFalse(store.isDownloaded(30))
        assertFalse(File(File(tmp.root, "1"), "30.part").exists())
        assertTrue(store.progress.value.isEmpty())
        // The caller's coroutine was not cancelled: the next download still works.
        server.enqueue(audio(64))
        assertTrue(store.download(track(31)) is DownloadResult.Saved)
    }

    @Test fun cancelWithNothingRunningIsHarmless() = runTest {
        val store = DownloadStore(tmp.root, OkHttpClient())
        store.setOwner(1)
        store.cancel(99)
        assertTrue(store.progress.value.isEmpty())
    }

    @Test fun notDownloadableIsRefusedWithoutNetwork() = runTest {
        val store = DownloadStore(tmp.root, OkHttpClient())
        store.setOwner(1)
        val result = store.download(track(11, downloadable = false))
        assertTrue(result is DownloadResult.NotAllowed)
        assertEquals(0, server.requestCount)
    }

    @Test fun signedOutCannotDownload() = runTest {
        val store = DownloadStore(tmp.root, OkHttpClient())
        store.setOwner(null)
        assertEquals(DownloadResult.NoAccount, store.download(track(1)))
    }

    @Test fun nonAudioContentTypeFails() = runTest {
        val store = DownloadStore(tmp.root, OkHttpClient())
        store.setOwner(1)
        server.enqueue(MockResponse().setHeader("Content-Type", "text/html").setBody("<html>"))
        assertTrue(store.download(track(12)) is DownloadResult.Failed)
        assertFalse(store.isDownloaded(12))
    }

    @Test fun ownersAreIsolatedAndIndexSurvivesReload() = runTest {
        val store = DownloadStore(tmp.root, OkHttpClient())
        store.setOwner(1)
        server.enqueue(audio(100))
        store.download(track(20))
        store.setOwner(2)
        assertNull(store.localFile(20))
        assertTrue(store.items.value.isEmpty())
        val fresh = DownloadStore(tmp.root, OkHttpClient())
        fresh.setOwner(1)
        assertNotNull(fresh.localFile(20))
        assertEquals(listOf(20L), fresh.items.value.map { it.track.id })
    }

    @Test fun coverIsSavedWithTheSongAndRemovedWithIt() = runTest {
        val store = DownloadStore(tmp.root, OkHttpClient())
        store.setOwner(1)
        server.enqueue(audio(100))
        server.enqueue(MockResponse().setHeader("Content-Type", "image/jpeg").setBody(Buffer().write(ByteArray(300) { 3 })))
        val withCover = track(30).copy(coverUrl = server.url("/covers/30.jpg").toString())
        assertTrue(store.download(withCover) is DownloadResult.Saved)
        val cover = store.localCover(30)!!
        assertEquals(File(File(tmp.root, "1"), "30.jpg"), cover)
        assertEquals(300L, cover.length())
        // The cover is in the index, so it survives a restart.
        val fresh = DownloadStore(tmp.root, OkHttpClient())
        fresh.setOwner(1)
        assertEquals(cover, fresh.localCover(30))
        store.remove(30)
        assertFalse(cover.exists())
        assertNull(store.localCover(30))
    }

    @Test fun aFailingCoverNeverBlocksTheSong() = runTest {
        val store = DownloadStore(tmp.root, OkHttpClient())
        store.setOwner(1)
        server.enqueue(audio(100))
        server.enqueue(MockResponse().setResponseCode(404))
        val withCover = track(31).copy(coverUrl = server.url("/covers/31.jpg").toString())
        assertTrue(store.download(withCover) is DownloadResult.Saved)
        assertTrue(store.isDownloaded(31))
        assertNull(store.localCover(31))
    }

    @Test fun removeAndRemoveAll() = runTest {
        val store = DownloadStore(tmp.root, OkHttpClient())
        store.setOwner(1)
        server.enqueue(audio(10)); store.download(track(1))
        server.enqueue(audio(10)); store.download(track(2))
        assertEquals(20L, store.totalBytes())
        store.remove(1)
        assertFalse(store.isDownloaded(1))
        assertTrue(store.isDownloaded(2))
        store.removeAll()
        assertTrue(store.items.value.isEmpty())
        assertFalse(File(File(tmp.root, "1"), "2").exists())
    }

    @Test fun queueStoreRoundTripPerOwner() = runTest {
        val qs = QueueStore(tmp.root)
        val q = SavedQueue(listOf(NowPlaying("5", 5, title = "x"), NowPlaying("rec:2", 2, kind = NowPlaying.KIND_RECORDING)), 1, 3_000, true, RepeatMode.One)
        qs.save(7, q)
        // Recordings are left out (their links expire); the current item was one, so the song
        // before it is the only one left and starts from 0.
        val loaded = qs.load(7)!!
        assertEquals(listOf(5L), loaded.items.map { it.trackId })
        assertEquals(0, loaded.index)
        assertEquals(0L, loaded.positionMs)
        assertEquals(true, loaded.shuffle)
        assertEquals(RepeatMode.One, loaded.repeat)
        assertNull(qs.load(8))
        qs.delete(7)
        assertNull(qs.load(7))
    }
}
