/* Runs the clean-up (dsp.js) off the main thread, so the screen keeps
 * animating while a five-minute recording is processed. */
import { clean, peaks } from "./dsp.js";

self.onmessage = (event) => {
  const { channels, sr } = event.data;
  try {
    const result = clean(channels, sr, {
      onProgress: (p) => self.postMessage({ type: "progress", ...p }),
    });
    self.postMessage({ type: "done", channels: result.channels, report: result.report,
                       peaks: peaks(result.channels) },
                     result.channels.map((c) => c.buffer));
  } catch (error) {
    self.postMessage({ type: "error", code: error.code || "failed", message: error.message });
  }
};
