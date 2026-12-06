package com.tunemate.app.navigation

import org.junit.Assert.assertEquals
import org.junit.Test

class BackPolicyTest {

    private fun state(overlays: Int = 0, guard: Boolean = false, stack: Int = 1, armed: Long? = null, overlayGuard: Boolean = false) =
        BackState(overlays, guard, stack, armed, hasOverlayGuard = overlayGuard)

    @Test fun overlayGuardRunsBeforeClosingTheOverlay() {
        assertEquals(BackAction.RunOverlayGuard, BackPolicy.decide(state(overlays = 1, guard = true, stack = 3, overlayGuard = true), 0))
    }

    @Test fun overlayGuardIgnoredWithoutOverlays() {
        // A stale flag with no overlay open must not swallow Back.
        assertEquals(BackAction.Pop, BackPolicy.decide(state(stack = 2, overlayGuard = true), 0))
    }

    @Test fun exitWindowIsHalfOpen() {
        assertEquals(BackAction.MoveTaskToBack, BackPolicy.decide(state(armed = 10_000), 10_000))
        assertEquals(BackAction.ArmExit, BackPolicy.decide(state(armed = 10_000), 12_000))
    }

    @Test fun overlayClosesFirstEvenWithDeepStackAndGuard() {
        assertEquals(BackAction.CloseTopOverlay, BackPolicy.decide(state(overlays = 2, guard = true, stack = 4), 0))
    }

    @Test fun guardRunsBeforePop() {
        assertEquals(BackAction.RunGuard, BackPolicy.decide(state(guard = true, stack = 3), 0))
    }

    @Test fun innerScreenPops() {
        assertEquals(BackAction.Pop, BackPolicy.decide(state(stack = 2), 0))
    }

    @Test fun rootFirstPressArmsExit() {
        assertEquals(BackAction.ArmExit, BackPolicy.decide(state(), 10_000))
    }

    @Test fun rootSecondPressWithinWindowExits() {
        assertEquals(BackAction.MoveTaskToBack, BackPolicy.decide(state(armed = 10_000), 11_999))
    }

    @Test fun rootPressAfterWindowArmsAgain() {
        assertEquals(BackAction.ArmExit, BackPolicy.decide(state(armed = 10_000), 12_000))
        assertEquals(BackAction.ArmExit, BackPolicy.decide(state(armed = 10_000), 50_000))
    }

    @Test fun armedTimeInTheFutureIsIgnored() {
        assertEquals(BackAction.ArmExit, BackPolicy.decide(state(armed = 20_000), 10_000))
    }

    @Test fun armedExitDoesNotSkipPop() {
        assertEquals(BackAction.Pop, BackPolicy.decide(state(stack = 2, armed = 10_000), 10_500))
    }
}
