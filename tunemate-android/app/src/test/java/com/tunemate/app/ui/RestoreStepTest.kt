package com.tunemate.app.ui

import com.tunemate.app.ui.components.RestoreStep
import com.tunemate.app.ui.components.restoreStep
import org.junit.Assert.assertEquals
import org.junit.Test

class RestoreStepTest {
    @Test fun appliesWhenTheRowIsLoaded() {
        assertEquals(RestoreStep.Apply, restoreStep(index = 12, itemCount = 40, canLoadMore = true))
    }

    @Test fun loadsMoreWhenTheRowIsBeyondThePage() {
        assertEquals(RestoreStep.LoadMore, restoreStep(index = 55, itemCount = 42, canLoadMore = true))
    }

    @Test fun appliesClampedWhenNothingMoreCanLoad() {
        assertEquals(RestoreStep.Apply, restoreStep(index = 55, itemCount = 42, canLoadMore = false))
    }
}
