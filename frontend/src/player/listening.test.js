import { describe, expect, it, vi } from "vitest";
import {
  BATCH, QUEUE_KEY, SKIP_SECONDS, contextKey, createListeningTracker, tokenOwner,
} from "./listening.js";

function memory() {
  const data = {};
  return {
    data,
    getItem: (k) => (k in data ? data[k] : null),
    setItem: (k, v) => { data[k] = String(v); },
    removeItem: (k) => { delete data[k]; },
  };
}

function setup({ who = "7", send = vi.fn(async (events) => ({ received: events.length, stored: events.length })) } = {}) {
  const storage = memory();
  let id = 0;
  let owner = who;
  const tracker = createListeningTracker({
    send, storage, now: () => Date.UTC(2026, 11, 1, 10, 0, 0),
    newId: () => `client-id-${String(++id).padStart(4, "0")}`,
    owner: () => owner, online: () => true,
  });
  return { tracker, storage, send, setOwner: (o) => { owner = o; } };
}

// Simulate the audio element: timeupdate every 0.25 s while playing.
function play(tracker, from, to, { playing = true, duration = 200 } = {}) {
  for (let t = from; t <= to + 1e-9; t += 0.25) tracker.progress(t, playing, duration);
}

describe("counting what was heard", () => {
  it("counts only time that passed while playing", () => {
    const { tracker } = setup();
    tracker.begin({ id: 1 });
    play(tracker, 0, 40);
    expect(Math.round(tracker.currentPlay().seconds)).toBe(40);
    play(tracker, 40, 60, { playing: false });            // paused: nothing added
    expect(Math.round(tracker.currentPlay().seconds)).toBe(40);
  });

  it("ignores seeks forward and back", () => {
    const { tracker } = setup();
    tracker.begin({ id: 1 });
    play(tracker, 0, 10);
    tracker.progress(150, true, 200);                      // jump ahead
    play(tracker, 150, 155);
    tracker.progress(20, true, 200);                       // jump back
    play(tracker, 20, 25);
    expect(Math.round(tracker.currentPlay().seconds)).toBe(20);
  });
});

describe("outcomes", () => {
  it("moving on early is a skip, later is partial, the end is complete", () => {
    const { tracker } = setup();
    tracker.begin({ id: 1 });
    play(tracker, 0, SKIP_SECONDS - 5);
    tracker.begin({ id: 2 });
    play(tracker, 0, SKIP_SECONDS + 15);
    tracker.begin({ id: 3 });
    play(tracker, 0, 200);
    tracker.ended();
    const outcomes = tracker.pending().map((e) => [e.track_id, e.outcome]);
    expect(outcomes).toEqual([[1, "skip"], [2, "partial"], [3, "complete"]]);
  });

  it("closing the page mid-track is 'stopped'", () => {
    const { tracker } = setup();
    tracker.begin({ id: 4 });
    play(tracker, 0, 50);
    tracker.stop();
    expect(tracker.pending()[0]).toMatchObject({ track_id: 4, outcome: "stopped", seconds: 50 });
  });

  it("a track that never played records nothing", () => {
    const { tracker } = setup();
    tracker.begin({ id: 5 });                             // autoplay blocked
    tracker.begin({ id: 6 });
    expect(tracker.pending()).toEqual([]);
  });

  it("repeat-one loops count each full play", () => {
    const { tracker } = setup();
    tracker.begin({ id: 8 }, { kind: "liked" });
    play(tracker, 0, 199.5);
    tracker.progress(0.25, true, 200);                    // the loop wraps
    play(tracker, 0.25, 30);
    tracker.stop();
    const events = tracker.pending();
    expect(events.map((e) => e.outcome)).toEqual(["complete", "stopped"]);
    expect(events.every((e) => e.context === "liked")).toBe(true);
  });

  it("records the context and when it started", () => {
    const { tracker } = setup();
    tracker.begin({ id: 9 }, { kind: "hobby", id: 12, name: "Running" });
    play(tracker, 0, 5);
    tracker.stop();
    expect(tracker.pending()[0]).toMatchObject({
      context: "hobby:12", started_at: "2026-12-01T10:00:00.000Z", offline: false,
    });
  });
});

describe("uploading", () => {
  it("sends finished plays without the owner field, then forgets them", async () => {
    const { tracker, send } = setup();
    tracker.begin({ id: 1 }); play(tracker, 0, 45); tracker.ended();
    await tracker.flush();
    expect(send).toHaveBeenCalledTimes(1);
    const [events] = send.mock.calls[0];
    expect(events[0]).not.toHaveProperty("owner");
    expect(events[0]).toMatchObject({ track_id: 1, outcome: "complete", client_id: "client-id-0001" });
    expect(tracker.pending()).toEqual([]);
  });

  it("keeps plays queued when the upload fails, and retries them unchanged", async () => {
    const send = vi.fn().mockRejectedValueOnce(new Error("offline"))
      .mockResolvedValue({ received: 1, stored: 1 });
    const { tracker } = setup({ send });
    tracker.begin({ id: 1 }); play(tracker, 0, 45); tracker.ended();
    await tracker.flush();
    expect(tracker.pending()).toHaveLength(1);
    await tracker.flush();
    expect(send.mock.calls[1][0][0].client_id).toBe(send.mock.calls[0][0][0].client_id);
    expect(tracker.pending()).toEqual([]);
  });

  it("sends at most one batch at a time", async () => {
    const { tracker, send } = setup();
    for (let i = 0; i < BATCH + 5; i += 1) {
      tracker.begin({ id: i + 1 }); play(tracker, 0, 2); tracker.stop();
    }
    await tracker.flush();
    expect(send.mock.calls[0][0]).toHaveLength(BATCH);
    expect(tracker.pending()).toHaveLength(5);
  });

  it("never sends one account's plays with another account's session", async () => {
    const { tracker, send, setOwner } = setup({ who: "7" });
    tracker.begin({ id: 1 }); play(tracker, 0, 45); tracker.ended();
    setOwner("8");                                        // someone else signs in
    await tracker.flush();
    expect(send).not.toHaveBeenCalled();
    setOwner("7");                                        // the first person returns
    await tracker.flush();
    expect(send).toHaveBeenCalledTimes(1);
  });

  it("records nothing while signed out (a shared playlist link)", () => {
    const { tracker } = setup({ who: null });
    tracker.begin({ id: 1 }); play(tracker, 0, 45); tracker.ended();
    expect(tracker.pending()).toEqual([]);
  });

  it("stops recording and drops the queue when personalisation is off", async () => {
    const send = vi.fn(async (events) => ({ received: events.length, stored: 0,
                                            reason: "personalisation_off" }));
    const { tracker, storage } = setup({ send });
    tracker.begin({ id: 1 }); play(tracker, 0, 45); tracker.ended();
    await tracker.flush();
    expect(tracker.isPaused()).toBe(true);
    expect(storage.getItem(QUEUE_KEY)).toBeNull();
    tracker.begin({ id: 2 }); play(tracker, 0, 45); tracker.ended();
    expect(tracker.pending()).toEqual([]);
    tracker.resume();
    tracker.begin({ id: 3 }); play(tracker, 0, 45); tracker.ended();
    expect(tracker.pending()).toHaveLength(1);
  });
});

describe("helpers", () => {
  it("contextKey keeps only what the server accepts", () => {
    expect(contextKey({ kind: "playlist", id: 3 })).toBe("playlist:3");
    expect(contextKey({ kind: "liked" })).toBe("liked");
    expect(contextKey({ kind: "Mood View", id: "calm creative!" })).toBe("mood_view:calm-creative-");
    expect(contextKey(null)).toBeNull();
  });

  it("tokenOwner reads the account id from a token", () => {
    const body = btoa(JSON.stringify({ sub: "42" })).replace(/=+$/, "");
    expect(tokenOwner(`x.${body}.y`)).toBe("42");
    expect(tokenOwner("not-a-token")).toBeNull();
    expect(tokenOwner(null)).toBeNull();
  });
});
