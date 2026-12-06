package com.tunemate.app.record

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Cleaning a song recorded with a phone's microphone: a faithful Kotlin port of
 * frontend/src/record/dsp.js (same chain, same constants). Pure arithmetic on FloatArray
 * channels, no Android APIs, so it runs in JVM unit tests as well as on the device.
 *
 *  1. Rumble filter: 2nd-order high-pass at 50 Hz.
 *  2. Background-noise reduction: short-time spectral (Wiener-style) gain learned from the
 *     quietest tenth of the recording, at most 12 dB, smoothed in time and frequency.
 *  3. Tone: small measured EQ moves (low-mid dip, presence, air), each at most 3 dB.
 *  4. Leading and trailing silence trimmed, with short fades.
 *  5. Gentle compression (2:1, soft knee) on the loudest moments only.
 *  6. Loudness normalised to -14 LUFS (ITU-R BS.1770) with a look-ahead limiter at -1.5 dBFS that
 *     may take at most 4 dB.
 *
 * Memory: a ten-minute take is ~29 M samples, so the heavy steps work in place where the web
 * version allocated copies (denoise overlap-adds through an N-sample ring; the limiter and the
 * loudness meter stream). The results are the same arithmetic.
 */
object Dsp {

    const val TARGET_LUFS = -14.0
    private const val TAU = PI * 2
    private val SQRT1_2 = sqrt(0.5)

    fun db(x: Double): Double = 20 * log10(max(x, 1e-12))
    fun fromDb(d: Double): Double = 10.0.pow(d / 20)
    private fun clamp(x: Double, lo: Double, hi: Double) = min(hi, max(lo, x))

    // ------------------------------------------------------------------ FFT

    /** Radix-2 complex FFT of size [n] (a power of two), in place. */
    class Fft(val n: Int) {
        private val cosT = DoubleArray(n / 2) { cos(TAU * it / n) }
        private val sinT = DoubleArray(n / 2) { sin(TAU * it / n) }
        private val rev = IntArray(n)

        init {
            val bits = (ln(n.toDouble()) / ln(2.0)).roundToInt()
            for (i in 0 until n) {
                var r = 0
                for (b in 0 until bits) r = r or (((i shr b) and 1) shl (bits - 1 - b))
                rev[i] = r
            }
        }

        fun transform(re: DoubleArray, im: DoubleArray, inverse: Boolean = false) {
            for (i in 0 until n) {
                val j = rev[i]
                if (j > i) {
                    var t = re[i]; re[i] = re[j]; re[j] = t
                    t = im[i]; im[i] = im[j]; im[j] = t
                }
            }
            var size = 2
            while (size <= n) {
                val half = size / 2
                val step = n / size
                var start = 0
                while (start < n) {
                    var k = 0
                    for (j in start until start + half) {
                        val l = j + half
                        val c = cosT[k]
                        val s = if (inverse) sinT[k] else -sinT[k]
                        val tre = re[l] * c - im[l] * s
                        val tim = re[l] * s + im[l] * c
                        re[l] = re[j] - tre; im[l] = im[j] - tim
                        re[j] += tre; im[j] += tim
                        k += step
                    }
                    start += size
                }
                size *= 2
            }
            if (inverse) for (i in 0 until n) { re[i] /= n; im[i] /= n }
        }
    }

    private val ffts = HashMap<Int, Fft>()

    fun fft(n: Int): Fft = synchronized(ffts) { ffts.getOrPut(n) { Fft(n) } }

    // -------------------------------------------------------------- biquads

    enum class FilterType(val key: String) { HighPass("highpass"), Peaking("peaking"), HighShelf("highshelf") }

    /** Normalised (a0 = 1) RBJ cookbook coefficients. */
    data class Biquad(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double)

    fun biquad(type: FilterType, f0: Double, sr: Int, q: Double = SQRT1_2, gainDb: Double = 0.0): Biquad {
        val w = TAU * f0 / sr
        val cw = cos(w)
        val alpha = sin(w) / (2 * q)
        val a = 10.0.pow(gainDb / 40)
        val b0: Double; val b1: Double; val b2: Double; val a0: Double; val a1: Double; val a2: Double
        when (type) {
            FilterType.HighPass -> {
                b0 = (1 + cw) / 2; b1 = -(1 + cw); b2 = (1 + cw) / 2
                a0 = 1 + alpha; a1 = -2 * cw; a2 = 1 - alpha
            }
            FilterType.Peaking -> {
                b0 = 1 + alpha * a; b1 = -2 * cw; b2 = 1 - alpha * a
                a0 = 1 + alpha / a; a1 = -2 * cw; a2 = 1 - alpha / a
            }
            FilterType.HighShelf -> {
                val k = 2 * sqrt(a) * alpha
                b0 = a * ((a + 1) + (a - 1) * cw + k)
                b1 = -2 * a * ((a - 1) + (a + 1) * cw)
                b2 = a * ((a + 1) + (a - 1) * cw - k)
                a0 = (a + 1) - (a - 1) * cw + k
                a1 = 2 * ((a - 1) - (a + 1) * cw)
                a2 = (a + 1) - (a - 1) * cw - k
            }
        }
        return Biquad(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
    }

    /** Runs one filter over a signal (transposed direct form II). In place by default. */
    fun filter(x: FloatArray, c: Biquad, out: FloatArray = x): FloatArray {
        var z1 = 0.0
        var z2 = 0.0
        for (i in x.indices) {
            val v = x[i].toDouble()
            val y = c.b0 * v + z1
            z1 = c.b1 * v - c.a1 * y + z2
            z2 = c.b2 * v - c.a2 * y
            out[i] = y.toFloat()
        }
        return out
    }

    // ------------------------------------------------------------ measuring

    /** Frame levels in dBFS (RMS of the channel average), one per [seconds]. */
    fun frameLevels(channels: Array<FloatArray>, sr: Int, seconds: Double = 0.05): FloatArray {
        val size = max(1, (sr * seconds).roundToInt())
        val n = channels[0].size
        val count = ceil(n.toDouble() / size).toInt()
        val out = FloatArray(count)
        val cn = channels.size
        for (f in 0 until count) {
            var sum = 0.0
            val end = min(n, (f + 1) * size)
            for (i in f * size until end) {
                var v = 0.0
                for (ch in channels) v += ch[i]
                v /= cn
                sum += v * v
            }
            out[f] = db(sqrt(sum / max(1, end - f * size))).toFloat()
        }
        return out
    }

    fun percentile(values: FloatArray, p: Double): Float {
        if (values.isEmpty()) return Float.NEGATIVE_INFINITY
        val sorted = values.copyOf().also { it.sort() }
        val i = clamp(floor(p * (sorted.size - 1)), 0.0, (sorted.size - 1).toDouble()).toInt()
        return sorted[i]
    }

    fun peak(channels: Array<FloatArray>): Double {
        var m = 0f
        for (ch in channels) for (v in ch) { val a = abs(v); if (a > m) m = a }
        return m.toDouble()
    }

    /**
     * Integrated loudness, ITU-R BS.1770 (K-weighting, 400 ms blocks every 100 ms, gates at
     * -70 LUFS and -10 LU). A mono recording is measured as heard from two speakers. Streams the
     * K-weighted signal instead of keeping filtered copies.
     */
    fun loudness(channels: Array<FloatArray>, sr: Int): Double {
        val shelf = biquad(FilterType.HighShelf, 1681.97, sr, q = 0.7071752, gainDb = 3.99984)
        val hp = biquad(FilterType.HighPass, 38.1355, sr, q = 0.5003271)
        val block = (0.4 * sr).roundToInt()
        val step = (0.1 * sr).roundToInt()
        val n = channels[0].size
        if (n < block) return Double.NEGATIVE_INFINITY
        val blocks = (n - block) / step + 1
        val power = DoubleArray(blocks)
        val startSum = DoubleArray(blocks)
        val endSum = DoubleArray(blocks)
        for (ch in channels) {
            var z1 = 0.0; var z2 = 0.0; var w1 = 0.0; var w2 = 0.0
            var acc = 0.0
            for (i in 0..n) {
                // acc = sum of squares of the first i K-weighted samples.
                if (i % step == 0 && i / step < blocks) startSum[i / step] = acc
                if (i >= block && (i - block) % step == 0 && (i - block) / step < blocks) endSum[(i - block) / step] = acc
                if (i == n) break
                val v = ch[i].toDouble()
                val y1 = shelf.b0 * v + z1
                z1 = shelf.b1 * v - shelf.a1 * y1 + z2
                z2 = shelf.b2 * v - shelf.a2 * y1
                val s1 = y1.toFloat().toDouble()
                val y2 = hp.b0 * s1 + w1
                w1 = hp.b1 * s1 - hp.a1 * y2 + w2
                w2 = hp.b2 * s1 - hp.a2 * y2
                val k = y2.toFloat().toDouble()
                acc += k * k
            }
            for (b in 0 until blocks) power[b] += (endSum[b] - startSum[b]) / block
        }
        val weight = if (channels.size == 1) 2.0 else 1.0
        fun lufs(p: Double) = -0.691 + 10 * log10(max(p * weight, 1e-20))
        val loud = power.filter { lufs(it) > -70 }
        if (loud.isEmpty()) return Double.NEGATIVE_INFINITY
        val relative = lufs(loud.sum() / loud.size) - 10
        val kept = loud.filter { lufs(it) > relative }
        if (kept.isEmpty()) return lufs(loud.sum() / loud.size)
        return lufs(kept.sum() / kept.size)
    }

    /** A waveform outline: [count] peak values between 0 and 1 (3 decimals). */
    fun peaks(channels: Array<FloatArray>, count: Int = 160): List<Double> {
        val n = channels[0].size
        val out = DoubleArray(count)
        val size = n.toDouble() / count
        for (b in 0 until count) {
            var m = 0f
            val end = min(n, floor((b + 1) * size).toInt())
            for (i in floor(b * size).toInt() until end) {
                for (ch in channels) { val a = abs(ch[i]); if (a > m) m = a }
            }
            out[b] = m.toDouble()
        }
        val top = max(out.maxOrNull() ?: 0.0, 1e-9)
        return out.map { Math.round((it / top) * 1000) / 1000.0 }
    }

    // ------------------------------------------------------- noise reduction

    class DenoiseResult(
        val channels: Array<FloatArray>,
        val noise: DoubleArray,
        val spectrum: DoubleArray,
        val binHz: Double,
        val snrDb: Double,
        val maxReductionDb: Double,
        val reducedDb: Double,
    )

    /**
     * Lowers steady background noise. Works IN PLACE on [channels] (returned in the result).
     * [strength] scales the most it may take away (1 = up to 12 dB).
     */
    fun denoise(
        channels: Array<FloatArray>,
        sr: Int,
        strength: Double = 1.0,
        onProgress: (Double) -> Unit = {},
    ): DenoiseResult {
        val bigN = if (sr > 32000) 2048 else 1024
        val hop = bigN / 4
        val bins = bigN / 2 + 1
        val fft = fft(bigN)
        val n = channels[0].size
        val cn = channels.size
        val win = FloatArray(bigN) { sqrt(0.5 - 0.5 * cos(TAU * it / bigN)).toFloat() }
        val frames = ceil((n + bigN).toDouble() / hop).toInt()
        fun at(f: Int) = f * hop - bigN

        val re = DoubleArray(bigN)
        val im = DoubleArray(bigN)
        fun loadMix(f: Int) {
            val s = at(f)
            for (i in 0 until bigN) {
                val j = s + i
                var v = 0.0
                if (j in 0 until n) { for (ch in channels) v += ch[j]; v /= cn }
                re[i] = v * win[i]
                im[i] = 0.0
            }
            fft.transform(re, im)
        }

        // 1. Learn the noise from the quietest tenth of the recording.
        val energy = DoubleArray(frames)
        for (f in 0 until frames) {
            val s = max(0, at(f))
            val e = min(n, at(f) + bigN)
            var sum = 0.0
            for (j in s until e) {
                var v = 0.0
                for (ch in channels) v += ch[j]
                v /= cn
                sum += v * v
            }
            energy[f] = sum / bigN
        }
        val order = (0 until frames).filter { at(it) >= 0 && at(it) + bigN <= n }.sortedBy { energy[it] }
        val quiet = order.take(max(8, floor(order.size * 0.1).toInt()))
        val noise = DoubleArray(bins)
        for (f in quiet) {
            loadMix(f)
            for (k in 0 until bins) noise[k] += re[k] * re[k] + im[k] * im[k]
        }
        for (k in 0 until bins) noise[k] /= max(1, quiet.size)

        fun mean(list: List<Int>) = list.sumOf { energy[it] } / max(1, list.size)
        val quietLevel = mean(quiet)
        val loudLevel = mean(order.drop(floor(order.size * 0.5).toInt()))
        val snrDb = 10 * log10(max(loudLevel, 1e-20) / max(quietLevel, 1e-20))
        // A clean recording is barely touched; a noisy one gets up to 12 dB.
        val maxReductionDb = clamp(12 - (snrDb - 10) * (8.0 / 20), 4.0, 12.0) * clamp(strength, 0.0, 1.5)
        val floorGain = fromDb(-maxReductionDb)
        val over = 1 + (maxReductionDb - 4) / 8

        // 2. Shape each frame by a smoothed Wiener-style gain, overlap-adding into a ring so the
        //    finished samples can be written back over the input.
        val acc = Array(cn) { FloatArray(bigN) }
        val gain = DoubleArray(bins)
        val smooth = DoubleArray(bins) { 1.0 }
        val raw = DoubleArray(bins)
        val spectrum = DoubleArray(bins)
        val stereo = cn > 1
        val r2 = if (stereo) DoubleArray(bigN) else null
        val i2 = if (stereo) DoubleArray(bigN) else null

        for (f in 0 until frames) {
            loadMix(f)
            for (k in 0 until bins) {
                val p = re[k] * re[k] + im[k] * im[k]
                raw[k] = if (p > 0) max((p - over * noise[k]) / p, floorGain) else floorGain
            }
            for (k in 0 until bins) {
                // Across frequency: three bins. Across time: opens at once, closes gently.
                val g = (raw[max(0, k - 1)] + 2 * raw[k] + raw[min(bins - 1, k + 1)]) / 4
                smooth[k] = if (g >= smooth[k]) g else 0.55 * smooth[k] + 0.45 * g
                gain[k] = smooth[k]
                spectrum[k] += (re[k] * re[k] + im[k] * im[k]) * gain[k] * gain[k]
            }
            val s = at(f)
            for (c in 0 until cn) {
                var rr = re
                var ii = im
                if (stereo) {
                    rr = r2!!; ii = i2!!
                    val ch = channels[c]
                    for (i in 0 until bigN) {
                        val j = s + i
                        rr[i] = (if (j in 0 until n) ch[j].toDouble() else 0.0) * win[i]
                        ii[i] = 0.0
                    }
                    fft.transform(rr, ii)
                }
                for (k in 0 until bins) {
                    rr[k] *= gain[k]; ii[k] *= gain[k]
                    if (k > 0 && k < bigN / 2) { rr[bigN - k] = rr[k]; ii[bigN - k] = -ii[k] }
                }
                fft.transform(rr, ii, inverse = true)
                val ring = acc[c]
                for (i in 0 until bigN) {
                    val j = s + i
                    // sqrt-Hann squared at 75% overlap sums to 2.
                    if (j in 0 until n) ring[j % bigN] += (rr[i] * win[i] * 0.5).toFloat()
                }
            }
            // Samples before the next frame's start are final, and no later frame reads them.
            for (c in 0 until cn) {
                val ring = acc[c]
                val ch = channels[c]
                for (j in s until s + hop) {
                    if (j in 0 until n) {
                        val slot = j % bigN
                        ch[j] = ring[slot]
                        ring[slot] = 0f
                    }
                }
            }
            if (f % 512 == 0) onProgress(f.toDouble() / frames)
        }
        onProgress(1.0)
        for (k in 0 until bins) spectrum[k] /= frames
        // How much the quietest moments actually came down.
        var after = 0.0
        for (f in quiet) {
            var sum = 0.0
            for (j in at(f) until at(f) + bigN) {
                var v = 0.0
                for (o in channels) v += o[j]
                v /= cn
                sum += v * v
            }
            after += sum / bigN
        }
        after /= max(1, quiet.size)
        val reducedDb = 10 * log10(max(quietLevel, 1e-20) / max(after, 1e-20))
        return DenoiseResult(channels, noise, spectrum, sr.toDouble() / bigN, snrDb, maxReductionDb, reducedDb)
    }

    // ----------------------------------------------------------------- tone

    data class EqMove(val type: FilterType, val freq: Double, val q: Double, val gainDb: Double)

    private fun bandDb(power: DoubleArray, binHz: Double, lo: Double, hi: Double): Double {
        var sum = 0.0
        var k = ceil(lo / binHz).toInt()
        val last = floor(hi / binHz).toInt()
        while (k <= last && k < power.size) { sum += power[k]; k += 1 }
        return 10 * log10(max(sum / (ln(hi / lo) / ln(2.0)), 1e-20))
    }

    /** Decides the EQ from the cleaned recording's own long-term spectrum. */
    fun chooseEq(spectrum: DoubleArray, noise: DoubleArray, binHz: Double, sr: Int): List<EqMove> {
        val top = min(14000.0, sr / 2.0 - 100)
        val lowMid = bandDb(spectrum, binHz, 200.0, 500.0)
        val mid = bandDb(spectrum, binHz, 500.0, 2000.0)
        val presence = bandDb(spectrum, binHz, 2000.0, 5000.0)
        val air = if (top > 8000) bandDb(spectrum, binHz, 8000.0, top) else Double.NEGATIVE_INFINITY
        val airNoise = if (top > 8000) bandDb(noise, binHz, 8000.0, top) else 0.0
        val moves = mutableListOf<EqMove>()
        val mud = lowMid - mid
        if (mud > 3) moves += EqMove(FilterType.Peaking, 300.0, 0.9, -min(3.0, (mud - 3) / 2))
        val dull = mid - presence
        if (dull > 6) moves += EqMove(FilterType.Peaking, 3200.0, 0.8, min(3.0, (dull - 6) / 2))
        // Air only when there is real treble above the hiss.
        if (presence - air > 10 && air - airNoise > 12) {
            moves += EqMove(FilterType.HighShelf, 9000.0, SQRT1_2, min(2.0, (presence - air - 10) / 4))
        }
        return moves.map { it.copy(gainDb = Math.round(it.gainDb * 10) / 10.0) }.filter { abs(it.gainDb) >= 0.5 }
    }

    // ------------------------------------------------------------- dynamics

    /** Gentle soft-knee compressor on the loudest moments. In place. Returns the average gain reduction (dB). */
    fun compress(
        channels: Array<FloatArray>,
        sr: Int,
        thresholdDb: Double,
        ratio: Double = 2.0,
        kneeDb: Double = 8.0,
        attack: Double = 0.015,
        release: Double = 0.25,
    ): Double {
        val n = channels[0].size
        val atk = exp(-1 / (attack * sr))
        val rel = exp(-1 / (release * sr))
        val det = exp(-1 / (0.01 * sr))
        var env = 0.0; var gr = 0.0; var total = 0.0; var counted = 0
        for (i in 0 until n) {
            var v = 0.0
            for (ch in channels) { val x = ch[i].toDouble(); v = max(v, x * x) }
            env = det * env + (1 - det) * v
            val level = 10 * log10(env + 1e-20)
            val over = level - thresholdDb
            var want = 0.0
            if (over >= kneeDb / 2) want = over * (1 - 1 / ratio)
            else if (over > -kneeDb / 2) want = ((over + kneeDb / 2).pow(2) / (2 * kneeDb)) * (1 - 1 / ratio)
            gr = if (want > gr) atk * gr + (1 - atk) * want else rel * gr + (1 - rel) * want
            val g = fromDb(-gr)
            for (ch in channels) ch[i] = (ch[i] * g).toFloat()
            if (level > -60) { total += gr; counted += 1 }
        }
        return if (counted > 0) total / counted else 0.0
    }

    /**
     * Look-ahead peak limiter: nothing goes over [ceilingDb]. In place, streaming (O(lookahead)
     * memory). Returns the most it reduced, in dB.
     */
    fun limit(
        channels: Array<FloatArray>,
        sr: Int,
        ceilingDb: Double = -1.0,
        lookahead: Double = 0.005,
        release: Double = 0.08,
    ): Double {
        val n = channels[0].size
        if (n == 0) return 0.0
        val l = max(1, (lookahead * sr).roundToInt())
        val ceiling = fromDb(ceilingDb)
        val rel = 1 - exp(-1 / (release * sr))

        // need[j] for the last l+1 samples, and a monotonic deque of indices (window minimum).
        val cap = l + 2
        val needRing = FloatArray(cap)
        val dq = IntArray(cap)
        var head = 0
        var size = 0
        fun needAt(j: Int) = needRing[j % cap]

        // Smoothing state (initialised from ahead[0]).
        val hist = FloatArray(l)
        var sum = 0.0
        var g = 0.0
        var deepest = 1.0

        fun emit(i: Int, ahead: Float) {
            if (i == 0) {
                hist.fill(ahead)
                sum = l * ahead.toDouble()
                g = ahead.toDouble()
            }
            sum += ahead - hist[i % l]
            hist[i % l] = ahead
            val target = min(sum / l, 1.0)
            g = if (target < g) target else g + (target - g) * rel
            if (g < deepest) deepest = g
            for (ch in channels) ch[i] = (ch[i] * g).toFloat()
        }

        fun windowMin(i: Int): Float {
            while (size > 0 && dq[head] < i) { head = (head + 1) % cap; size -= 1 }
            return needAt(dq[head])
        }

        for (j in 0 until n) {
            var m = 0.0
            for (ch in channels) m = max(m, abs(ch[j].toDouble()))
            val need = (if (m > ceiling) ceiling / m else 1.0).toFloat()
            needRing[j % cap] = need
            while (size > 0 && needAt(dq[(head + size - 1) % cap]) >= need) size -= 1
            dq[(head + size) % cap] = j
            size += 1
            val i = j - l
            if (i >= 0) emit(i, windowMin(i))
        }
        for (i in max(0, n - l) until n) emit(i, windowMin(i))
        return -db(deepest)
    }

    // ---------------------------------------------------------------- silence

    data class Bounds(val start: Int, val end: Int)

    /** Where the music starts and ends, in samples. */
    fun musicBounds(channels: Array<FloatArray>, sr: Int): Bounds {
        val win = 0.05
        val levels = frameLevels(channels, sr, win)
        val loud = percentile(levels, 0.9)
        val floorLevel = percentile(levels, 0.1)
        // Just above the room's own noise, but never so high that a quiet intro counts as silence.
        val threshold = maxOf(loud - 30f, min(floorLevel + 6f, loud - 22f), -60f)
        val run = 4
        fun isOn(f: Int): Boolean {
            for (k in 0 until run) {
                val idx = f + k
                if (idx < 0 || idx >= levels.size || !(levels[idx] > threshold)) return false
            }
            return true
        }
        var first = 0
        while (first < levels.size - run && !isOn(first)) first += 1
        var last = levels.size - 1
        while (last > run && !isOn(last - run + 1)) last -= 1
        val size = (win * sr).roundToInt()
        val pad = (0.25 * sr).roundToInt()
        val n = channels[0].size
        val start = max(0, first * size - pad)
        val end = min(n, (last + 1) * size + pad)
        if (end - start < sr) return Bounds(0, n)
        return Bounds(start, end)
    }

    private fun fade(channels: Array<FloatArray>, sr: Int) {
        val len = min((0.02 * sr).roundToInt(), channels[0].size / 4)
        if (len <= 0) return
        for (ch in channels) {
            for (i in 0 until len) {
                val g = i.toFloat() / len
                ch[i] *= g
                ch[ch.size - 1 - i] *= g
            }
        }
    }

    // ------------------------------------------------------------- the chain

    class CleanResult(val channels: Array<FloatArray>, val report: CleanReport)

    /**
     * Cleans a recording. [channels] are modified in place (and may be replaced by trimmed
     * copies). Throws [SilentRecordingException] when there is nothing to hear.
     * [onProgress] receives (stage, 0..1).
     */
    fun clean(
        channels: Array<FloatArray>,
        sr: Int,
        strength: Double = 1.0,
        onProgress: (String, Double) -> Unit = { _, _ -> },
    ): CleanResult {
        fun stage(name: String, from: Double, to: Double): (Double) -> Unit = { p -> onProgress(name, from + (to - from) * p) }

        onProgress("Listening", 0.0)
        val levels = frameLevels(channels, sr)
        val loudFrames = percentile(levels, 0.9)
        val peakBefore = peak(channels)
        if (loudFrames < -58 || peakBefore < fromDb(-50.0)) throw SilentRecordingException()
        val loudnessBefore = round(loudness(channels, sr))
        val noiseFloorBefore = round(percentile(levels, 0.1).toDouble())
        val peakBeforeDb = round(db(peakBefore))
        val clipped = peakBefore > 0.999

        // 1. Rumble.
        val hp = biquad(FilterType.HighPass, 50.0, sr, q = SQRT1_2)
        for (ch in channels) filter(ch, hp)

        // 2. Noise.
        val cleaned = denoise(channels, sr, strength, stage("Reducing background noise", 0.05, 0.8))
        var out = cleaned.channels

        // 3. Tone.
        onProgress("Balancing the tone", 0.82)
        val eq = chooseEq(cleaned.spectrum, cleaned.noise, cleaned.binHz, sr)
        for (move in eq) {
            val c = biquad(move.type, move.freq, sr, q = move.q, gainDb = move.gainDb)
            for (ch in out) filter(ch, c)
        }

        // 4. Silence at the ends.
        onProgress("Trimming silence", 0.86)
        val total = out[0].size
        val bounds = musicBounds(out, sr)
        if (bounds.start > 0 || bounds.end < total) {
            // Replace each channel in the caller's array too, so the untrimmed copy can be freed.
            for (c in out.indices) {
                val trimmed = out[c].copyOfRange(bounds.start, bounds.end)
                out[c] = trimmed
                if (c < channels.size) channels[c] = trimmed
            }
        }

        // 5. Gentle compression on the loudest moments only.
        onProgress("Evening out the loudness", 0.9)
        val after = frameLevels(out, sr)
        val compressionDb = round(compress(out, sr, thresholdDb = percentile(after, 0.9) - 4.0), 1)

        // 6. Loudness, with a ceiling the limiter keeps.
        val measured = loudness(out, sr)
        var gainDb = if (measured.isFinite()) TARGET_LUFS - measured else 0.0
        gainDb = min(gainDb, 20.0)
        val peakDb = db(peak(out))
        val ceilingDb = -1.5
        val maxLimitDb = 4.0
        if (peakDb + gainDb > ceilingDb + maxLimitDb) gainDb = ceilingDb + maxLimitDb - peakDb
        val g = fromDb(gainDb).toFloat()
        for (ch in out) for (i in ch.indices) ch[i] *= g
        val limitedDb = round(limit(out, sr, ceilingDb = ceilingDb), 1)
        fade(out, sr)

        val report = CleanReport(
            version = 1,
            sampleRate = sr,
            channels = out.size,
            loudnessBeforeLufs = loudnessBefore,
            noiseFloorBeforeDb = noiseFloorBefore,
            peakBeforeDb = peakBeforeDb,
            clipped = clipped,
            highPassHz = 50,
            maxNoiseReductionDb = round(cleaned.maxReductionDb),
            noiseReducedDb = round(cleaned.reducedDb),
            snrDb = round(cleaned.snrDb),
            eq = eq.map { EqReport(it.type.key, it.freq, it.gainDb) },
            trimmedStartS = round(bounds.start.toDouble() / sr, 2),
            trimmedEndS = round((total - bounds.end).toDouble() / sr, 2),
            compressionDb = compressionDb,
            gainDb = round(gainDb, 1),
            limitedDb = limitedDb,
            loudnessAfterLufs = round(loudness(out, sr)),
            durationMs = Math.round(out[0].size.toDouble() / sr * 1000),
        )
        onProgress("Done", 1.0)
        return CleanResult(out, report)
    }

    /** Phones often record the same sound on both channels: keep one. */
    fun maybeMono(channels: Array<FloatArray>): Array<FloatArray> {
        if (channels.size < 2) return channels
        val a = channels[0]
        val b = channels[1]
        var ab = 0.0; var aa = 0.0; var bb = 0.0
        var i = 0
        while (i < a.size) {
            ab += a[i].toDouble() * b[i]; aa += a[i].toDouble() * a[i]; bb += b[i].toDouble() * b[i]
            i += 7
        }
        val denom = sqrt(aa * bb).let { if (it == 0.0) 1e-20 else it }
        val corr = ab / denom
        if (corr < 0.97) return arrayOf(a, b)
        return arrayOf(FloatArray(a.size) { (a[it] + b[it]) / 2 })
    }

    /** JS-style round to [places]; null for non-finite values. */
    fun round(x: Double, places: Int = 1): Double? {
        if (!x.isFinite()) return null
        val k = 10.0.pow(places)
        return Math.round(x * k) / k
    }
}

/** Thrown by [Dsp.clean] when the recording has nothing to hear (code "silent"). */
class SilentRecordingException : Exception("We couldn't hear anything in this recording")

/** One EQ move, as reported to the server. */
@Serializable
data class EqReport(
    val type: String,
    val freq: Double,
    @SerialName("gain_db") val gainDb: Double,
)

/** What cleaning did (sent as the recording's `processing` JSON, same keys as the web). */
@Serializable
data class CleanReport(
    val version: Int = 1,
    @SerialName("sample_rate") val sampleRate: Int = 48000,
    val channels: Int = 1,
    @SerialName("loudness_before_lufs") val loudnessBeforeLufs: Double? = null,
    @SerialName("noise_floor_before_db") val noiseFloorBeforeDb: Double? = null,
    @SerialName("peak_before_db") val peakBeforeDb: Double? = null,
    val clipped: Boolean = false,
    @SerialName("high_pass_hz") val highPassHz: Int = 50,
    @SerialName("max_noise_reduction_db") val maxNoiseReductionDb: Double? = null,
    @SerialName("noise_reduced_db") val noiseReducedDb: Double? = null,
    @SerialName("snr_db") val snrDb: Double? = null,
    val eq: List<EqReport> = emptyList(),
    @SerialName("trimmed_start_s") val trimmedStartS: Double? = null,
    @SerialName("trimmed_end_s") val trimmedEndS: Double? = null,
    @SerialName("compression_db") val compressionDb: Double? = null,
    @SerialName("gain_db") val gainDb: Double? = null,
    @SerialName("limited_db") val limitedDb: Double? = null,
    @SerialName("loudness_after_lufs") val loudnessAfterLufs: Double? = null,
    @SerialName("duration_ms") val durationMs: Long = 0,
    @SerialName("original_duration_ms") val originalDurationMs: Long? = null,
)
