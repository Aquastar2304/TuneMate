package com.tunemate.app.record

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Mirrors frontend/src/record/dsp.test.js case by case: the same synthetic "song" (bass, voice
 * range tone, overtone and a bright high coming and going like notes, steady hiss, quiet room
 * noise before and after) and the same thresholds.
 */
class DspTest {

    private companion object {
        const val SR = 48000

        /** Same LCG as the JS test: values in [-0.5, 0.5). */
        fun rng(seed: Long): () -> Double {
            var s = seed and 0xFFFFFFFFL
            return {
                s = (s * 1664525L + 1013904223L) and 0xFFFFFFFFL
                s.toDouble() / 2.0.pow(32) - 0.5
            }
        }

        fun song(
            seconds: Double = 8.0,
            lead: Double = 2.0,
            tail: Double = 1.5,
            noiseDb: Double = -38.0,
            seed: Long = 1,
        ): FloatArray {
            val n = ((lead + seconds + tail) * SR).roundToInt()
            val x = FloatArray(n)
            val noise = rng(seed)
            val amp = 10.0.pow(noiseDb / 20) * sqrt(12.0)
            for (i in 0 until n) {
                val t = i.toDouble() / SR
                var v = noise() * amp
                if (t >= lead && t < lead + seconds) {
                    val beat = 0.6 + 0.4 * abs(sin(PI * (t - lead) * 2))
                    v += beat * (0.18 * sin(2 * PI * 110 * t) + 0.12 * sin(2 * PI * 440 * t) +
                        0.06 * sin(2 * PI * 2000 * t) + 0.03 * sin(2 * PI * 9000 * t))
                }
                x[i] = v.toFloat()
            }
            return x
        }

        /** Level of one frequency in a stretch of signal (Goertzel), in dB. */
        fun tone(x: FloatArray, freq: Double, from: Double, to: Double): Double {
            val k = 2 * cos(2 * PI * freq / SR)
            var s1 = 0.0
            var s2 = 0.0
            val a = (from * SR).roundToInt()
            val b = (to * SR).roundToInt()
            for (i in a until b) { val s = x[i] + k * s1 - s2; s2 = s1; s1 = s }
            val power = s1 * s1 + s2 * s2 - k * s1 * s2
            return 10 * log10(power / (b - a).toDouble().pow(2))
        }

        fun rms(x: FloatArray, from: Double, to: Double): Double {
            var sum = 0.0
            val a = (from * SR).roundToInt()
            val b = (to * SR).roundToInt()
            for (i in a until b) sum += x[i].toDouble() * x[i]
            return 10 * log10(sum / (b - a))
        }

        // Shared fixtures (computed once, like the JS describe blocks).
        val noisy: FloatArray by lazy { song() }
        val denoised: Dsp.DenoiseResult by lazy { Dsp.denoise(arrayOf(noisy.copyOf()), SR) }

        val wholeInput: FloatArray by lazy { song(noiseDb = -34.0) }
        val whole: Dsp.CleanResult by lazy { Dsp.clean(arrayOf(wholeInput.copyOf()), SR) }
    }

    // ------------------------------------------------------------------ the FFT

    @Test
    fun fftGivesBackWhatWentIn() {
        val f = Dsp.fft(1024)
        val re = DoubleArray(1024) { sin(it / 7.0) + (it % 13) / 13.0 }
        val im = DoubleArray(1024)
        val before = re.copyOf()
        f.transform(re, im)
        f.transform(re, im, inverse = true)
        for (i in 0 until 1024) assertTrue(abs(re[i] - before[i]) < 1e-9)
    }

    // ------------------------------------------------------------------ loudness

    @Test
    fun loudnessOfMinus20DbfsToneIsAboutMinus20Lufs() {
        val x = FloatArray(SR * 3) { (0.1 * sin(2 * PI * 1000 * it / SR)).toFloat() }
        val l = Dsp.loudness(arrayOf(x), SR)
        assertTrue("got $l", abs(l - -20) < 0.6)
    }

    @Test
    fun loudnessOfSilenceIsMinusInfinity() {
        assertEquals(Double.NEGATIVE_INFINITY, Dsp.loudness(arrayOf(FloatArray(SR * 2)), SR), 0.0)
    }

    // ------------------------------------------------------- background noise

    @Test
    fun denoiseLowersTheNoiseWhereThereIsNoMusic() {
        val y = denoised.channels[0]
        val before = rms(noisy, 0.3, 1.7)
        val after = rms(y, 0.3, 1.7)
        assertTrue("reduced ${before - after}", before - after > 6)
        assertTrue("reduced ${before - after} > allowed ${denoised.maxReductionDb}", before - after <= denoised.maxReductionDb + 1.5)
    }

    @Test
    fun denoiseLeavesTheSongAlone() {
        val y = denoised.channels[0]
        for (freq in listOf(110.0, 440.0, 2000.0, 9000.0)) {
            val change = tone(y, freq, 3.0, 9.0) - tone(noisy, freq, 3.0, 9.0)
            assertTrue("$freq Hz changed by $change dB", abs(change) < 1.5)
        }
    }

    @Test
    fun denoiseHardlyTouchesACleanRecording() {
        val quiet = song(noiseDb = -75.0, seed = 3)
        val out = Dsp.denoise(arrayOf(quiet.copyOf()), SR)
        assertTrue(out.maxReductionDb <= 4.01)
        assertTrue(abs(tone(out.channels[0], 440.0, 3.0, 9.0) - tone(quiet, 440.0, 3.0, 9.0)) < 0.5)
    }

    // ------------------------------------------------------- the whole clean-up

    @Test
    fun cleanTrimsSilenceKeepingALittleAir() {
        val r = whole.report
        val y = whole.channels[0]
        assertTrue("start ${r.trimmedStartS}", r.trimmedStartS!! > 1.4)
        assertTrue(r.trimmedStartS!! < 1.9)
        assertTrue("end ${r.trimmedEndS}", r.trimmedEndS!! > 0.9)
        assertTrue(y.size.toDouble() / SR > 8)
        assertTrue(y.size.toDouble() / SR < 9)
    }

    @Test
    fun cleanReachesStreamingLoudnessWithoutClipping() {
        val r = whole.report
        val y = whole.channels[0]
        assertTrue("lufs ${r.loudnessAfterLufs}", r.loudnessAfterLufs!! > Dsp.TARGET_LUFS - 1.5)
        assertTrue(r.loudnessAfterLufs!! < Dsp.TARGET_LUFS + 1)
        assertTrue(Dsp.peak(arrayOf(y)) <= 10.0.pow(-1.5 / 20) + 1e-3)
        assertTrue(r.limitedDb!! <= 4.5)
        assertTrue(y.all { it.isFinite() })
    }

    @Test
    fun cleanKeepsTheBalanceOfTheSong() {
        val r = whole.report
        val y = whole.channels[0]
        val shift = r.trimmedStartS!!
        for (freq in listOf(110.0, 440.0, 2000.0)) {
            val change = tone(y, freq, 3 - shift, 9 - shift) - tone(wholeInput, freq, 3.0, 9.0) - r.gainDb!!
            assertTrue("$freq Hz changed by $change", abs(change) < 4.5)
        }
        assertTrue(r.eq.all { abs(it.gainDb) <= 3 })
        assertTrue(r.compressionDb!! < 3)
    }

    @Test
    fun cleanSaysWhatItDid() {
        val r = whole.report
        val y = whole.channels[0]
        assertEquals(50, r.highPassHz)
        assertTrue("reduced ${r.noiseReducedDb}", r.noiseReducedDb!! > 3)
        assertEquals(Math.round(y.size.toDouble() / SR * 1000), r.durationMs)
    }

    @Test
    fun cleanRefusesARecordingWithNothingInIt() {
        val hush = song(seconds = 0.0, lead = 2.0, tail = 1.0, noiseDb = -80.0)
        try {
            Dsp.clean(arrayOf(hush), SR)
            fail("expected SilentRecordingException")
        } catch (_: SilentRecordingException) {
            // expected ("silent")
        }
    }

    // ------------------------------------------------------------------ helpers

    @Test
    fun limiterNeverLetsAPeakThrough() {
        val x = FloatArray(SR) { if (it % 9000 == 50) 1.8f else (0.3 * sin(it / 20.0)).toFloat() }
        Dsp.limit(arrayOf(x), SR, ceilingDb = -1.0)
        assertTrue(Dsp.peak(arrayOf(x)) <= 10.0.pow(-1.0 / 20) + 1e-4)
    }

    @Test
    fun keepsAWholeRecordingThatIsMusicEndToEnd() {
        val x = song(lead = 0.0, tail = 0.0, seconds = 3.0)
        assertEquals(Dsp.Bounds(0, x.size), Dsp.musicBounds(arrayOf(x), SR))
    }

    @Test
    fun foldsIdenticalStereoChannelsIntoOne() {
        val a = song(seconds = 1.0, lead = 0.0, tail = 0.0)
        assertEquals(1, Dsp.maybeMono(arrayOf(a, a.copyOf())).size)
        val other = song(seconds = 1.0, lead = 0.0, tail = 0.0, seed = 9).reversedArray()
        assertEquals(2, Dsp.maybeMono(arrayOf(a, other)).size)
    }

    @Test
    fun drawsAWaveformOutlineBetweenZeroAndOne() {
        val outline = Dsp.peaks(arrayOf(song(seconds = 2.0, lead = 1.0, tail = 0.0)), 30)
        assertEquals(30, outline.size)
        assertEquals(1.0, outline.max(), 0.0)
        assertTrue(outline[0] < 0.2)
    }

    @Test
    fun reportSerialisesWithTheWebKeys() {
        val json = com.tunemate.app.core.net.TuneJson.encodeToString(CleanReport.serializer(), whole.report)
        assertTrue(json.contains("\"noise_reduced_db\""))
        assertTrue(json.contains("\"trimmed_start_s\""))
        assertTrue(json.contains("\"loudness_after_lufs\""))
    }
}
