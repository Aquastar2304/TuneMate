package com.tunemate.app.playback

import com.tunemate.app.core.net.ApiException
import com.tunemate.app.core.net.ListeningEventIn
import com.tunemate.app.core.net.ListeningEventsOut
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.ZoneId

class ListeningTrackerTest {
    private var clock = 0L
    private val events = mutableListOf<ListeningEventIn>()
    private val started = mutableListOf<Long>()
    private var ids = 0
    private val tracker = ListeningTracker(
        sink = object : ListeningTracker.Sink {
            override fun onEvent(event: ListeningEventIn) { events += event }
            override fun onReallyStarted(trackId: Long) { started += trackId }
        },
        elapsed = { clock },
        wallClock = { 1_765_000_000_000L },
        zone = { ZoneId.of("Asia/Kolkata") },
        newId = { "client-id-${ids++}" },
    )

    private fun track(id: Long, context: String? = "hobby:12", kind: String = NowPlaying.KIND_TRACK) =
        NowPlaying(mediaId = id.toString(), trackId = id, kind = kind, context = context)

    private fun play(ms: Long) {
        tracker.onIsPlayingChanged(true); clock += ms; tracker.tick(); tracker.onIsPlayingChanged(false)
    }

    @Test fun completeOutcomeWithRealSeconds() {
        tracker.onItemChanged(track(1), isPlaying = true, previousEnd = ListeningTracker.End.Changed)
        clock += 200_000
        tracker.onItemChanged(track(2), isPlaying = true, previousEnd = ListeningTracker.End.Complete)
        assertEquals(1, events.size)
        val e = events[0]
        assertEquals(1L, e.trackId)
        assertEquals(200, e.seconds)
        assertEquals("complete", e.outcome)
        assertEquals("hobby:12", e.context)
        assertTrue(e.startedAt.endsWith("+05:30"))
    }

    @Test fun skipUnderThirtySeconds() {
        tracker.onItemChanged(track(1), true, ListeningTracker.End.Changed)
        clock += 12_000
        tracker.onItemChanged(track(2), true, ListeningTracker.End.Changed)
        assertEquals("skip", events.single().outcome)
    }

    @Test fun partialAfterThirtySeconds() {
        tracker.onItemChanged(track(1), true, ListeningTracker.End.Changed)
        clock += 45_000
        tracker.onItemChanged(track(2), true, ListeningTracker.End.Changed)
        assertEquals("partial", events.single().outcome)
    }

    @Test fun stoppedOutcome() {
        tracker.onItemChanged(track(1), true, ListeningTracker.End.Changed)
        clock += 60_000
        tracker.finish(ListeningTracker.End.Stopped)
        assertEquals("stopped", events.single().outcome)
    }

    @Test fun playsUnderOneSecondAreDroppedUnlessComplete() {
        tracker.onItemChanged(track(1), true, ListeningTracker.End.Changed)
        clock += 500
        tracker.onItemChanged(track(2), true, ListeningTracker.End.Changed)
        assertTrue(events.isEmpty())
        clock += 500
        tracker.finish(ListeningTracker.End.Complete)
        assertEquals("complete", events.single().outcome)
        assertEquals(0, events.single().seconds)
    }

    @Test fun pausedTimeAndSeeksAreNotCounted() {
        tracker.onItemChanged(track(1), false, ListeningTracker.End.Changed)
        play(10_000)
        clock += 300_000 // paused for 5 minutes (or a seek jumped far ahead)
        play(25_000)
        tracker.finish(ListeningTracker.End.Stopped)
        assertEquals(35, events.single().seconds)
    }

    @Test fun reallyStartedFiresOnceAtOneSecond() {
        tracker.onItemChanged(track(7), true, ListeningTracker.End.Changed)
        clock += 400; tracker.tick()
        assertTrue(started.isEmpty())
        clock += 700; tracker.tick()
        clock += 5_000; tracker.tick()
        assertEquals(listOf(7L), started)
    }

    @Test fun repeatOneLoopsCountAsSeparatePlays() {
        tracker.onItemChanged(track(3), true, ListeningTracker.End.Changed)
        clock += 180_000
        tracker.onItemChanged(track(3), true, ListeningTracker.End.Complete)
        clock += 180_000
        tracker.onItemChanged(null, false, ListeningTracker.End.Complete)
        assertEquals(2, events.size)
        assertTrue(events.all { it.outcome == "complete" && it.trackId == 3L })
        assertEquals(2, events.map { it.clientId }.toSet().size)
    }

    @Test fun recordingsAreNeverTracked() {
        tracker.onItemChanged(track(5, kind = NowPlaying.KIND_RECORDING), true, ListeningTracker.End.Changed)
        clock += 60_000; tracker.tick()
        tracker.finish(ListeningTracker.End.Complete)
        assertTrue(events.isEmpty())
        assertTrue(started.isEmpty())
    }

    @Test fun playsFromASharedLinkAreNeverTracked() {
        tracker.onItemChanged(track(6, context = "shared"), true, ListeningTracker.End.Changed)
        clock += 60_000; tracker.tick()
        tracker.onItemChanged(track(7, context = "liked"), true, ListeningTracker.End.Complete)
        assertTrue(events.isEmpty())
        assertTrue(started.isEmpty())
        clock += 2_000; tracker.tick()
        assertEquals(listOf(7L), started)
        assertTrue(!ListeningTracker.isTracked(track(8, context = "shared")))
        assertTrue(ListeningTracker.isTracked(track(8, context = "playlist:3")))
    }

    @Test fun contextIsSanitisedForTheServerPattern() {
        assertEquals("hobby:12", ListeningTracker.sanitizeContext("hobby:12"))
        assertEquals("mix:reco_daily-mix", ListeningTracker.sanitizeContext("mix:reco_daily-mix"))
        assertEquals("mix:recodaily", ListeningTracker.sanitizeContext("mix:reco:daily"))
        assertEquals("liked", ListeningTracker.sanitizeContext("liked"))
        assertNull(ListeningTracker.sanitizeContext(""))
        assertNull(ListeningTracker.sanitizeContext("123"))
    }
}

class ListenQueueTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun event(i: Int) = ListeningEventIn("client-$i-abcdef", i.toLong() + 1, "2026-12-07T10:00:00+05:30", 30, "complete")

    @Test fun batchesOfOneHundredAndCapOfFiveHundred() = runTest {
        val batches = mutableListOf<Int>()
        val queue = ListenQueue(tmp.root) { batches += it.size; ListeningEventsOut(it.size, it.size) }
        repeat(520) { queue.add(1, event(it)) }
        assertEquals(500, queue.pending(1).size)
        assertEquals("client-20-abcdef", queue.pending(1).first().clientId)
        val stored = queue.flush(1)
        assertEquals(500, stored)
        assertEquals(listOf(100, 100, 100, 100, 100), batches)
        assertTrue(queue.pending(1).isEmpty())
    }

    @Test fun failedBatchIsRetriedUnchanged() = runTest {
        var fail = true
        val seen = mutableListOf<List<String>>()
        val queue = ListenQueue(tmp.root) {
            seen += it.map { e -> e.clientId }
            if (fail) throw ApiException.offline() else ListeningEventsOut(it.size, it.size)
        }
        repeat(3) { queue.add(1, event(it)) }
        assertEquals(0, queue.flush(1))
        assertEquals(3, queue.pending(1).size)
        fail = false
        assertEquals(3, queue.flush(1))
        assertEquals(seen[0], seen[1])
    }

    @Test fun personalisationOffPausesAndDrops() = runTest {
        val queue = ListenQueue(tmp.root) { ListeningEventsOut(it.size, 0, reason = "personalisation_off") }
        repeat(3) { queue.add(1, event(it)) }
        queue.flush(1)
        assertTrue(queue.paused)
        assertTrue(queue.pending(1).isEmpty())
        queue.add(1, event(9))
        assertTrue(queue.pending(1).isEmpty())
        queue.resume()
        queue.add(1, event(9))
        assertEquals(1, queue.pending(1).size)
    }

    @Test fun ownersAreIsolated() = runTest {
        val queue = ListenQueue(tmp.root) { ListeningEventsOut(it.size, it.size) }
        queue.add(1, event(1))
        queue.add(2, event(2))
        queue.flush(1)
        assertTrue(queue.pending(1).isEmpty())
        assertEquals(1, queue.pending(2).size)
    }
}
