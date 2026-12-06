package com.tunemate.app.ui

import com.tunemate.app.playback.NowPlaying
import com.tunemate.app.playback.PlayerUiState
import com.tunemate.app.ui.player.carouselAlpha
import com.tunemate.app.ui.player.carouselScale
import com.tunemate.app.ui.player.carouselSlots
import com.tunemate.app.ui.player.carouselX
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CarouselAndIntroTest {
    private fun queue(n: Int) = (0 until n).map { NowPlaying(mediaId = "$it", trackId = it.toLong() + 1, title = "Song $it") }

    @Test fun slotsFollowThePlayersNeighbours() {
        val state = PlayerUiState(queue = queue(5), index = 2, previousIndex = 1, nextIndices = listOf(3, 4))
        assertEquals(listOf(0 to 2, -1 to 1, 1 to 3, 2 to 4), carouselSlots(state).map { it.rel to it.index })
    }

    @Test fun shuffledOrderComesFromThePlayerNotTheQueueOrder() {
        val state = PlayerUiState(queue = queue(6), index = 0, previousIndex = 4, nextIndices = listOf(5, 2))
        assertEquals(listOf(0 to 0, -1 to 4, 1 to 5, 2 to 2), carouselSlots(state).map { it.rel to it.index })
    }

    @Test fun missingNeighboursAreLeftOut() {
        assertEquals(listOf(0), carouselSlots(PlayerUiState(queue = queue(1), index = 0)).map { it.rel })
        assertTrue(carouselSlots(PlayerUiState()).isEmpty())
    }

    @Test fun aTwoSongRepeatQueueKeepsUniqueKeys() {
        val state = PlayerUiState(queue = queue(2), index = 0, previousIndex = 1, nextIndices = listOf(1))
        val keys = carouselSlots(state).map { it.key }
        assertEquals(keys.size, keys.toSet().size)
    }

    @Test fun theMiddleCoverIsBiggestAndNeighboursStayVisible() {
        assertEquals(1f, carouselScale(0f), 0.0001f)
        assertTrue(carouselScale(1f) in 0.75f..0.9f)
        assertTrue(carouselScale(2f) in 0.6f..0.75f)
        assertTrue(carouselAlpha(-1f) > 0.8f)
        assertTrue(carouselAlpha(2f) > 0.5f)
        // Past the previous song on the left, covers are gone.
        assertEquals(0f, carouselAlpha(-2f), 0.0001f)
        // Left is left, right is right, and positions move continuously.
        assertTrue(carouselX(-1f) < 0f && carouselX(1f) > 0f)
        assertEquals(carouselX(0.999f), carouselX(1.001f), 0.01f)
    }

    @Test fun homePhrasesStartSomewhereDifferentAndStayInRange() {
        val n = com.tunemate.app.ui.screens.home.HOME_PHRASES.size
        assertEquals(0, com.tunemate.app.ui.screens.home.phraseStart(0))
        assertEquals(3, com.tunemate.app.ui.screens.home.phraseStart(3))
        assertEquals(0, com.tunemate.app.ui.screens.home.phraseStart(n.toLong()))
        assertTrue(com.tunemate.app.ui.screens.home.phraseStart(-7) in 0 until n)
        assertEquals(n, com.tunemate.app.ui.screens.home.HOME_PHRASES.map { it.first }.toSet().size)
    }
}
