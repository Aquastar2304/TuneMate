package com.tunemate.app.ui

import com.tunemate.app.core.data.Format
import com.tunemate.app.ui.components.ArtSeed
import com.tunemate.app.ui.screens.home.Messages
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class ArtSeedTest {
    /** Expected values were produced by running frontend/src/art.js (songArt) under Node. */
    @Test fun matchesTheWebArtwork() {
        val cases = listOf(
            Triple(1L, null, Triple(180, 215, 1)),
            Triple(2L, null, Triple(251, 290, 2)),
            Triple(7L, "folk", Triple(13, 61, 2)),
            Triple(12345L, "classical", Triple(274, 320, 0)),
            Triple(99999L, null, Triple(278, 345, 4)),
            Triple(42L, "indie", Triple(207, 239, 2)),
        )
        cases.forEach { (id, style, expected) ->
            val seed = ArtSeed(id, style)
            assertEquals("hue for $id", expected.first, seed.hue)
            assertEquals("hue2 for $id", expected.second, seed.hue2)
            assertEquals("motif for $id", expected.third, seed.motif)
        }
    }

    @Test fun deterministic() {
        assertEquals(ArtSeed(77, null).hue, ArtSeed(77, null).hue)
    }
}

class FormatTest {
    @Test fun durations() {
        assertEquals("0:00", Format.duration(null))
        assertEquals("3:07", Format.duration(187_000))
        assertEquals("1:02:03", Format.duration(3_723_000))
    }

    @Test fun relativeTimes() {
        val now = Instant.parse("2026-12-07T12:00:00Z")
        assertEquals("Just now", Format.relative("2026-12-07 11:59:40", now))
        assertEquals("5 min ago", Format.relative("2026-12-07 11:55:00", now))
        assertEquals("2 h ago", Format.relative("2026-12-07T10:00:00Z", now))
        assertEquals("Yesterday", Format.relative("2026-12-06 08:00:00", now))
        assertEquals("3 days ago", Format.relative("2026-12-04 11:00:00", now))
        assertEquals("", Format.relative("garbage", now))
    }

    /** The greeting Home shows (messages.js boundaries: 5, 12, 17, 21). */
    @Test fun greetings() {
        assertEquals("Good morning", Messages.greeting(8))
        assertEquals("Good morning", Messages.greeting(5))
        assertEquals("Good afternoon", Messages.greeting(13))
        assertEquals("Good evening", Messages.greeting(17))
        assertEquals("Good evening", Messages.greeting(20))
        assertEquals("Good night", Messages.greeting(21))
        assertEquals("Good night", Messages.greeting(2))
    }
}
