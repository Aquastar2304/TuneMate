import { describe, expect, it } from "vitest";
import {
  TARGET_LUFS, clean, denoise, fft, limit, loudness, maybeMono, musicBounds, peak, peaks,
} from "./dsp.js";

/* A "song" on a phone: a bass line, a voice-range tone, an instrument
 * overtone and a bright high, coming and going like notes, with steady
 * hiss under all of it and quiet room noise before and after. */
const SR = 48000;
function rng(seed) {
  let s = seed >>> 0;
  return () => { s = (s * 1664525 + 1013904223) >>> 0; return s / 2 ** 32 - 0.5; };
}
function song({ seconds = 8, lead = 2, tail = 1.5, noiseDb = -38, seed = 1 } = {}) {
  const n = Math.round((lead + seconds + tail) * SR);
  const x = new Float32Array(n);
  const noise = rng(seed);
  const amp = 10 ** (noiseDb / 20) * Math.sqrt(12);       // uniform noise with that RMS
  for (let i = 0; i < n; i += 1) {
    const t = i / SR;
    let v = noise() * amp;
    if (t >= lead && t < lead + seconds) {
      const beat = 0.6 + 0.4 * Math.abs(Math.sin(Math.PI * (t - lead) * 2));   // notes every half second
      v += beat * (0.18 * Math.sin(2 * Math.PI * 110 * t) + 0.12 * Math.sin(2 * Math.PI * 440 * t)
                 + 0.06 * Math.sin(2 * Math.PI * 2000 * t) + 0.03 * Math.sin(2 * Math.PI * 9000 * t));
    }
    x[i] = v;
  }
  return x;
}
/** Level of one frequency in a stretch of signal (Goertzel), in dB. */
function tone(x, freq, from, to) {
  const k = 2 * Math.cos(2 * Math.PI * freq / SR);
  let s1 = 0; let s2 = 0;
  const a = Math.round(from * SR); const b = Math.round(to * SR);
  for (let i = a; i < b; i += 1) { const s = x[i] + k * s1 - s2; s2 = s1; s1 = s; }
  const power = s1 * s1 + s2 * s2 - k * s1 * s2;
  return 10 * Math.log10(power / (b - a) ** 2);
}
const rms = (x, from, to) => {
  let sum = 0; const a = Math.round(from * SR); const b = Math.round(to * SR);
  for (let i = a; i < b; i += 1) sum += x[i] * x[i];
  return 10 * Math.log10(sum / (b - a));
};

describe("the FFT", () => {
  it("gives back what went in", () => {
    const { transform } = fft(1024);
    const re = Float64Array.from({ length: 1024 }, (_, i) => Math.sin(i / 7) + (i % 13) / 13);
    const im = new Float64Array(1024);
    const before = Float64Array.from(re);
    transform(re, im);
    transform(re, im, true);
    for (let i = 0; i < 1024; i += 1) expect(Math.abs(re[i] - before[i])).toBeLessThan(1e-9);
  });
});

describe("loudness (ITU-R BS.1770)", () => {
  it("measures a 1 kHz tone at -20 dBFS peak as about -20 LUFS (mono heard on two speakers)", () => {
    const x = Float32Array.from({ length: SR * 3 }, (_, i) => 0.1 * Math.sin(2 * Math.PI * 1000 * i / SR));
    expect(Math.abs(loudness([x], SR) - -20)).toBeLessThan(0.6);
  });
  it("calls silence -Infinity", () => {
    expect(loudness([new Float32Array(SR * 2)], SR)).toBe(-Infinity);
  });
});

describe("background noise reduction", () => {
  const x = song();
  const { channels: [y], maxReductionDb } = denoise([Float32Array.from(x)], SR);

  it("lowers the noise where there is no music", () => {
    const before = rms(x, 0.3, 1.7);
    const after = rms(y, 0.3, 1.7);
    expect(before - after).toBeGreaterThan(6);
    expect(before - after).toBeLessThanOrEqual(maxReductionDb + 1.5);    // never more than it allows itself
  });

  it("leaves the bass, the voice range and the highs of the song alone", () => {
    for (const freq of [110, 440, 2000, 9000]) {
      const change = tone(y, freq, 3, 9) - tone(x, freq, 3, 9);
      expect(Math.abs(change), `${freq} Hz changed by ${change.toFixed(2)} dB`).toBeLessThan(1.5);
    }
  });

  it("hardly touches a recording that is already clean", () => {
    const quiet = song({ noiseDb: -75, seed: 3 });
    const out = denoise([Float32Array.from(quiet)], SR);
    expect(out.maxReductionDb).toBeLessThanOrEqual(4.01);
    expect(Math.abs(tone(out.channels[0], 440, 3, 9) - tone(quiet, 440, 3, 9))).toBeLessThan(0.5);
  });
});

describe("the whole clean-up", () => {
  const x = song({ noiseDb: -34 });
  const { channels: [y], report } = clean([Float32Array.from(x)], SR);

  it("trims the silence before and after the music, keeping a little air", () => {
    expect(report.trimmed_start_s).toBeGreaterThan(1.4);
    expect(report.trimmed_start_s).toBeLessThan(1.9);
    expect(report.trimmed_end_s).toBeGreaterThan(0.9);
    expect(y.length / SR).toBeGreaterThan(8);
    expect(y.length / SR).toBeLessThan(9);
  });

  it("brings it to streaming loudness without clipping", () => {
    expect(report.loudness_after_lufs).toBeGreaterThan(TARGET_LUFS - 1.5);
    expect(report.loudness_after_lufs).toBeLessThan(TARGET_LUFS + 1);
    expect(peak([y])).toBeLessThanOrEqual(10 ** (-1.5 / 20) + 1e-3);
    expect(report.limited_db).toBeLessThanOrEqual(4.5);
    expect(y.every(Number.isFinite)).toBe(true);
  });

  it("keeps the balance of the song (no tone moved more than the EQ allows)", () => {
    const shift = report.trimmed_start_s;
    for (const freq of [110, 440, 2000]) {
      const change = tone(y, freq, 3 - shift, 9 - shift) - tone(x, freq, 3, 9) - report.gain_db;
      expect(Math.abs(change), `${freq} Hz`).toBeLessThan(4.5);     // at most 3 dB EQ plus gentle compression
    }
    expect(report.eq.every((m) => Math.abs(m.gain_db) <= 3)).toBe(true);
    expect(report.compression_db).toBeLessThan(3);
  });

  it("says what it did", () => {
    expect(report.high_pass_hz).toBe(50);
    expect(report.noise_reduced_db).toBeGreaterThan(3);
    expect(report.duration_ms).toBe(Math.round((y.length / SR) * 1000));
  });

  it("refuses a recording with nothing in it", () => {
    const hush = song({ seconds: 0, lead: 2, tail: 1, noiseDb: -80 });
    expect(() => clean([hush], SR)).toThrow(expect.objectContaining({ code: "silent" }));
  });
});

describe("helpers", () => {
  it("never lets a peak through the limiter", () => {
    const x = Float32Array.from({ length: SR }, (_, i) => (i % 9000 === 50 ? 1.8 : 0.3 * Math.sin(i / 20)));
    limit([x], SR, { ceilingDb: -1 });
    expect(peak([x])).toBeLessThanOrEqual(10 ** (-1 / 20) + 1e-4);
  });
  it("keeps a whole recording that is music from end to end", () => {
    const x = song({ lead: 0, tail: 0, seconds: 3 });
    expect(musicBounds([x], SR)).toEqual({ start: 0, end: x.length });
  });
  it("folds identical stereo channels into one", () => {
    const a = song({ seconds: 1, lead: 0, tail: 0 });
    expect(maybeMono([a, Float32Array.from(a)]).length).toBe(1);
    expect(maybeMono([a, song({ seconds: 1, lead: 0, tail: 0, seed: 9 }).reverse()]).length).toBe(2);
  });
  it("draws a waveform outline between 0 and 1", () => {
    const outline = peaks([song({ seconds: 2, lead: 1, tail: 0 })], 30);
    expect(outline).toHaveLength(30);
    expect(Math.max(...outline)).toBe(1);
    expect(outline[0]).toBeLessThan(0.2);
  });
});
