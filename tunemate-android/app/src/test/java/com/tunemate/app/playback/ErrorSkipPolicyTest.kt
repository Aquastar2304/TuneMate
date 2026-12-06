package com.tunemate.app.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ErrorSkipPolicyTest {
    /** A queue where some items fail, like a stream answering 404. */
    private class FakeQueue(private val urls: List<String>, private val broken: Set<String>, var repeatAll: Boolean = false) : ErrorSkipPolicy.Queue {
        var index = 0
        var playing = false
        override val itemCount get() = urls.size
        override fun hasNext() = repeatAll || index < urls.lastIndex
        override fun skipToNextAndPlay() {
            index = if (index < urls.lastIndex) index + 1 else 0
            playing = true
        }
        override fun pause() { playing = false }
        override fun skipToNextLocalAndPlay(): Boolean {
            val next = (index + 1 until urls.size).firstOrNull { urls[it].startsWith("file:") } ?: return false
            index = next
            playing = true
            return true
        }
        fun fails() = urls[index] in broken
    }

    @Test fun offlineSkipsStraightToTheNextDownloadedSong() {
        val urls = listOf("https://a", "https://b", "https://c", "file:/d", "https://e")
        val q = FakeQueue(urls, broken = setOf("https://a", "https://b", "https://c", "https://e"))
        q.playing = true
        val policy = ErrorSkipPolicy()
        assertEquals(ErrorSkipPolicy.Decision.Skipped, policy.onError(q, offline = true))
        assertEquals(3, q.index)
        assertEquals(true, q.playing)
    }

    @Test fun offlineWithNoDownloadLeftStopsAtOnce() {
        // QA playback D2: it used to try every streamed item, about 3 s each.
        val urls = List(10) { "https://s$it" }
        val q = FakeQueue(urls, broken = urls.toSet())
        q.playing = true
        val policy = ErrorSkipPolicy()
        assertEquals(ErrorSkipPolicy.Decision.Stopped, policy.onError(q, offline = true))
        assertEquals(0, q.index)
        assertFalse(q.playing)
    }

    /** Drives the policy like the player would: every failing item reports an error. */
    private fun run(queue: FakeQueue, policy: ErrorSkipPolicy): List<ErrorSkipPolicy.Decision> {
        val out = mutableListOf<ErrorSkipPolicy.Decision>()
        queue.playing = true
        while (queue.playing && queue.fails()) out += policy.onError(queue)
        if (queue.playing) policy.reset()
        return out
    }

    @Test fun a404StreamAdvancesToTheSecondItem() {
        val queue = FakeQueue(listOf("https://cdn/404.mp3", "https://cdn/ok.mp3", "https://cdn/ok2.mp3"), broken = setOf("https://cdn/404.mp3"))
        val policy = ErrorSkipPolicy()
        val decisions = run(queue, policy)
        assertEquals(listOf(ErrorSkipPolicy.Decision.Skipped), decisions)
        assertEquals(1, queue.index)
        assertEquals(true, queue.playing)
        assertEquals(0, policy.consecutiveErrors)
    }

    @Test fun lastSongFailingStopsAndPauses() {
        val queue = FakeQueue(listOf("a", "b"), broken = setOf("b")).apply { index = 1 }
        val decisions = run(queue, ErrorSkipPolicy())
        assertEquals(listOf(ErrorSkipPolicy.Decision.Stopped), decisions)
        assertFalse(queue.playing)
    }

    @Test fun repeatAllOverAnAllBrokenQueueNeverLoopsForever() {
        val queue = FakeQueue(listOf("a", "b", "c"), broken = setOf("a", "b", "c"), repeatAll = true)
        val decisions = run(queue, ErrorSkipPolicy())
        assertEquals(3, decisions.size)
        assertEquals(ErrorSkipPolicy.Decision.Stopped, decisions.last())
        assertFalse(queue.playing)
    }

    @Test fun aSongThatPlaysResetsTheRun() {
        val policy = ErrorSkipPolicy()
        val queue = FakeQueue(listOf("a", "b", "c", "d"), broken = setOf("a", "c"))
        run(queue, policy)
        assertEquals(1, queue.index)
        queue.index = 2
        assertEquals(listOf(ErrorSkipPolicy.Decision.Skipped), run(queue, policy))
        assertEquals(3, queue.index)
    }
}
