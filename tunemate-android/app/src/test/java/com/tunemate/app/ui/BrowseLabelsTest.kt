package com.tunemate.app.ui

import com.tunemate.app.ui.screens.search.isMoodRoute
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowseLabelsTest {
    @Test fun moodTilesAreMoods() {
        assertTrue(isMoodRoute("energetic", "Energetic"))
        assertTrue(isMoodRoute("uplifting", "Happy"))
        assertTrue(isMoodRoute("calm", "calm"))
    }

    @Test fun activityTilesAreActivities() {
        assertFalse(isMoodRoute("energetic", "Gym"))
        assertFalse(isMoodRoute("focus", "Studying"))
    }
}
