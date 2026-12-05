/* Shared by the Record screen and Recorded Songs: the unsaved draft kept on
 * the device, a recording's cover, and a recording as something the player
 * can play like any song. */
import { apiUrl } from "../api.js";

/* --------------------------------------------------------------- the draft */
/* A recording lives only on this device until the listener presses Save.
 * It is kept in IndexedDB (not just memory) so switching apps, a call, or
 * an upload that fails never loses it; Save or Delete clears it. */
const DB = "tunemate-record";
let opened = null;
function open() {
  if (!opened) {
    opened = new Promise((resolve, reject) => {
      if (typeof indexedDB === "undefined") { reject(new Error("no IndexedDB")); return; }
      const request = indexedDB.open(DB, 1);
      request.onupgradeneeded = () => request.result.createObjectStore("drafts");
      request.onsuccess = () => resolve(request.result);
      request.onerror = () => { opened = null; reject(request.error); };
    });
  }
  return opened;
}
async function run(mode, work) {
  const db = await open();
  return new Promise((resolve, reject) => {
    const tx = db.transaction("drafts", mode);
    const request = work(tx.objectStore("drafts"));
    tx.oncomplete = () => resolve(request?.result);
    tx.onerror = () => reject(tx.error);
    tx.onabort = () => reject(tx.error);
  });
}

let memory = null;                    // where IndexedDB is unavailable
export const drafts = {
  async get(owner) {
    try {
      const draft = await run("readonly", (s) => s.get("current"));
      return draft && draft.owner === owner ? draft : null;
    } catch { return memory && memory.owner === owner ? memory : null; }
  },
  async put(draft) {
    memory = draft;
    try { await run("readwrite", (s) => s.put(draft, "current")); } catch { /* memory only */ }
  },
  async clear() {
    memory = null;
    try { await run("readwrite", (s) => s.delete("current")); } catch { /* nothing to clear */ }
  },
};

/* ---------------------------------------------------------------- covers */
const coverCache = new Map();
/** A cover drawn from the recording's own waveform: the same every time. */
export function recordingArt(rec) {
  const key = `${rec.id}:${(rec.peaks || []).length}`;
  if (coverCache.has(key)) return coverCache.get(key);
  const hue = (Number(rec.id) * 47 + 262) % 360;
  const values = rec.peaks?.length ? rec.peaks : [0.3, 0.6, 0.9, 0.5, 0.8, 0.4, 0.7, 0.35];
  const bars = 24;
  let shapes = "";
  for (let i = 0; i < bars; i += 1) {
    const v = values[Math.floor((i / bars) * values.length)] ?? 0.4;
    const h = 8 + v * 46;
    const x = 12 + i * 4;
    shapes += `<rect x="${x}" y="${(60 - h / 2).toFixed(1)}" width="2.4" height="${h.toFixed(1)}" rx="1.2" `
      + `fill="rgba(255,255,255,${(0.55 + v * 0.4).toFixed(2)})"/>`;
  }
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 120 120">`
    + `<defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1">`
    + `<stop offset="0" stop-color="hsl(${hue},62%,34%)"/><stop offset="1" stop-color="hsl(${(hue + 50) % 360},70%,14%)"/>`
    + `</linearGradient></defs><rect width="120" height="120" fill="url(#g)"/>`
    + `<circle cx="96" cy="22" r="9" fill="rgba(255,255,255,0.16)"/>`
    + `<rect x="93" y="15" width="6" height="10" rx="3" fill="rgba(255,255,255,0.85)"/>`
    + `<path d="M90.5 22.5a5.5 5.5 0 0 0 11 0" stroke="rgba(255,255,255,0.85)" stroke-width="1.4" fill="none"/>`
    + `${shapes}</svg>`;
  const url = "data:image/svg+xml," + encodeURIComponent(svg);
  coverCache.set(key, url);
  return url;
}

/* ------------------------------------------------------------------ time */
/** "2026-12-02 04:45:00" (UTC, from the server) as a local Date. */
export function recordedDate(text) {
  if (!text) return null;
  const d = new Date(`${String(text).replace(" ", "T")}Z`);
  return Number.isNaN(d.getTime()) ? null : d;
}

export function whenText(text, now = new Date()) {
  const d = recordedDate(text);
  if (!d) return "";
  const sameYear = d.getFullYear() === now.getFullYear();
  const date = d.toLocaleDateString(undefined, { day: "numeric", month: "short", ...(sameYear ? {} : { year: "numeric" }) });
  const time = d.toLocaleTimeString(undefined, { hour: "numeric", minute: "2-digit" });
  return `${date}, ${time}`;
}

export function defaultTitle(date = new Date()) {
  const day = date.toLocaleDateString(undefined, { day: "numeric", month: "short" });
  const time = date.toLocaleTimeString(undefined, { hour: "numeric", minute: "2-digit" });
  return `Recording · ${day}, ${time}`;
}

/* ------------------------------------------------------------- the player */
/** A saved recording as a track the player can queue. */
export function toTrack(rec) {
  const version = rec.versions?.[rec.preferred] ? rec.preferred : Object.keys(rec.versions || {})[0];
  const file = rec.versions?.[version];
  return {
    id: `rec:${rec.id}`,
    kind: "recording",
    recording_id: rec.id,
    title: rec.title,
    artist: `Recorded ${whenText(rec.recorded_at)}`,
    genre: null,
    cover_url: recordingArt(rec),
    duration_ms: rec.duration_ms,
    audio_url: file ? apiUrl(file.url) : null,
    playable: Boolean(file),
    downloadable: false,
    version,
  };
}

export const isRecording = (track) => track?.kind === "recording";
