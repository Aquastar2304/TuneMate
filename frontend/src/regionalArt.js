import { useEffect, useState } from "react";
import { api } from "./api.js";

import { songArt } from "./art.js";

/* Regional music helpers (TuneMate 2.0). */

/* A track ready to show and play: its own art, or music artwork drawn for
 * it (art.js). Kept for the screens that call it; api.js already does this
 * for everything the server sends. */
export function withCover(track) {
  return track.cover_url ? track : { ...track, cover_url: songArt(track) };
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
