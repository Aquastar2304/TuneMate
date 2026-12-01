import { describe, expect, it, vi } from "vitest";
import { createDownloads, formatBytes, memoryStore } from "./downloads.js";

/* A fake network: each URL answers with `size` bytes of audio, sent in
 * chunks, unless told to fail. */
function network({ fail = new Set(), type = "audio/mpeg", size = 1000 } = {}) {
  const calls = [];
  const fetchImpl = vi.fn(async (url, { signal } = {}) => {
    calls.push(url);
    if (fail.has(url)) throw new TypeError("Failed to fetch");
    if (signal?.aborted) throw new DOMException("aborted", "AbortError");
    const chunk = new Uint8Array(size / 4);
    let sent = 0;
    return {
      ok: true,
      headers: new Map([["content-type", url.includes("cover") ? "image/jpeg" : type],
                        ["content-length", String(size)]]),
      body: {
        getReader: () => ({
          read: async () => {
            if (signal?.aborted) throw new DOMException("aborted", "AbortError");
            if (sent >= 4) return { done: true };
            sent += 1;
            return { done: false, value: chunk };
          },
        }),
      },
      blob: async () => new Blob([new Uint8Array(size)]),
    };
  });
  return { fetchImpl, calls };
}

const song = (id, extra = {}) => ({
  id, title: `Song ${id}`, artist: "Artist", audio_url: `https://cdn.invalid/${id}.mp3`,
  cover_url: `https://cdn.invalid/cover-${id}.jpg`, downloadable: true, playable: true,
  liked: true, ...extra,
});

function make(options = {}) {
  const store = options.store || memoryStore();
  const net = network(options);
  let clock = 1000;
  const d = createDownloads({
    store, fetchImpl: net.fetchImpl, now: () => (clock += 1), persist: vi.fn(),
    objectUrl: (blob) => `blob:${blob.size}:${Math.random()}`, revokeUrl: vi.fn(),
  });
  return { d, store, net };
}

describe("saving a song", () => {
  it("stores the file and lists the song as offline and playable", async () => {
    const { d } = make();
    await d.ready("7");
    await d.save(song(1));
    expect(d.isSaved(1)).toBe(true);
    const [item] = d.list();
    expect(item).toMatchObject({ id: 1, title: "Song 1", offline: true, playable: true });
    expect(item.liked).toBeUndefined();                  // per-account state is not frozen in
    expect(d.getSnapshot()).toMatchObject({ count: 1, bytes: 1000 });
    expect(await d.audioUrl(1)).toMatch(/^blob:1000:/);
  });

  it("refuses a song the server did not allow, and needs a session", async () => {
    const { d, net } = make();
    await expect(d.save(song(1))).rejects.toThrow("Sign in to download");
    await d.ready("7");
    await expect(d.save(song(2, { downloadable: false }))).rejects.toThrow("can't be downloaded");
    await expect(d.save(song(3, { audio_url: null }))).rejects.toThrow("can't be downloaded");
    expect(net.calls).toEqual([]);
  });

  it("refuses a response that is not audio", async () => {
    const { d } = make({ type: "text/html" });
    await d.ready("7");
    await expect(d.save(song(1))).rejects.toThrow("did not send audio");
    expect(d.isSaved(1)).toBe(false);
    expect(d.getSnapshot().failed.get(1)).toMatch(/did not send audio/);
  });

  it("keeps the song even when its cover can't be fetched", async () => {
    const { d } = make({ fail: new Set(["https://cdn.invalid/cover-1.jpg"]) });
    await d.ready("7");
    await d.save(song(1));
    expect(d.isSaved(1)).toBe(true);
  });

  it("keeps generated cover art as it is", async () => {
    const { d, net } = make();
    await d.ready("7");
    await d.save(song(1, { cover_url: "data:image/svg+xml,abc" }));
    expect(d.list()[0].cover_url).toBe("data:image/svg+xml,abc");
    expect(net.calls).toEqual(["https://cdn.invalid/1.mp3"]);
  });

  it("reports a failed download and does not save half a file", async () => {
    const { d } = make({ fail: new Set(["https://cdn.invalid/1.mp3"]) });
    await d.ready("7");
    await expect(d.save(song(1))).rejects.toThrow(/Download failed/);
    expect(d.isSaved(1)).toBe(false);
    expect(d.getSnapshot().progress.size).toBe(0);
  });

  it("can be cancelled", async () => {
    const { d } = make();
    await d.ready("7");
    const pending = d.save(song(1));
    d.cancel(1);
    await expect(pending).rejects.toThrow("Cancelled");
    expect(d.isSaved(1)).toBe(false);
    expect(d.getSnapshot().failed.size).toBe(0);         // cancelling is not a failure
  });
});

describe("accounts", () => {
  it("each account sees only its own downloads, and they survive a restart", async () => {
    const store = memoryStore();
    const first = make({ store }).d;
    await first.ready("7");
    await first.save(song(1));
    await first.ready("8");
    expect(first.list()).toEqual([]);
    await first.save(song(2));

    const later = make({ store }).d;                     // the app opened again
    await later.ready("7");
    expect(later.list().map((t) => t.id)).toEqual([1]);
    await later.ready("8");
    expect(later.list().map((t) => t.id)).toEqual([2]);
  });

  it("signing out empties the list", async () => {
    const { d } = make();
    await d.ready("7");
    await d.save(song(1));
    await d.ready(null);
    expect(d.getSnapshot().count).toBe(0);
  });
});

describe("collections", () => {
  it("download all saves the allowed songs one at a time and skips the rest", async () => {
    const { d, net } = make();
    await d.ready("7");
    await d.save(song(2));
    const result = await d.saveAll([song(1), song(2), song(3, { downloadable: false }), song(4)]);
    expect(result).toEqual({ saved: 2, skipped: 2, failed: 0 });
    expect(d.list().map((t) => t.id).sort()).toEqual([1, 2, 4]);
    expect(net.calls.filter((u) => u.endsWith(".mp3"))).toEqual([
      "https://cdn.invalid/2.mp3", "https://cdn.invalid/1.mp3", "https://cdn.invalid/4.mp3"]);
  });

  it("lists newest first and removes one or all", async () => {
    const { d } = make();
    await d.ready("7");
    await d.saveAll([song(1), song(2), song(3)]);
    expect(d.list().map((t) => t.id)).toEqual([3, 2, 1]);
    await d.remove(2);
    expect(d.list().map((t) => t.id)).toEqual([3, 1]);
    expect(await d.audioUrl(2)).toBeNull();
    await d.removeAll();
    expect(d.getSnapshot()).toMatchObject({ count: 0, bytes: 0 });
  });

  it("tells listeners when something changes", async () => {
    const { d } = make();
    const seen = vi.fn();
    d.subscribe(seen);
    await d.ready("7");
    await d.save(song(1));
    expect(seen).toHaveBeenCalled();
    expect(d.getSnapshot().saved.has(1)).toBe(true);
  });
});

it("formats sizes", () => {
  expect(formatBytes(0)).toBe("0 MB");
  expect(formatBytes(5 * 1024 * 1024)).toBe("5.0 MB");
  expect(formatBytes(250 * 1024 * 1024)).toBe("250 MB");
  expect(formatBytes(2.5 * 1024 ** 3)).toBe("2.5 GB");
});
