/* The microphone side of Record.
 *
 * - Nothing listens until the listener presses Record: openMic() is only
 *   ever called from that press, and asks for permission then.
 * - The phone's voice processing (echo cancellation, noise suppression,
 *   automatic gain) is turned off. It is built for calls and pumps and
 *   muffles music; TuneMate cleans the recording itself afterwards.
 * - Leaving the app, a phone call taking the microphone, or the microphone
 *   going away pauses or stops the recording, and says why. It never goes
 *   on recording in the background.
 */

export class MicError extends Error {
  constructor(code, message) { super(message); this.code = code; }
}

const TYPES = [
  "audio/webm;codecs=opus", "audio/ogg;codecs=opus", "audio/mp4;codecs=mp4a.40.2",
  "audio/mp4", "audio/webm",
];

export function pickMime(Recorder = globalThis.MediaRecorder) {
  if (!Recorder?.isTypeSupported) return "";
  return TYPES.find((t) => { try { return Recorder.isTypeSupported(t); } catch { return false; } }) || "";
}

export function micSupported() {
  return Boolean(globalThis.navigator?.mediaDevices?.getUserMedia && globalThis.MediaRecorder);
}

/** Ask for the microphone. Throws MicError with a code the screen explains. */
export async function openMic(media = globalThis.navigator?.mediaDevices) {
  if (!media?.getUserMedia || !globalThis.MediaRecorder) {
    throw new MicError("unsupported", "Recording isn't supported in this browser");
  }
  try {
    return await media.getUserMedia({
      audio: { echoCancellation: false, noiseSuppression: false, autoGainControl: false,
               channelCount: { ideal: 2 } },
    });
  } catch (error) {
    const name = error?.name || "";
    if (name === "NotAllowedError" || name === "SecurityError" || name === "PermissionDeniedError") {
      throw new MicError("denied", "Microphone access was blocked");
    }
    if (name === "NotFoundError" || name === "OverconstrainedError" || name === "DevicesNotFoundError") {
      throw new MicError("no-mic", "No microphone was found");
    }
    if (name === "NotReadableError" || name === "AbortError" || name === "TrackStartError") {
      throw new MicError("busy", "The microphone is being used by something else, like a call");
    }
    throw new MicError("failed", "The microphone couldn't be started");
  }
}

/**
 * One recording session on an open microphone stream.
 * onLevel(0..1) feeds the live waveform; onInterrupt(reason) reports
 * "hidden" | "muted" | "ended" | "error"; onLimit() fires at maxMs.
 */
export function createRecorder(stream, { onLevel = () => {}, onInterrupt = () => {},
                                         maxMs = Infinity, onLimit = () => {} } = {}) {
  const mime = pickMime();
  const recorder = new MediaRecorder(stream, { ...(mime ? { mimeType: mime } : {}), audioBitsPerSecond: 128000 });
  const chunks = [];
  let activeMs = 0;
  let since = null;              // when the current stretch of recording began
  let raf = 0;
  let context = null;
  let analyser = null;
  let stopped = null;

  recorder.ondataavailable = (e) => { if (e.data && e.data.size) chunks.push(e.data); };
  recorder.onerror = () => onInterrupt("error");

  // Live level for the waveform.
  try {
    const Context = window.AudioContext || window.webkitAudioContext;
    context = new Context();
    const source = context.createMediaStreamSource(stream);
    analyser = context.createAnalyser();
    analyser.fftSize = 1024;
    analyser.smoothingTimeConstant = 0.3;
    source.connect(analyser);
  } catch { analyser = null; }
  const samples = analyser ? new Float32Array(analyser.fftSize) : null;

  const elapsed = () => activeMs + (since != null ? performance.now() - since : 0);
  const tick = () => {
    if (analyser && recorder.state === "recording") {
      analyser.getFloatTimeDomainData(samples);
      let sum = 0;
      for (let i = 0; i < samples.length; i += 1) sum += samples[i] * samples[i];
      const dbfs = 10 * Math.log10(sum / samples.length + 1e-12);
      // -54 dBFS (a quiet room) to -6 dBFS (loud), curved so the beat shows.
      onLevel(Math.max(0, Math.min(1, (dbfs + 54) / 48)) ** 1.6);
    } else onLevel(0);
    if (elapsed() >= maxMs && recorder.state === "recording") { onLimit(); return; }
    raf = requestAnimationFrame(tick);
  };

  const track = stream.getAudioTracks()[0];
  const onEnded = () => onInterrupt("ended");
  const onMute = () => { if (recorder.state === "recording") onInterrupt("muted"); };
  const onVisibility = () => {
    if (document.visibilityState === "hidden" && recorder.state === "recording") onInterrupt("hidden");
  };
  track?.addEventListener("ended", onEnded);
  track?.addEventListener("mute", onMute);
  document.addEventListener("visibilitychange", onVisibility);

  let released = false;
  const release = () => {
    if (released) return;
    released = true;
    cancelAnimationFrame(raf);
    track?.removeEventListener("ended", onEnded);
    track?.removeEventListener("mute", onMute);
    document.removeEventListener("visibilitychange", onVisibility);
    stream.getTracks().forEach((t) => t.stop());          // the microphone indicator goes off
    try { context?.close(); } catch { /* already closed */ }
  };

  return {
    mime: mime || "audio/webm",
    get state() { return recorder.state; },
    elapsed,
    start() {
      recorder.start(1000);
      since = performance.now();
      context?.resume?.();
      raf = requestAnimationFrame(tick);
    },
    pause() {
      if (recorder.state !== "recording") return;
      recorder.pause();
      activeMs += performance.now() - since;
      since = null;
    },
    resume() {
      if (recorder.state !== "paused") return;
      recorder.resume();
      since = performance.now();
    },
    /** Finish: resolves {blob, mime, durationMs}. Safe to call twice. */
    stop() {
      if (stopped) return stopped;
      stopped = new Promise((resolve) => {
        const finish = () => {
          release();
          const type = recorder.mimeType || mime || "audio/webm";
          resolve({ blob: new Blob(chunks, { type }), mime: type.split(";")[0], durationMs: Math.round(elapsed()) });
        };
        if (since != null) { activeMs += performance.now() - since; since = null; }
        if (recorder.state === "inactive") { finish(); return; }
        recorder.onstop = finish;
        try { recorder.stop(); } catch { finish(); }
      });
      return stopped;
    },
    /** Throw it all away. */
    discard() {
      chunks.length = 0;
      if (recorder.state !== "inactive") { recorder.onstop = null; try { recorder.stop(); } catch { /* fine */ } }
      release();
    },
  };
}
