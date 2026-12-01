import { useSyncExternalStore } from "react";

/* Offline downloads (TuneMate 2.0, Phase 1b).
 *
 * A downloaded song is kept inside the app, on this device, and only
 * played here. The server decides which songs may be kept (track.
 * downloadable: Creative Commons and public-domain sources, never
 * Audius); this module refuses anything else.
 *
 * Where things live: IndexedDB, two stores.
 *   meta:  {key, owner, id, track, cover, bytes, savedAt}  (small)
 *   audio: {key, audio: Blob}                               (the file)
 * key is "<owner>:<trackId>", owner the account id from the session token,
 * so two people sharing a phone each see only their own downloads.
 * The audio and its meta row are written in one transaction, so a meta
 * row always has a file behind it, even if the app is closed mid-save.
 *
 * Playing: the player asks for audioUrl(id), a blob: URL of the saved file,
 * which seeks like any other source and needs no network.
 *
 * Everything here works on a small store interface, so the tests can use a
 * plain in-memory one (jsdom has no IndexedDB).
 */

const KEEP = ["id", "title", "artist", "genre", "duration_ms", "audio_url", "cover_url",
  "source", "credit", "license", "license_url", "attribution_url", "languages",
  "regions", "styles", "downloadable", "playable"];

export class DownloadError extends Error {}

function plainTrack(track) {
  const out = {};
  for (const k of KEEP) if (track[k] !== undefined) out[k] = track[k];
  return out;
}

function friendly(error) {
  if (error instanceof DownloadError) return error;
  if (error?.name === "QuotaExceededError") {
    return new DownloadError("Not enough storage space on this device");
  }
  if (error?.name === "AbortError") return new DownloadError("Cancelled");
  return new DownloadError("Download failed. Check your connection and try again.");
}

export function createDownloads({
  store, fetchImpl = (...args) => fetch(...args), now = () => Date.now(),
  persist = () => navigator.storage?.persist?.(),
  objectUrl = (blob) => URL.createObjectURL(blob),
  revokeUrl = (url) => URL.revokeObjectURL(url),
} = {}) {
  let owner = null;
  let saved = new Map();          // id -> {track, cover, bytes, savedAt}
  const active = new Map();       // id -> {received, total, controller}
  const failed = new Map();       // id -> message
  const coverUrls = new Map();    // id -> blob: URL for a saved cover
  const listeners = new Set();
  let asked = false;
  let batch = null;               // {cancelled} while saveAll runs
  let snapshot = null;
  snapshot = makeSnapshot();

  function makeSnapshot() {
    let bytes = 0;
    for (const s of saved.values()) bytes += s.bytes || 0;
    // The same Set while nothing was saved or removed, so screens that only
    // care which songs are saved don't redraw on every progress step.
    const before = snapshot?.saved;
    const same = before && before.size === saved.size && [...saved.keys()].every((id) => before.has(id));
    return {
      owner,
      saved: same ? before : new Set(saved.keys()),
      progress: new Map([...active].map(([id, a]) => [id, a.total ? a.received / a.total : null])),
      failed: new Map(failed),
      count: saved.size,
      bytes,
      batch: Boolean(batch),
    };
  }
  function emit() {
    snapshot = makeSnapshot();
    listeners.forEach((fn) => fn());
  }
  const keyOf = (id) => `${owner}:${id}`;

  function dropCover(id) {
    const url = coverUrls.get(id);
    if (url) { revokeUrl(url); coverUrls.delete(id); }
  }

  /** Switch to an account (or none) and read its downloads. */
  async function ready(nextOwner) {
    const next = nextOwner || null;
    if (next === owner && next !== null) return;
    if (batch) batch.cancelled = true;
    for (const a of active.values()) a.controller.abort();
    active.clear(); failed.clear();
    [...coverUrls.keys()].forEach(dropCover);
    owner = next;
    saved = new Map();
    if (owner) {
      try {
        for (const row of await store.metaFor(owner)) {
          if (owner !== next) return;                  // switched again meanwhile
          saved.set(row.id, { track: row.track, cover: row.cover, bytes: row.bytes, savedAt: row.savedAt });
        }
      } catch { /* storage blocked: downloads just stay empty */ }
    }
    emit();
  }

  async function fetchAudio(url, signal, onProgress) {
    const response = await fetchImpl(url, { signal });
    if (!response.ok) throw new DownloadError("The song's server refused the download");
    const type = response.headers.get("content-type") || "audio/mpeg";
    if (!/^audio\/|^application\/octet-stream/.test(type)) {
      throw new DownloadError("The song's server did not send audio");
    }
    const total = Number(response.headers.get("content-length")) || 0;
    if (!response.body?.getReader) {
      const blob = await response.blob();
      onProgress(blob.size, blob.size);
      return blob;
    }
    const reader = response.body.getReader();
    const chunks = [];
    let received = 0;
    for (;;) {
      const { done, value } = await reader.read();
      if (done) break;
      chunks.push(value);
      received += value.length;
      onProgress(received, total);
    }
    return new Blob(chunks, { type });
  }

  async function fetchCover(url, signal) {
    if (!url) return null;
    if (url.startsWith("data:")) return url;          // generated art: keep as is
    try {
      const response = await fetchImpl(url, { signal });
      if (!response.ok) return null;
      return await response.blob();
    } catch {
      return null;                                     // the song still saves
    }
  }

  /** Download one song. Resolves when it is saved; rejects with DownloadError. */
  async function save(track) {
    if (!owner) throw new DownloadError("Sign in to download");
    if (!track?.downloadable || !track.audio_url) {
      throw new DownloadError("This song can't be downloaded");
    }
    const id = track.id;
    if (saved.has(id) || active.has(id)) return;
    const forOwner = owner;
    const controller = new AbortController();
    active.set(id, { received: 0, total: 0, controller });
    failed.delete(id);
    emit();
    // Ask once that the browser keep these files instead of clearing them
    // when space runs low.
    if (!asked) { asked = true; try { await persist(); } catch { /* optional */ } }
    let lastShown = -1;
    try {
      const audio = await fetchAudio(track.audio_url, controller.signal, (received, total) => {
        const entry = active.get(id);
        if (!entry) return;
        entry.received = received; entry.total = total;
        const step = total ? Math.floor((received / total) * 50) : Math.floor(received / 262144);
        if (step !== lastShown) { lastShown = step; emit(); }       // ~2% steps
      });
      const cover = await fetchCover(track.cover_url, controller.signal);
      if (owner !== forOwner || controller.signal.aborted) throw new DownloadError("Cancelled");
      const row = { key: `${forOwner}:${id}`, owner: forOwner, id, track: plainTrack(track),
                    cover, bytes: audio.size, savedAt: now() };
      await store.put(row, audio);
      saved.set(id, { track: row.track, cover, bytes: row.bytes, savedAt: row.savedAt });
    } catch (error) {
      const problem = friendly(error);
      if (problem.message !== "Cancelled" && owner === forOwner) failed.set(id, problem.message);
      throw problem;
    } finally {
      if (active.get(id)?.controller === controller) active.delete(id);
      emit();
    }
  }

  /** Download every allowed song in a list, one at a time. */
  async function saveAll(tracks) {
    if (batch) return { saved: 0, skipped: 0, failed: 0 };
    const mine = { cancelled: false };
    batch = mine;
    emit();
    const todo = tracks.filter((t) => t.downloadable && t.audio_url && !saved.has(t.id));
    const result = { saved: 0, skipped: tracks.length - todo.length, failed: 0 };
    try {
      for (const track of todo) {
        if (mine.cancelled) break;
        try { await save(track); result.saved += 1; } catch (error) {
          if (error.message === "Cancelled") break;
          result.failed += 1;
          if (/storage space/.test(error.message)) break;            // the rest won't fit either
        }
      }
    } finally {
      if (batch === mine) batch = null;
      emit();
    }
    return result;
  }

  /** Stop one download, or (no id) everything in progress. */
  function cancel(id) {
    if (id === undefined) {
      if (batch) batch.cancelled = true;
      for (const a of active.values()) a.controller.abort();
      return;
    }
    active.get(id)?.controller.abort();
  }

  async function remove(id) {
    if (!saved.has(id)) return;
    await store.remove(keyOf(id));
    saved.delete(id);
    dropCover(id);
    emit();
  }

  async function removeAll() {
    cancel();
    const ids = [...saved.keys()];
    for (const id of ids) await store.remove(keyOf(id));
    saved = new Map();
    ids.forEach(dropCover);
    failed.clear();
    emit();
  }

  /** The saved songs, newest first, ready for TrackList and the player. */
  function list() {
    return [...saved.entries()]
      .sort((a, b) => b[1].savedAt - a[1].savedAt)
      .map(([id, s]) => {
        let cover = s.track.cover_url || null;
        if (typeof s.cover === "string") cover = s.cover;
        else if (s.cover) {
          if (!coverUrls.has(id)) coverUrls.set(id, objectUrl(s.cover));
          cover = coverUrls.get(id);
        }
        return { ...s.track, cover_url: cover, playable: true, offline: true };
      });
  }

  /** A blob: URL of the saved file. The caller revokes it when done. */
  async function audioUrl(id) {
    if (!saved.has(id)) return null;
    const blob = await store.getAudio(keyOf(id));
    return blob ? objectUrl(blob) : null;
  }

  return {
    ready, save, saveAll, cancel, remove, removeAll, list, audioUrl,
    isSaved: (id) => saved.has(id),
    subscribe: (fn) => { listeners.add(fn); return () => listeners.delete(fn); },
    getSnapshot: () => snapshot,
  };
}

/* ------------------------------------------------------------ stores */

export function memoryStore() {
  const meta = new Map();
  const audio = new Map();
  return {
    async metaFor(owner) { return [...meta.values()].filter((r) => r.owner === owner); },
    async put(row, blob) { audio.set(row.key, blob); meta.set(row.key, row); },
    async getAudio(key) { return audio.get(key) || null; },
    async remove(key) { meta.delete(key); audio.delete(key); },
  };
}

export function idbStore(name = "tunemate-offline") {
  let opened = null;
  const open = () => {
    if (!opened) {
      opened = new Promise((resolve, reject) => {
        if (typeof indexedDB === "undefined") { reject(new Error("no IndexedDB")); return; }
        const request = indexedDB.open(name, 1);
        request.onupgradeneeded = () => {
          const db = request.result;
          db.createObjectStore("meta", { keyPath: "key" }).createIndex("owner", "owner");
          db.createObjectStore("audio", { keyPath: "key" });
        };
        request.onsuccess = () => resolve(request.result);
        request.onerror = () => { opened = null; reject(request.error); };
      });
    }
    return opened;
  };
  // One transaction; resolves with what `work` produced once it commits.
  const run = async (stores, mode, work) => {
    const db = await open();
    return new Promise((resolve, reject) => {
      const tx = db.transaction(stores, mode);
      let result;
      Promise.resolve(work(tx)).then((value) => { result = value; }, reject);
      tx.oncomplete = () => resolve(result);
      tx.onerror = () => reject(tx.error);
      tx.onabort = () => reject(tx.error || new DOMException("aborted", "AbortError"));
    });
  };
  const asPromise = (request) => new Promise((resolve, reject) => {
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error);
  });
  return {
    metaFor: (owner) => run(["meta"], "readonly",
      (tx) => asPromise(tx.objectStore("meta").index("owner").getAll(owner))),
    put: (row, blob) => run(["meta", "audio"], "readwrite", (tx) => {
      tx.objectStore("audio").put({ key: row.key, audio: blob });
      tx.objectStore("meta").put(row);
    }),
    getAudio: (key) => run(["audio"], "readonly",
      (tx) => asPromise(tx.objectStore("audio").get(key)).then((r) => r?.audio || null)),
    remove: (key) => run(["meta", "audio"], "readwrite", (tx) => {
      tx.objectStore("meta").delete(key);
      tx.objectStore("audio").delete(key);
    }),
  };
}

/* ------------------------------------------------------- the app's one */

export const downloads = createDownloads({ store: idbStore() });

export function useDownloads(source = downloads) {
  return useSyncExternalStore(source.subscribe, source.getSnapshot, source.getSnapshot);
}

/** Which songs are saved: changes only when one is saved or removed. */
export function useSavedIds(source = downloads) {
  const pick = () => source.getSnapshot().saved;
  return useSyncExternalStore(source.subscribe, pick, pick);
}

/** How many songs are saved. */
export function useDownloadCount(source = downloads) {
  const pick = () => source.getSnapshot().count;
  return useSyncExternalStore(source.subscribe, pick, pick);
}

export function formatBytes(bytes) {
  if (!bytes) return "0 MB";
  if (bytes < 1024 * 1024) return `${Math.max(1, Math.round(bytes / 1024))} KB`;
  if (bytes < 1024 ** 3) {
    return `${(bytes / 1024 / 1024).toFixed(bytes < 10 * 1024 ** 2 ? 1 : 0)} MB`;
  }
  return `${(bytes / 1024 ** 3).toFixed(1)} GB`;
}
