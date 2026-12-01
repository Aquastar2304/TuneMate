import { isRealArt } from "./art.js";

/* The order songs are SHOWN in, for discovery sections only.
 *
 * Every 4.5 hours each discovery section gets a new order, and keeps it
 * for those 4.5 hours, across reloads and navigation: the shuffle is
 * seeded by (time window, section key), so the same inputs always give
 * the same order. Nothing is stored and nothing on the server changes; a
 * returned list is a new array of the same track objects, so playing a
 * row still plays that exact song, and the player's own Shuffle button is
 * untouched.
 *
 * Within a section:
 *   1. the first four places go to English / international songs that have
 *      real album artwork (so covers and mosaics look like music), when the
 *      section has such songs: songs are only moved, never added;
 *   2. the rest alternates regional Indian songs with the others, in
 *      proportion, so regional music is spread through the list instead of
 *      gathered at the bottom.
 * A shared `usedLeads` set keeps the same song from opening several
 * sections on one screen.
 *
 * NEVER used for Liked Songs, a listener's own playlists, shared
 * playlists, search results, recently played or downloads: their order is
 * the listener's (or meaningful) and is kept exactly.
 */

export const WINDOW_MS = 4.5 * 60 * 60 * 1000;
const LEADS = 4;

const INDIAN = new Set(["as", "bn", "brx", "doi", "gu", "hi", "kn", "ks", "kok", "mai", "ml", "mni",
  "mr", "ne", "or", "pa", "sa", "sat", "sd", "ta", "te", "ur"]);

export function hashString(text) {
  let h = 2166136261;
  for (const ch of String(text)) {
    h ^= ch.codePointAt(0);
    h = Math.imul(h, 16777619);
  }
  return h >>> 0;
}

export function seeded(seed) {                  // mulberry32
  let a = seed >>> 0;
  return () => {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

export const windowIndex = (now = Date.now()) => Math.floor(Number(now) / WINDOW_MS);

export function shuffled(items, seed) {
  const out = [...items];
  const r = seeded(seed);
  for (let i = out.length - 1; i > 0; i -= 1) {
    const j = Math.floor(r() * (i + 1));
    [out[i], out[j]] = [out[j], out[i]];
  }
  return out;
}

/** Regional Indian music: tagged with an Indian language or an Indian state. */
export function isRegional(track) {
  return (track.languages || []).some((l) => INDIAN.has(l)) || (track.regions || []).length > 0
    || track.source === "archive" || track.source === "wikimedia";
}

/** English or international (untagged catalogue music), with real artwork. */
export function isEnglishWithArt(track) {
  if (!isRealArt(track.cover_url)) return false;
  const langs = track.languages || [];
  if (langs.includes("en")) return true;
  return !isRegional(track) && (track.source === "jamendo" || track.source === "audius");
}

/* Spread `b` through `a` in proportion: a a b a a b … */
function interleave(a, b) {
  if (!a.length || !b.length) return [...a, ...b];
  const out = [];
  const total = a.length + b.length;
  let i = 0;
  let j = 0;
  for (let k = 0; k < total; k += 1) {
    // Take from b whenever it has fallen behind its share so far.
    if (j < b.length && (i >= a.length || (j + 1) / b.length <= (k + 1) / total)) out.push(b[j++]);
    else out.push(a[i++]);
  }
  return out;
}

/**
 * The display order of one discovery section.
 * @param tracks    the section's songs (not modified)
 * @param key       a stable name for the section, e.g. "mix:daily_mix"
 * @param options   { now, usedLeads: Set of ids already leading a section }
 */
export function orderForDisplay(tracks, key, { now = Date.now(), usedLeads = null } = {}) {
  if (!Array.isArray(tracks) || tracks.length < 2) return tracks || [];
  const mixed = shuffled(tracks, hashString(`${windowIndex(now)}:${key}`));

  // 1. Up to four English songs with real covers lead, preferring ones not
  //    already leading another section on the same screen.
  const candidates = mixed.filter(isEnglishWithArt);
  const fresh = candidates.filter((t) => !usedLeads?.has(t.id));
  const leads = [...fresh, ...candidates.filter((t) => usedLeads?.has(t.id))].slice(0, LEADS);
  const leadIds = new Set(leads.map((t) => t.id));
  leads.forEach((t) => usedLeads?.add(t.id));

  // 2. The rest: regional spread evenly among the others.
  const rest = mixed.filter((t) => !leadIds.has(t.id));
  const regional = rest.filter(isRegional);
  const others = rest.filter((t) => !isRegional(t));
  return [...leads, ...interleave(others, regional)];
}
