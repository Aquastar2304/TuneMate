package com.tunemate.app.core.net

import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerWakeTest {

    @Test fun readyImmediatelyWhenHealthAnswers() = runTest {
        val wake = ServerWake(check = { true }, now = { testScheduler.currentTime })
        assertTrue(wake.wake())
        assertEquals(ServerWake.State.Ready, wake.state.value)
    }

    @Test fun switchesToWakingAfterOneAndAHalfSeconds() = runTest {
        var calls = 0
        val wake = ServerWake(check = { calls++; delay(10_000); calls > 2 }, now = { testScheduler.currentTime })
        val job = async { wake.wake() }
        runCurrent()
        assertEquals(ServerWake.State.Checking, wake.state.value)
        advanceTimeBy(1_600)
        assertEquals(ServerWake.State.Waking, wake.state.value)
        assertTrue(job.await())
        assertEquals(ServerWake.State.Ready, wake.state.value)
        assertEquals(3, calls)
    }

    @Test fun pollsWithGapsAndGivesUpAfter150Seconds() = runTest {
        var calls = 0
        val wake = ServerWake(check = { calls++; false }, now = { testScheduler.currentTime })
        assertFalse(wake.wake())
        assertEquals(ServerWake.State.Down, wake.state.value)
        assertTrue(testScheduler.currentTime <= 150_000)
        assertTrue(testScheduler.currentTime >= 147_500)
        // one poll every 2.5 s
        assertEquals(60, calls)
    }

    @Test fun hangingHealthCallIsCutAtTheDeadline() = runTest {
        val wake = ServerWake(check = { delay(1_000_000); true }, now = { testScheduler.currentTime })
        assertFalse(wake.wake())
        assertEquals(150_000, testScheduler.currentTime)
    }

    @Test fun exceptionsCountAsNotReady() = runTest {
        var calls = 0
        val wake = ServerWake(check = { calls++; if (calls < 3) throw RuntimeException("boom") else true }, now = { testScheduler.currentTime })
        assertTrue(wake.wake())
        assertEquals(5_000, testScheduler.currentTime)
    }

    @Test fun retryRecoversAfterDown() = runTest {
        var up = false
        val wake = ServerWake(check = { up }, now = { testScheduler.currentTime })
        assertFalse(wake.wake())
        up = true
        assertTrue(wake.retry())
        assertEquals(ServerWake.State.Ready, wake.state.value)
    }

    @Test fun concurrentCallersShareOneWake() = runTest {
        var calls = 0
        val wake = ServerWake(check = { calls++; delay(3_000); true }, now = { testScheduler.currentTime })
        val a = async { wake.wake() }
        val b = async { wake.wake() }
        assertTrue(a.await())
        assertTrue(b.await())
        assertEquals(1, calls)
    }

    @Test fun cancelledPollDoesNotLeaveWakingShowing() = runTest {
        val wake = ServerWake(check = { delay(10_000); false }, now = { testScheduler.currentTime })
        val job = launch { wake.wake() }
        advanceTimeBy(2_000)
        assertEquals(ServerWake.State.Waking, wake.state.value)
        job.cancel()
        runCurrent()
        assertEquals(ServerWake.State.Unknown, wake.state.value)
        // A later wake works normally.
        val ok = ServerWake(check = { true }, now = { testScheduler.currentTime })
        assertTrue(ok.wake())
    }

    @Test fun markReadyClearsDown() = runTest {
        val wake = ServerWake(check = { false }, now = { testScheduler.currentTime })
        assertFalse(wake.wake())
        wake.markReady()
        assertEquals(ServerWake.State.Ready, wake.state.value)
    }
}
