/* Cleaning a song recorded with a phone's microphone.
 *
 * Everything here is plain arithmetic on Float32Array channels, so it runs in
 * a Web Worker (clean.worker.js) and in the tests alike. The chain, in order:
 *
 *  1. Rumble filter: a gentle 2nd-order high-pass at 50 Hz (handling noise,
 *     wind, traffic rumble). Bass notes sit above it and are kept.
 *  2. Background-noise reduction: a short-time spectral (Wiener-style)
 *     gain. The steady noise is learned from the quietest moments of the
 *     recording itself, and how far it is lowered depends on how noisy the
 *     recording is (at most 12 dB), with smoothing in time and frequency so
 *     it never turns "watery" or robotic.
 *  3. Tone: small, measured EQ moves only where the recording needs them
 *     (a muddy low-mid dip, a little presence, a little air), each at most
 *     3 dB.
 *  4. Leading and trailing silence trimmed, with short fades.
 *  5. Gentle compression (2:1, soft knee) on the loudest moments only.
 *  6. Loudness normalised to about -14 LUFS (ITU-R BS.1770), with a
 *     look-ahead peak limiter at -1 dBFS that may take at most a few dB.
 *
 * What this cannot do: one microphone hears the song and everything around
 * it mixed together. Steady noise (hiss, hum, fans, traffic) can be lowered;
 * people talking or other changing sounds over the music can't be removed
 * without harming the song, so they are left alone.
 */

const TAU = Math.PI * 2;
const db = (x) => 20 * Math.log10(Math.max(x, 1e-12));
const fromDb = (d) => 10 ** (d / 20);
const clamp = (x, lo, hi) => Math.min(hi, Math.max(lo, x));

/* ------------------------------------------------------------------ FFT */
const ffts = new Map();
export function fft(n) {
  if (ffts.has(n)) return ffts.get(n);
  const bits = Math.log2(n);
  const cos = new Float64Array(n / 2);
  const sin = new Float64Array(n / 2);
  for (let i = 0; i < n / 2; i += 1) { cos[i] = Math.cos(TAU * i / n); sin[i] = Math.sin(TAU * i / n); }
  const rev = new Uint32Array(n);
  for (let i = 0; i < n; i += 1) {
    let r = 0;
    for (let b = 0; b < bits; b += 1) r |= ((i >> b) & 1) << (bits - 1 - b);
    rev[i] = r;
  }
  const transform = (re, im, inverse = false) => {
    for (let i = 0; i < n; i += 1) {
      const j = rev[i];
      if (j > i) {
        let t = re[i]; re[i] = re[j]; re[j] = t;
        t = im[i]; im[i] = im[j]; im[j] = t;
      }
    }
    for (let size = 2; size <= n; size *= 2) {
      const half = size / 2;
      const step = n / size;
      for (let start = 0; start < n; start += size) {
        for (let j = start, k = 0; j < start + half; j += 1, k += step) {
          const l = j + half;
          const c = cos[k];
          const s = inverse ? sin[k] : -sin[k];
          const tre = re[l] * c - im[l] * s;
          const tim = re[l] * s + im[l] * c;
          re[l] = re[j] - tre; im[l] = im[j] - tim;
          re[j] += tre; im[j] += tim;
        }
      }
    }
    if (inverse) for (let i = 0; i < n; i += 1) { re[i] /= n; im[i] /= n; }
  };
  const made = { n, transform };
  ffts.set(n, made);
  return made;
}

/* -------------------------------------------------------------- biquads */
/** RBJ cookbook coefficients, normalised (a0 = 1). */
export function biquad(type, f0, sr, { q = Math.SQRT1_2, gainDb = 0 } = {}) {
  const w = TAU * f0 / sr;
  const cw = Math.cos(w);
  const alpha = Math.sin(w) / (2 * q);
  const A = 10 ** (gainDb / 40);
  let b0; let b1; let b2; let a0; let a1; let a2;
  if (type === "highpass") {
    b0 = (1 + cw) / 2; b1 = -(1 + cw); b2 = (1 + cw) / 2;
    a0 = 1 + alpha; a1 = -2 * cw; a2 = 1 - alpha;
  } else if (type === "peaking") {
    b0 = 1 + alpha * A; b1 = -2 * cw; b2 = 1 - alpha * A;
    a0 = 1 + alpha / A; a1 = -2 * cw; a2 = 1 - alpha / A;
  } else if (type === "highshelf") {
    const k = 2 * Math.sqrt(A) * alpha;
    b0 = A * ((A + 1) + (A - 1) * cw + k);
    b1 = -2 * A * ((A - 1) + (A + 1) * cw);
    b2 = A * ((A + 1) + (A - 1) * cw - k);
    a0 = (A + 1) - (A - 1) * cw + k;
    a1 = 2 * ((A - 1) - (A + 1) * cw);
    a2 = (A + 1) - (A - 1) * cw - k;
  } else {
    throw new Error(`unknown filter ${type}`);
  }
  return { b0: b0 / a0, b1: b1 / a0, b2: b2 / a0, a1: a1 / a0, a2: a2 / a0 };
}

/** Run one filter over a signal (transposed direct form II). */
export function filter(x, c, out = x) {
  let z1 = 0; let z2 = 0;
  for (let i = 0; i < x.length; i += 1) {
    const v = x[i];
    const y = c.b0 * v + z1;
    z1 = c.b1 * v - c.a1 * y + z2;
    z2 = c.b2 * v - c.a2 * y;
    out[i] = y;
  }
  return out;
}

/* ------------------------------------------------------------ measuring */
/** Frame levels in dBFS (RMS of the channel average), one per `seconds`. */
export function frameLevels(channels, sr, seconds = 0.05) {
  const size = Math.max(1, Math.round(sr * seconds));
  const n = channels[0].length;
  const count = Math.ceil(n / size);
  const out = new Float32Array(count);
  for (let f = 0; f < count; f += 1) {
    let sum = 0;
    const end = Math.min(n, (f + 1) * size);
    for (let i = f * size; i < end; i += 1) {
      let v = 0;
      for (const ch of channels) v += ch[i];
      v /= channels.length;
      sum += v * v;
    }
    out[f] = db(Math.sqrt(sum / Math.max(1, end - f * size)));
  }
  return out;
}

export function percentile(values, p) {
  const sorted = Float32Array.from(values).sort();
  if (!sorted.length) return -Infinity;
  return sorted[clamp(Math.floor(p * (sorted.length - 1)), 0, sorted.length - 1)];
}

export function peak(channels) {
  let m = 0;
  for (const ch of channels) {
    for (let i = 0; i < ch.length; i += 1) {
      const a = Math.abs(ch[i]);
      if (a > m) m = a;
    }
  }
  return m;
}

/** Integrated loudness, ITU-R BS.1770 (K-weighting, 400 ms blocks, gates
 *  at -70 LUFS and -10 LU). A mono recording is measured as heard from two
 *  speakers. */
export function loudness(channels, sr) {
  const shelf = biquad("highshelf", 1681.97, sr, { q: 0.7071752, gainDb: 3.99984 });
  const hp = biquad("highpass", 38.1355, sr, { q: 0.5003271 });
  const block = Math.round(0.4 * sr);
  const step = Math.round(0.1 * sr);
  const n = channels[0].length;
  if (n < block) return -Infinity;
  const blocks = Math.floor((n - block) / step) + 1;
  const power = new Float64Array(blocks);
  for (const ch of channels) {
    const k = filter(filter(ch, shelf, new Float32Array(n)), hp);
    // Running sums of squares make every block O(1).
    const sums = new Float64Array(n + 1);
    for (let i = 0; i < n; i += 1) sums[i + 1] = sums[i] + k[i] * k[i];
    for (let b = 0; b < blocks; b += 1) {
      const s = b * step;
      power[b] += (sums[s + block] - sums[s]) / block;
    }
  }
  const weight = channels.length === 1 ? 2 : 1;
  const lufs = (p) => -0.691 + 10 * Math.log10(Math.max(p * weight, 1e-20));
  const loud = [...power].filter((p) => lufs(p) > -70);
  if (!loud.length) return -Infinity;
  const relative = lufs(loud.reduce((a, b) => a + b, 0) / loud.length) - 10;
  const kept = loud.filter((p) => lufs(p) > relative);
  return lufs(kept.reduce((a, b) => a + b, 0) / kept.length);
}

/** A waveform outline: `count` peak values between 0 and 1. */
export function peaks(channels, count = 160) {
  const n = channels[0].length;
  const out = new Array(count).fill(0);
  const size = n / count;
  for (let b = 0; b < count; b += 1) {
    let m = 0;
    const end = Math.min(n, Math.floor((b + 1) * size));
    for (let i = Math.floor(b * size); i < end; i += 1) {
      for (const ch of channels) { const a = Math.abs(ch[i]); if (a > m) m = a; }
    }
    out[b] = m;
  }
  const top = Math.max(...out, 1e-9);
  return out.map((v) => Math.round((v / top) * 1000) / 1000);
}

/* ------------------------------------------------------- noise reduction */
/**
 * Lower steady background noise. Returns new channels and what was done.
 * `strength` scales the most it may take away (1 = up to 12 dB).
 */
export function denoise(channels, sr, { strength = 1, onProgress = () => {} } = {}) {
  const N = sr > 32000 ? 2048 : 1024;
  const hop = N / 4;
  const bins = N / 2 + 1;
  const { transform } = fft(N);
  const n = channels[0].length;
  const win = new Float32Array(N);              // sqrt-Hann: analysis and synthesis
  for (let i = 0; i < N; i += 1) win[i] = Math.sqrt(0.5 - 0.5 * Math.cos(TAU * i / N));
  const frames = Math.ceil((n + N) / hop);
  const at = (f) => f * hop - N;                // the first frame starts before the audio

  const re = new Float64Array(N);
  const im = new Float64Array(N);
  const loadMix = (f) => {
    const s = at(f);
    for (let i = 0; i < N; i += 1) {
      const j = s + i;
      let v = 0;
      if (j >= 0 && j < n) { for (const ch of channels) v += ch[j]; v /= channels.length; }
      re[i] = v * win[i];
      im[i] = 0;
    }
    transform(re, im);
  };

  // 1. Learn the noise from the quietest tenth of the recording.
  const energy = new Float64Array(frames);
  for (let f = 0; f < frames; f += 1) {
    const s = Math.max(0, at(f));
    const e = Math.min(n, at(f) + N);
    let sum = 0;
    for (let j = s; j < e; j += 1) {
      let v = 0;
      for (const ch of channels) v += ch[j];
      v /= channels.length;
      sum += v * v;
    }
    energy[f] = sum / N;
  }
  const order = [...energy.keys()].filter((f) => at(f) >= 0 && at(f) + N <= n)
    .sort((a, b) => energy[a] - energy[b]);
  const quiet = order.slice(0, Math.max(8, Math.floor(order.length * 0.1)));
  const noise = new Float64Array(bins);
  for (const f of quiet) {
    loadMix(f);
    for (let k = 0; k < bins; k += 1) noise[k] += re[k] * re[k] + im[k] * im[k];
  }
  for (let k = 0; k < bins; k += 1) noise[k] /= Math.max(1, quiet.length);

  const mean = (list) => list.reduce((a, f) => a + energy[f], 0) / Math.max(1, list.length);
  const quietLevel = mean(quiet);
  const loudLevel = mean(order.slice(Math.floor(order.length * 0.5)));
  const snrDb = 10 * Math.log10(Math.max(loudLevel, 1e-20) / Math.max(quietLevel, 1e-20));
  // A clean recording is barely touched; a noisy one gets up to 12 dB.
  const maxReductionDb = clamp(12 - (snrDb - 10) * (8 / 20), 4, 12) * clamp(strength, 0, 1.5);
  const floor = fromDb(-maxReductionDb);
  const over = 1 + (maxReductionDb - 4) / 8;      // 1 .. 2: how hard the noise estimate is leaned on

  // 2. Shape each frame by a smoothed Wiener-style gain.
  const out = channels.map(() => new Float32Array(n));
  const gain = new Float64Array(bins);
  const smooth = new Float64Array(bins).fill(1);
  const raw = new Float64Array(bins);
  const spectrum = new Float64Array(bins);         // average power after cleaning
  const stereo = channels.length > 1;
  const R2 = stereo ? new Float64Array(N) : null;
  const I2 = stereo ? new Float64Array(N) : null;

  for (let f = 0; f < frames; f += 1) {
    loadMix(f);
    for (let k = 0; k < bins; k += 1) {
      const p = re[k] * re[k] + im[k] * im[k];
      raw[k] = p > 0 ? Math.max((p - over * noise[k]) / p, floor) : floor;
    }
    for (let k = 0; k < bins; k += 1) {
      // Across frequency: three bins. Across time: opens at once (so
      // drum hits and consonants survive), closes gently.
      const g = (raw[Math.max(0, k - 1)] + 2 * raw[k] + raw[Math.min(bins - 1, k + 1)]) / 4;
      smooth[k] = g >= smooth[k] ? g : 0.55 * smooth[k] + 0.45 * g;
      gain[k] = smooth[k];
      spectrum[k] += (re[k] * re[k] + im[k] * im[k]) * gain[k] * gain[k];
    }
    const s = at(f);
    for (let c = 0; c < channels.length; c += 1) {
      let R = re; let I = im;
      if (stereo) {
        R = R2; I = I2;
        const ch = channels[c];
        for (let i = 0; i < N; i += 1) {
          const j = s + i;
          R[i] = (j >= 0 && j < n ? ch[j] : 0) * win[i];
          I[i] = 0;
        }
        transform(R, I);
      }
      for (let k = 0; k < bins; k += 1) {
        R[k] *= gain[k]; I[k] *= gain[k];
        if (k > 0 && k < N / 2) { R[N - k] = R[k]; I[N - k] = -I[k]; }
      }
      transform(R, I, true);
      const o = out[c];
      for (let i = 0; i < N; i += 1) {
        const j = s + i;
        if (j >= 0 && j < n) o[j] += R[i] * win[i] * 0.5;   // sqrt-Hann² at 75% overlap sums to 2
      }
    }
    if (f % 512 === 0) onProgress(f / frames);
  }
  onProgress(1);
  for (let k = 0; k < bins; k += 1) spectrum[k] /= frames;
  // How much the quietest moments actually came down.
  let after = 0;
  for (const f of quiet) {
    let sum = 0;
    for (let j = at(f); j < at(f) + N; j += 1) {
      let v = 0;
      for (const o of out) v += o[j];
      v /= out.length;
      sum += v * v;
    }
    after += sum / N;
  }
  after /= Math.max(1, quiet.length);
  const reducedDb = 10 * Math.log10(Math.max(quietLevel, 1e-20) / Math.max(after, 1e-20));
  return { channels: out, noise, spectrum, binHz: sr / N, snrDb, maxReductionDb, reducedDb };
}

/* ----------------------------------------------------------------- tone */
function bandDb(power, binHz, lo, hi) {
  let sum = 0;
  for (let k = Math.ceil(lo / binHz); k <= Math.floor(hi / binHz) && k < power.length; k += 1) sum += power[k];
  return 10 * Math.log10(Math.max(sum / Math.log2(hi / lo), 1e-20));   // per octave
}

/** Decide the EQ from the cleaned recording's own long-term spectrum. */
export function chooseEq(spectrum, noise, binHz, sr) {
  const top = Math.min(14000, sr / 2 - 100);
  const lowMid = bandDb(spectrum, binHz, 200, 500);
  const mid = bandDb(spectrum, binHz, 500, 2000);
  const presence = bandDb(spectrum, binHz, 2000, 5000);
  const air = top > 8000 ? bandDb(spectrum, binHz, 8000, top) : -Infinity;
  const airNoise = top > 8000 ? bandDb(noise, binHz, 8000, top) : 0;
  const moves = [];
  const mud = lowMid - mid;
  if (mud > 3) moves.push({ type: "peaking", freq: 300, q: 0.9, gainDb: -Math.min(3, (mud - 3) / 2) });
  const dull = mid - presence;
  if (dull > 6) moves.push({ type: "peaking", freq: 3200, q: 0.8, gainDb: Math.min(3, (dull - 6) / 2) });
  // Air only when there is real treble above the hiss, or it would bring the hiss back.
  if (presence - air > 10 && air - airNoise > 12) {
    moves.push({ type: "highshelf", freq: 9000, q: Math.SQRT1_2, gainDb: Math.min(2, (presence - air - 10) / 4) });
  }
  return moves.map((m) => ({ ...m, gainDb: Math.round(m.gainDb * 10) / 10 }))
    .filter((m) => Math.abs(m.gainDb) >= 0.5);
}

/* ------------------------------------------------------------- dynamics */
/** A gentle soft-knee compressor on the loudest moments. Returns the
 *  average gain reduction in dB. Works in place. */
export function compress(channels, sr, { thresholdDb, ratio = 2, kneeDb = 8,
                                          attack = 0.015, release = 0.25 } = {}) {
  const n = channels[0].length;
  const atk = Math.exp(-1 / (attack * sr));
  const rel = Math.exp(-1 / (release * sr));
  const det = Math.exp(-1 / (0.01 * sr));
  let env = 0; let gr = 0; let total = 0; let counted = 0;
  for (let i = 0; i < n; i += 1) {
    let v = 0;
    for (const ch of channels) v = Math.max(v, ch[i] * ch[i]);
    env = det * env + (1 - det) * v;
    const level = 10 * Math.log10(env + 1e-20);
    const over = level - thresholdDb;
    let want = 0;
    if (over >= kneeDb / 2) want = over * (1 - 1 / ratio);
    else if (over > -kneeDb / 2) want = ((over + kneeDb / 2) ** 2 / (2 * kneeDb)) * (1 - 1 / ratio);
    gr = want > gr ? atk * gr + (1 - atk) * want : rel * gr + (1 - rel) * want;
    const g = fromDb(-gr);
    for (const ch of channels) ch[i] *= g;
    if (level > -60) { total += gr; counted += 1; }
  }
  return counted ? total / counted : 0;
}

/** Look-ahead peak limiter: nothing goes over `ceilingDb`. In place.
 *  Returns the most it reduced, in dB. */
export function limit(channels, sr, { ceilingDb = -1, lookahead = 0.005, release = 0.08 } = {}) {
  const n = channels[0].length;
  const L = Math.max(1, Math.round(lookahead * sr));
  const ceiling = fromDb(ceilingDb);
  const need = new Float32Array(n);
  for (let i = 0; i < n; i += 1) {
    let m = 0;
    for (const ch of channels) m = Math.max(m, Math.abs(ch[i]));
    need[i] = m > ceiling ? ceiling / m : 1;
  }
  // The smallest gain needed anywhere in the next L samples (a monotonic deque).
  const ahead = new Float32Array(n);
  const dq = new Int32Array(n + 1);
  let head = 0; let tail = 0;
  for (let i = n - 1; i >= 0; i -= 1) {
    while (tail > head && need[dq[tail - 1]] >= need[i]) tail -= 1;
    dq[tail++] = i;
    while (dq[head] > i + L) head += 1;
    ahead[i] = need[dq[head]];
  }
  // Averaged over L samples: smooth, and never above what a peak inside the
  // window needs. Release is slower, so bass isn't distorted.
  const rel = 1 - Math.exp(-1 / (release * sr));
  // Before the first sample, assume the start's need, so an opening peak is
  // caught too.
  const hist = new Float32Array(L).fill(ahead[0]);
  let sum = L * ahead[0]; let g = ahead[0]; let deepest = 1;
  for (let i = 0; i < n; i += 1) {
    sum += ahead[i] - hist[i % L];
    hist[i % L] = ahead[i];
    const target = Math.min(sum / L, 1);
    g = target < g ? target : g + (target - g) * rel;
    if (g < deepest) deepest = g;
    for (const ch of channels) ch[i] *= g;
  }
  return -db(deepest);
}

/* ---------------------------------------------------------------- silence */
/** Where the music starts and ends, in samples. */
export function musicBounds(channels, sr) {
  const win = 0.05;
  const levels = frameLevels(channels, sr, win);
  const loud = percentile(levels, 0.9);
  const floor = percentile(levels, 0.1);
  // Just above the room's own noise, but never so high that a quiet intro
  // (more than 22 dB under the loud part) counts as silence.
  const threshold = Math.max(loud - 30, Math.min(floor + 6, loud - 22), -60);
  const run = 4;                                   // 200 ms above the threshold
  const isOn = (f) => {
    for (let k = 0; k < run; k += 1) if (!(levels[f + k] > threshold)) return false;
    return true;
  };
  let first = 0;
  while (first < levels.length - run && !isOn(first)) first += 1;
  let last = levels.length - 1;
  while (last > run && !isOn(last - run + 1)) last -= 1;
  const size = Math.round(win * sr);
  const pad = Math.round(0.25 * sr);
  const n = channels[0].length;
  const start = Math.max(0, first * size - pad);
  const end = Math.min(n, (last + 1) * size + pad);
  // Never trim a recording down to almost nothing.
  if (end - start < sr) return { start: 0, end: n };
  return { start, end };
}

function fade(channels, sr) {
  const len = Math.min(Math.round(0.02 * sr), Math.floor(channels[0].length / 4));
  for (const ch of channels) {
    for (let i = 0; i < len; i += 1) {
      const g = i / len;
      ch[i] *= g;
      ch[ch.length - 1 - i] *= g;
    }
  }
}

/* ------------------------------------------------------------- the chain */
export const TARGET_LUFS = -14;

/**
 * Clean a recording. `channels`: Float32Array per channel at `sr` (they are
 * filtered in place). Returns { channels, report }. Throws an error with
 * code "silent" when there is nothing to hear.
 */
export function clean(channels, sr, { onProgress = () => {}, strength = 1 } = {}) {
  const stage = (name, from, to) => (p) => onProgress({ stage: name, progress: from + (to - from) * p });
  const report = { version: 1, sample_rate: sr, channels: channels.length };

  onProgress({ stage: "Listening", progress: 0 });
  const levels = frameLevels(channels, sr);
  const loudFrames = percentile(levels, 0.9);
  if (loudFrames < -58 || peak(channels) < fromDb(-50)) {
    const error = new Error("We couldn't hear anything in this recording");
    error.code = "silent";
    throw error;
  }
  report.loudness_before_lufs = round(loudness(channels, sr));
  report.noise_floor_before_db = round(percentile(levels, 0.1));
  report.peak_before_db = round(db(peak(channels)));
  report.clipped = peak(channels) > 0.999;

  // 1. Rumble.
  const hp = biquad("highpass", 50, sr, { q: Math.SQRT1_2 });
  for (const ch of channels) filter(ch, hp);
  report.high_pass_hz = 50;

  // 2. Noise.
  const cleaned = denoise(channels, sr, { strength, onProgress: stage("Reducing background noise", 0.05, 0.8) });
  let out = cleaned.channels;
  report.max_noise_reduction_db = round(cleaned.maxReductionDb);
  report.noise_reduced_db = round(cleaned.reducedDb);
  report.snr_db = round(cleaned.snrDb);

  // 3. Tone.
  onProgress({ stage: "Balancing the tone", progress: 0.82 });
  const eq = chooseEq(cleaned.spectrum, cleaned.noise, cleaned.binHz, sr);
  for (const move of eq) {
    const c = biquad(move.type, move.freq, sr, { q: move.q, gainDb: move.gainDb });
    for (const ch of out) filter(ch, c);
  }
  report.eq = eq.map(({ type, freq, gainDb }) => ({ type, freq, gain_db: gainDb }));

  // 4. Silence at the ends.
  onProgress({ stage: "Trimming silence", progress: 0.86 });
  const total = out[0].length;
  const bounds = musicBounds(out, sr);
  if (bounds.start > 0 || bounds.end < total) out = out.map((ch) => ch.slice(bounds.start, bounds.end));
  report.trimmed_start_s = round(bounds.start / sr, 2);
  report.trimmed_end_s = round((total - bounds.end) / sr, 2);

  // 5. Gentle compression on the loudest moments only.
  onProgress({ stage: "Evening out the loudness", progress: 0.9 });
  const after = frameLevels(out, sr);
  report.compression_db = round(compress(out, sr, { thresholdDb: percentile(after, 0.9) - 4 }), 1);

  // 6. Loudness, with a ceiling the limiter keeps.
  const measured = loudness(out, sr);
  let gainDb = Number.isFinite(measured) ? TARGET_LUFS - measured : 0;
  gainDb = Math.min(gainDb, 20);                   // a very quiet take would mostly raise noise
  const peakDb = db(peak(out));
  // -1.5 dBFS leaves room for the small overshoot lossy encoding adds.
  const ceilingDb = -1.5;
  const maxLimitDb = 4;                            // the limiter may take at most this much
  if (peakDb + gainDb > ceilingDb + maxLimitDb) gainDb = ceilingDb + maxLimitDb - peakDb;
  const g = fromDb(gainDb);
  for (const ch of out) for (let i = 0; i < ch.length; i += 1) ch[i] *= g;
  report.gain_db = round(gainDb, 1);
  report.limited_db = round(limit(out, sr, { ceilingDb }), 1);
  fade(out, sr);

  report.loudness_after_lufs = round(loudness(out, sr));
  report.duration_ms = Math.round((out[0].length / sr) * 1000);
  onProgress({ stage: "Done", progress: 1 });
  return { channels: out, report };
}

/** Phones often record the same sound on both channels: keep one. */
export function maybeMono(channels) {
  if (channels.length < 2) return channels;
  const [a, b] = channels;
  let ab = 0; let aa = 0; let bb = 0;
  for (let i = 0; i < a.length; i += 7) { ab += a[i] * b[i]; aa += a[i] * a[i]; bb += b[i] * b[i]; }
  const corr = ab / Math.sqrt(aa * bb || 1e-20);
  if (corr < 0.97) return channels.slice(0, 2);
  const mono = new Float32Array(a.length);
  for (let i = 0; i < a.length; i += 1) mono[i] = (a[i] + b[i]) / 2;
  return [mono];
}

function round(x, places = 1) {
  if (!Number.isFinite(x)) return null;
  const k = 10 ** places;
  return Math.round(x * k) / k;
}
