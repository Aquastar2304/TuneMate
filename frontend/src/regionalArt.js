import { useEffect, useState } from "react";
import { api } from "./api.js";

/* Regional music helpers (TuneMate 2.0).
 *
 * Openly licensed field and archive recordings rarely come with artwork,
 * so a regional song gets a generated cover instead of a blank square:
 * the colour of its style and the first letter of its language in that
 * language's own script. It is plainly a design, never a fake album cover.
 */

const STYLE_HUES = {
  folk: 28, classical: 262, devotional: 42, traditional: 12,
  regional_pop: 320, indie: 190, instrumental: 160, modern_regional: 280,
};

// A letter in each language's own script (Latin for English/none).
const GLYPHS = {
  as: "অ", bn: "ব", brx: "ब", doi: "ड", en: "A", gu: "ગ", hi: "हि", kn: "ಕ", ks: "ک",
  kok: "को", mai: "मै", ml: "മ", mni: "ꯃ", mr: "म", ne: "ने", or: "ଓ", pa: "ਪ",
  sa: "सं", sat: "ᱥ", sd: "س", ta: "த", te: "తె", ur: "ا", zxx: "♪",
};

const cache = new Map();

export function regionalCover(track) {
  const style = track?.styles?.[0] || "traditional";
  const language = track?.languages?.[0] || "zxx";
  const key = `${style}:${language}`;
  if (cache.has(key)) return cache.get(key);
  const hue = STYLE_HUES[style] ?? 250;
  const glyph = GLYPHS[language] || "♪";
  const svg = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 120 120">'
    + `<defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1">`
    + `<stop offset="0" stop-color="hsl(${hue} 62% 46%)"/>`
    + `<stop offset="1" stop-color="hsl(${(hue + 40) % 360} 55% 18%)"/></linearGradient></defs>`
    + '<rect width="120" height="120" fill="url(#g)"/>'
    + '<circle cx="96" cy="22" r="40" fill="rgba(255,255,255,0.08)"/>'
    + '<text x="60" y="74" text-anchor="middle" font-size="46" font-weight="700" '
    + 'font-family="Noto Sans, Nirmala UI, sans-serif" fill="rgba(255,255,255,0.92)">'
    + glyph.replace(/&/g, "&amp;").replace(/</g, "&lt;") + "</text></svg>";
  const url = "data:image/svg+xml," + encodeURIComponent(svg);
  cache.set(key, url);
  return url;
}

/* A track ready to show and play: its own art, or the generated cover. */
export function withCover(track) {
  return track.cover_url ? track : { ...track, cover_url: regionalCover(track) };
}

/* Where a song came from, for the credit line. */
export function sourceName(track) {
  if (track?.source === "wikimedia") return "Wikimedia Commons";
  if (track?.source === "archive") return "Internet Archive";
  if (track?.source === "audius") return "Audius";
  return "Jamendo, Creative Commons";
}

/* The reference lists (states, languages, styles), fetched once. */
let referencePromise = null;
export function loadReference() {
  if (!referencePromise) {
    referencePromise = api.reference().catch((error) => {
      referencePromise = null;               // try again next time
      throw error;
    });
  }
  return referencePromise;
}

export function useReference() {
  const [ref, setRef] = useState(null);
  useEffect(() => {
    let live = true;
    loadReference().then((r) => { if (live) setRef(r); }).catch(() => {});
    return () => { live = false; };
  }, []);
  return ref;
}

export function labelsFor(ref) {
  const lang = new Map((ref?.languages || []).map((l) => [l.code, l]));
  const region = new Map((ref?.regions?.IN || []).map((r) => [r.code, r.label]));
  const style = new Map((ref?.regional_styles || []).map((s) => [s.key, s.label]));
  return {
    language: (code) => lang.get(code)?.label || code,
    native: (code) => lang.get(code)?.native || "",
    region: (code) => region.get(code) || code,
    style: (key) => style.get(key) || key,
  };
}
