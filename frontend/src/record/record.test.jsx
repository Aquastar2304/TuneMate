import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { act, cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";

/* The Record tab and Recorded Songs, with the microphone, the clean-up and
 * the server replaced by stand-ins. dsp.test.js covers the audio itself. */

const player = { playTracks: vi.fn(), toggle: vi.fn(), playing: false, track: null, shuffle: false, toggleShuffle: vi.fn() };
vi.mock("../player/PlayerProvider.jsx", () => ({ usePlayer: () => player }));

vi.mock("../api.js", async (importOriginal) => ({
  ...(await importOriginal()),
  api: {
    recordings: vi.fn(), createRecording: vi.fn(), uploadRecording: vi.fn(),
    editRecording: vi.fn(), deleteRecording: vi.fn(),
  },
}));

const mic = { getTracks: () => [{ stop: () => {} }] };
let fake = null;                     // the recorder the screen made
vi.mock("./recorder.js", async (importOriginal) => {
  const real = await importOriginal();
  return {
    ...real,
    micSupported: vi.fn(() => true),
    openMic: vi.fn(async () => mic),
    createRecorder: vi.fn((stream, events) => {
      let state = "inactive";
      fake = {
        events,
        get state() { return state; },
        elapsed: () => 65000,
        start: vi.fn(() => { state = "recording"; }),
        pause: vi.fn(() => { state = "paused"; }),
        resume: vi.fn(() => { state = "recording"; }),
        stop: vi.fn(async () => {
          state = "inactive";
          return { blob: new Blob(["x".repeat(4000)], { type: "audio/webm" }), mime: "audio/webm", durationMs: 65000 };
        }),
        discard: vi.fn(() => { state = "inactive"; }),
      };
      return fake;
    }),
  };
});

const report = { version: 1, noise_reduced_db: 8.2, high_pass_hz: 50, eq: [{ type: "peaking", freq: 3200, gain_db: 1.5 }],
                 compression_db: 1.1, loudness_after_lufs: -14.2, trimmed_start_s: 1.2, trimmed_end_s: 0.4,
                 duration_ms: 63400, clipped: false };
vi.mock("./process.js", async (importOriginal) => ({
  ...(await importOriginal()),
  processRecording: vi.fn(async (blob, { onProgress }) => {
    onProgress({ stage: "Reducing background noise", progress: 0.4 });
    return {
      original: { blob: new Blob(["o".repeat(3000)], { type: "audio/ogg" }), mime: "audio/ogg" },
      cleaned: { blob: new Blob(["c".repeat(2000)], { type: "audio/ogg" }), mime: "audio/ogg" },
      report, peaks: { original: [0.1, 0.9, 0.4], cleaned: [0.2, 1, 0.5] },
      durationMs: 65000, cleanedDurationMs: 63400,
    };
  }),
}));

import { api } from "../api.js";
import { MicError, openMic } from "./recorder.js";
import { processRecording } from "./process.js";
import { drafts, toTrack } from "./library.js";
import { oggCrc, oggOpus } from "./encode.js";
import { useHashRoute } from "../navigation.js";
import Record from "../screens/Record.jsx";
import RecordedSongs from "../screens/RecordedSongs.jsx";

const user = { id: 7 };
const limits = { items: [], used_bytes: 0, quota_bytes: 100 * 1024 * 1024, max_file_bytes: 16 * 1024 * 1024, max_minutes: 10 };

beforeEach(async () => {
  vi.clearAllMocks();
  fake = null;
  player.playing = false;
  await drafts.clear();
  api.recordings.mockResolvedValue(limits);
  window.history.replaceState(null, "", "/");
  window.URL.createObjectURL = vi.fn(() => "blob:fake");
  window.URL.revokeObjectURL = vi.fn();
  await new Promise((r) => setTimeout(r, 320));              // past the Back debounce of the last test
});
afterEach(cleanup);

async function recordAndStop() {
  fireEvent.click(await screen.findByRole("button", { name: "Start recording" }));
  await screen.findByText("Recording");
  fireEvent.click(screen.getByRole("button", { name: "Stop recording" }));
  await screen.findByRole("radiogroup", { name: "Version to hear" });
}

describe("Record", () => {
  it("asks for the microphone only when Record is pressed, and explains a refusal", async () => {
    openMic.mockRejectedValueOnce(new MicError("denied", "blocked"));
    render(<Record user={user} onGo={() => {}} />);
    await screen.findByRole("button", { name: "Start recording" });
    expect(openMic).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole("button", { name: "Start recording" }));
    expect(await screen.findByText("Microphone access is off")).toBeTruthy();
    expect(screen.getByRole("alert").textContent).toMatch(/Permissions/);
    expect(fake).toBeNull();                                   // nothing was recorded
  });

  it("records, pauses, resumes, and stops into a review of both versions", async () => {
    player.playing = true;
    render(<Record user={user} onGo={() => {}} />);
    fireEvent.click(await screen.findByRole("button", { name: "Start recording" }));
    expect(await screen.findByText("Recording")).toBeTruthy();
    expect(player.toggle).toHaveBeenCalled();                  // TuneMate's own music was paused first
    expect(fake.start).toHaveBeenCalled();
    fireEvent.click(screen.getByRole("button", { name: "Pause recording" }));
    expect(screen.getByText("Paused")).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "Resume recording" }));
    expect(fake.resume).toHaveBeenCalled();
    fireEvent.click(screen.getByRole("button", { name: "Stop recording" }));

    const versions = await screen.findByRole("radiogroup", { name: "Version to hear" });
    expect(within(versions).getByRole("radio", { name: "Cleaned" }).getAttribute("aria-checked")).toBe("true");
    fireEvent.click(within(versions).getByRole("radio", { name: "Original" }));
    expect(within(versions).getByRole("radio", { name: "Original" }).getAttribute("aria-checked")).toBe("true");
    const chips = screen.getByRole("list", { name: "What cleaning did" }).textContent;
    expect(chips).toMatch("Background noise −8.2 dB");
    expect(chips).toMatch("Loudness -14.2 LUFS");
    expect(screen.getByText(/can't separate the song from people talking/)).toBeTruthy();
    expect(api.createRecording).not.toHaveBeenCalled();        // nothing uploaded before Save
  });

  it("saves both versions to the account with progress, then offers Recorded Songs", async () => {
    api.createRecording.mockResolvedValue({ id: 41, title: "Street band" });
    api.uploadRecording.mockImplementation(async (id, v, blob, onProgress) => {
      onProgress(1);
      return { id, title: "Street band", versions: {} };
    });
    const toast = vi.fn();
    const onGo = vi.fn();
    render(<Record user={user} onGo={onGo} toast={toast} />);
    await recordAndStop();
    fireEvent.change(screen.getByRole("textbox", { name: "Recording title" }), { target: { value: "Street band" } });
    fireEvent.click(screen.getByRole("button", { name: /Save/ }));
    expect(await screen.findByText("Saved to Recorded Songs")).toBeTruthy();
    expect(api.createRecording).toHaveBeenCalledWith(expect.objectContaining({
      title: "Street band", preferred: "cleaned", duration_ms: 63400, peaks: [0.2, 1, 0.5],
      processing: expect.objectContaining({ noise_reduced_db: 8.2, original_duration_ms: 65000 }) }));
    expect(api.uploadRecording.mock.calls.map((c) => [c[0], c[1]])).toEqual([[41, "original"], [41, "cleaned"]]);
    expect(toast).toHaveBeenCalledWith("Saved to Recorded Songs", "ok");
    expect(await drafts.get(7)).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: /Open Recorded Songs/ }));
    expect(onGo).toHaveBeenCalledWith("recordings");
  });

  it("keeps the recording when saving fails, and leaves nothing half-saved", async () => {
    api.createRecording.mockResolvedValue({ id: 42 });
    api.uploadRecording.mockRejectedValue(new Error("Cannot reach the server."));
    render(<Record user={user} onGo={() => {}} />);
    await recordAndStop();
    fireEvent.click(screen.getByRole("button", { name: /Save/ }));
    expect((await screen.findByRole("alert")).textContent).toMatch(/Cannot reach the server.*still here/);
    await waitFor(() => expect(api.deleteRecording).toHaveBeenCalledWith(42));
    expect(screen.getByRole("button", { name: /Save/ })).toBeTruthy();
    expect((await drafts.get(7)).original).toBeTruthy();        // still on the device
  });

  it("saves only the version being played when storage is nearly full", async () => {
    api.recordings.mockResolvedValue({ ...limits, used_bytes: limits.quota_bytes - 2500 });
    api.createRecording.mockResolvedValue({ id: 43 });
    api.uploadRecording.mockResolvedValue({ id: 43, title: "x", versions: {} });
    render(<Record user={user} onGo={() => {}} />);
    await recordAndStop();
    fireEvent.click(screen.getByRole("button", { name: /Save/ }));
    expect(await screen.findByText(/Only the cleaned version fit/)).toBeTruthy();
    expect(api.uploadRecording.mock.calls.map((c) => c[1])).toEqual(["cleaned"]);
  });

  it("pauses, and says why, when the app goes to the background", async () => {
    render(<Record user={user} onGo={() => {}} />);
    fireEvent.click(await screen.findByRole("button", { name: "Start recording" }));
    await screen.findByText("Recording");
    act(() => fake.events.onInterrupt("hidden"));
    expect(fake.pause).toHaveBeenCalled();
    expect(screen.getByText(/Paused because TuneMate went to the background/)).toBeTruthy();
  });

  it("keeps what was captured when the microphone goes away", async () => {
    render(<Record user={user} onGo={() => {}} />);
    fireEvent.click(await screen.findByRole("button", { name: "Start recording" }));
    await screen.findByText("Recording");
    act(() => { fake.events.onInterrupt("ended"); });
    expect(await screen.findByText(/microphone stopped, so the recording ended/)).toBeTruthy();
    await screen.findByRole("radiogroup", { name: "Version to hear" });
  });

  it("Back while recording stops and keeps the recording instead of leaving", async () => {
    function WithBack() {
      const [, , back] = useHashRoute();
      window.__back = back;
      return <Record user={user} onGo={() => {}} />;
    }
    render(<WithBack />);
    fireEvent.click(await screen.findByRole("button", { name: "Start recording" }));
    await screen.findByText("Recording");
    let handled;
    act(() => { handled = window.__back(); });
    expect(handled).toBe(true);
    expect(fake.stop).toHaveBeenCalled();
    await screen.findByRole("radiogroup", { name: "Version to hear" });
  });

  it("tells the listener when nothing was heard", async () => {
    processRecording.mockRejectedValueOnce(Object.assign(new Error("silent"), { code: "silent" }));
    render(<Record user={user} onGo={() => {}} />);
    fireEvent.click(await screen.findByRole("button", { name: "Start recording" }));
    await screen.findByText("Recording");
    fireEvent.click(screen.getByRole("button", { name: "Stop recording" }));
    expect(await screen.findByText("We couldn't hear anything")).toBeTruthy();
  });

  it("brings back an unsaved recording after the app was closed", async () => {
    await drafts.put({ owner: 7, id: "d1", recordedAt: "2026-12-02T10:00:00Z", title: "Temple bells",
                       original: { blob: new Blob(["o"]), mime: "audio/ogg" }, cleaned: null, report,
                       peaks: { original: [0.5] }, durationMs: 5000, cleanedDurationMs: 5000, preferred: "original" });
    render(<Record user={user} onGo={() => {}} />);
    expect(await screen.findByText(/wasn't saved yet/)).toBeTruthy();
    expect(screen.getByRole("textbox", { name: "Recording title" }).value).toBe("Temple bells");
    expect(screen.getByRole("radio", { name: "Cleaned" }).disabled).toBe(true);
  });

  it("asks before deleting an unsaved recording", async () => {
    render(<Record user={user} onGo={() => {}} />);
    await recordAndStop();
    fireEvent.click(screen.getByRole("button", { name: /Delete/ }));
    const dialog = screen.getByRole("dialog");
    fireEvent.click(within(dialog).getByRole("button", { name: "Delete" }));
    expect(await screen.findByRole("button", { name: "Start recording" })).toBeTruthy();
    expect(await drafts.get(7)).toBeNull();
  });
});

const saved = (id, title, extra = {}) => ({
  id, title, duration_ms: 125000, recorded_at: "2026-12-02 04:45:00", created_at: "2026-12-02 04:46:00",
  preferred: "cleaned", processing: report, peaks: [0.2, 0.8],
  versions: { original: { mime: "audio/ogg", size: 900000, url: `/api/v1/recordings/${id}/audio/original?t=sig` },
              cleaned: { mime: "audio/ogg", size: 700000, url: `/api/v1/recordings/${id}/audio/cleaned?t=sig` } },
  ready: true, ...extra,
});

describe("Recorded Songs", () => {
  it("says so when there are none, and offers to record", async () => {
    const onGo = vi.fn();
    render(<RecordedSongs onGo={onGo} onBack={() => {}} />);
    expect(await screen.findByText("No recordings yet")).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: /Record a song/ }));
    expect(onGo).toHaveBeenCalledWith("record");
  });

  it("plays like a playlist, through the normal player", async () => {
    api.recordings.mockResolvedValue({ ...limits, items: [saved(1, "Street band"), saved(2, "Temple bells", { preferred: "original" })] });
    render(<RecordedSongs onGo={() => {}} onBack={() => {}} />);
    fireEvent.click(await screen.findByRole("button", { name: "Play Temple bells" }));
    const [queue, index, context] = player.playTracks.mock.calls[0];
    expect(index).toBe(1);
    expect(context.name).toBe("Recorded Songs");
    expect(queue.map((t) => t.title)).toEqual(["Street band", "Temple bells"]);
    expect(queue[1].audio_url).toMatch(/\/api\/v1\/recordings\/2\/audio\/original\?t=sig$/);
    expect(queue[0].kind).toBe("recording");
    fireEvent.click(screen.getByRole("button", { name: /Play all/ }));
    expect(player.playTracks).toHaveBeenCalledTimes(2);
  });

  it("renames, switches version, and deletes only after asking", async () => {
    api.recordings.mockResolvedValue({ ...limits, items: [saved(1, "Street band")] });
    api.editRecording.mockImplementation(async (id, body) => saved(id, body.title || "Brass band",
      body.preferred ? { preferred: body.preferred } : {}));
    api.deleteRecording.mockResolvedValue(null);
    render(<RecordedSongs onGo={() => {}} onBack={() => {}} />);

    fireEvent.click(await screen.findByRole("button", { name: "More options for Street band" }));
    fireEvent.click(screen.getByRole("button", { name: /Rename/ }));
    fireEvent.change(screen.getByRole("textbox", { name: "Name" }), { target: { value: "Brass band" } });
    fireEvent.click(screen.getByRole("button", { name: "Save" }));
    expect(await screen.findByText("Brass band")).toBeTruthy();
    expect(api.editRecording).toHaveBeenCalledWith(1, { title: "Brass band" });

    fireEvent.click(screen.getByRole("button", { name: "More options for Brass band" }));
    fireEvent.click(screen.getByRole("button", { name: /Play the original version/ }));
    await waitFor(() => expect(api.editRecording).toHaveBeenCalledWith(1, { preferred: "original" }));

    fireEvent.click(await screen.findByRole("button", { name: /More options for/ }));
    fireEvent.click(screen.getByRole("button", { name: /Delete/ }));
    expect(api.deleteRecording).not.toHaveBeenCalled();
    fireEvent.click(within(screen.getByRole("dialog")).getByRole("button", { name: "Delete" }));
    await waitFor(() => expect(api.deleteRecording).toHaveBeenCalledWith(1));
    expect(await screen.findByText("No recordings yet")).toBeTruthy();
  });
});

describe("a recording as a track", () => {
  it("plays its chosen version from the signed link, and can't be liked or downloaded", () => {
    const track = toTrack(saved(5, "Rain song", { preferred: "original" }));
    expect(track).toMatchObject({ id: "rec:5", kind: "recording", downloadable: false, version: "original" });
    expect(track.audio_url).toMatch(/recordings\/5\/audio\/original\?t=sig$/);
    expect(track.cover_url.startsWith("data:image/svg+xml")).toBe(true);
  });
});

describe("the Ogg Opus wrapper", () => {
  it("writes valid pages: headers first, checksums right, length at the end", async () => {
    const packets = Array.from({ length: 120 }, (_, i) => ({ data: new Uint8Array(40 + (i % 300)).fill(i), samples: 960 }));
    const blob = oggOpus(packets, { channels: 1, preSkip: 312, totalSamples: 960 * 120 - 100 });
    const bytes = new Uint8Array(await new Promise((resolve) => {
      const reader = new FileReader();                     // jsdom's Blob has no arrayBuffer()
      reader.onload = () => resolve(reader.result);
      reader.readAsArrayBuffer(blob);
    }));
    const pages = [];
    for (let at = 0; at < bytes.length;) {
      expect(String.fromCharCode(...bytes.slice(at, at + 4))).toBe("OggS");
      const segs = bytes[at + 26];
      const body = bytes.slice(at + 27, at + 27 + segs).reduce((a, b) => a + b, 0);
      const page = bytes.slice(at, at + 27 + segs + body);
      const view = new DataView(page.buffer);
      const crc = view.getUint32(22, true);
      const zeroed = page.slice(); zeroed.set([0, 0, 0, 0], 22);
      expect(oggCrc(zeroed)).toBe(crc);
      pages.push({ flags: page[5], granule: Number(view.getBigInt64(6, true)), seq: view.getUint32(18, true), page, segs });
      at += page.length;
    }
    expect(pages[0].flags & 2).toBe(2);                               // beginning of stream
    expect(String.fromCharCode(...pages[0].page.slice(28, 36))).toBe("OpusHead");
    expect(String.fromCharCode(...pages[1].page.slice(28, 36))).toBe("OpusTags");
    expect(pages.map((p) => p.seq)).toEqual(pages.map((_, i) => i));
    const last = pages[pages.length - 1];
    expect(last.flags & 4).toBe(4);                                   // end of stream
    expect(last.granule).toBe(312 + 960 * 120 - 100);                 // the real length, padding trimmed
    expect(blob.type).toBe("audio/ogg");
  });
});
