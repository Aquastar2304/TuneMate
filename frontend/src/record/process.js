/* From what the microphone captured to the two versions the listener
 * compares: decode, keep the original, clean a copy, encode both.
 *
 * Memory matters on a phone, so only one full copy of the audio is alive at
 * a time: the original is encoded first, then its samples are handed to the
 * worker (transferred, not copied) to be cleaned.
 */
import { clean, maybeMono, peaks } from "./dsp.js";
import { canEncodeOpus, encode, encodeOpus } from "./encode.js";

export const SAMPLE_RATE = 48000;

export class ProcessError extends Error {
  constructor(code, message) { super(message); this.code = code; }
}

async function decode(blob) {
  const Offline = window.OfflineAudioContext || window.webkitOfflineAudioContext;
  if (!Offline) throw new ProcessError("unsupported", "This browser can't process audio");
  const context = new Offline(1, 1, SAMPLE_RATE);
  try {
    return await context.decodeAudioData(await blob.arrayBuffer());
  } catch {
    throw new ProcessError("decode", "This recording couldn't be read. Try recording again.");
  }
}

function inWorker(channels, sr, onProgress) {
  if (typeof Worker === "undefined") {
    // No module workers (tests, very old browsers): do it here instead.
    return Promise.resolve().then(() => {
      const result = clean(channels, sr, { onProgress });
      return { ...result, peaks: peaks(result.channels) };
    });
  }
  return new Promise((resolve, reject) => {
    const worker = new Worker(new URL("./clean.worker.js", import.meta.url), { type: "module" });
    worker.onmessage = ({ data }) => {
      if (data.type === "progress") { onProgress(data); return; }
      worker.terminate();
      if (data.type === "done") resolve(data);
      else reject(new ProcessError(data.code, data.message));
    };
    worker.onerror = (event) => {
      worker.terminate();
      reject(new ProcessError("failed", event.message || "Cleaning failed"));
    };
    worker.postMessage({ channels, sr }, channels.map((c) => c.buffer));
  });
}

/**
 * blob: the recorder's file. Returns
 * { original: {blob, mime}, cleaned: {blob, mime} | null, report,
 *   peaks: {original, cleaned}, durationMs, cleanedDurationMs }.
 * onProgress({stage, progress 0..1}) reports the whole run.
 */
export async function processRecording(blob, { maxBytes, onProgress = () => {} }) {
  onProgress({ stage: "Preparing", progress: 0.02 });
  const audio = await decode(blob);
  let channels = [];
  for (let c = 0; c < Math.min(2, audio.numberOfChannels); c += 1) channels.push(audio.getChannelData(c).slice());
  channels = maybeMono(channels);
  const durationMs = Math.round((channels[0].length / SAMPLE_RATE) * 1000);
  const originalPeaks = peaks(channels);

  // The original, as recorded. Re-wrapped as Ogg Opus where possible so it
  // knows its length and seeks properly; otherwise the recorder's own file.
  onProgress({ stage: "Keeping the original", progress: 0.06 });
  let original = { blob, mime: (blob.type || "audio/webm").split(";")[0] };
  if (!original.mime.includes("mp4") && await canEncodeOpus(channels.length)) {
    const ogg = await encodeOpus(channels, {
      onProgress: (p) => onProgress({ stage: "Keeping the original", progress: 0.06 + 0.1 * p }) });
    if (ogg.size <= maxBytes) original = { blob: ogg, mime: "audio/ogg" };
  }
  if (original.blob.size > maxBytes) {
    throw new ProcessError("too-big", "This recording is too large to save. Try a shorter one.");
  }

  // The cleaned copy (the worker works on the samples in place).
  const done = await inWorker(channels, SAMPLE_RATE, (p) => {
    onProgress({ stage: p.stage === "Done" ? "Finishing" : p.stage, progress: 0.18 + 0.67 * p.progress });
  });
  onProgress({ stage: "Finishing", progress: 0.86 });
  const cleanedBlob = await encode(done.channels, SAMPLE_RATE, {
    maxBytes, onProgress: (p) => onProgress({ stage: "Finishing", progress: 0.86 + 0.13 * p }) });
  onProgress({ stage: "Ready", progress: 1 });

  return {
    original,
    cleaned: cleanedBlob ? { blob: cleanedBlob, mime: cleanedBlob.type.split(";")[0] } : null,
    report: done.report,
    peaks: { original: originalPeaks, cleaned: done.peaks },
    durationMs,
    cleanedDurationMs: done.report.duration_ms,
  };
}
