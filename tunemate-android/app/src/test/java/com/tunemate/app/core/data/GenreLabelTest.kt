package com.tunemate.app.core.data

import org.junit.Assert.assertEquals
import org.junit.Test

class GenreLabelTest {
    @Test fun slugsBecomeReadableNames() {
        assertEquals("R&B", Format.genreLabel("r-n-b"))
        assertEquals("EDM", Format.genreLabel("edm"))
        assertEquals("Drum & Bass", Format.genreLabel("drum-and-bass"))
        assertEquals("Acid Jazz", Format.genreLabel("acidjazz"))
        assertEquals("Jazz", Format.genreLabel("jazz"))
        assertEquals("Indian Classical", Format.genreLabel("indian-classical"))
    }
}

class IsolateTest {
    @Test fun wrapsInFirstStrongIsolates() {
        assertEquals("\u2068\u0628\u0628\u2069", Format.isolate("\u0628\u0628"))
    }
}

class FormatNitsTest {
    @Test fun underAMinuteShowsSeconds() {
        assertEquals("12 s", Format.totalMinutes(12_000))
        assertEquals("3 min", Format.totalMinutes(180_000))
    }

    @Test fun oldZoneAliasesAreCanonical() {
        assertEquals("Asia/Kolkata", Format.canonicalZone("Asia/Calcutta"))
        assertEquals("Europe/London", Format.canonicalZone("Europe/London"))
    }
}
