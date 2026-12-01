import { useEffect, useSyncExternalStore } from "react";
import { api } from "./api.js";
import { withCover } from "./regionalArt.js";

/* Today's "Made Just For You" collections and daily playlists, shared by
 * Home and the mix screen so they are fetched once per visit.
 *
 * The server keeps them for the listener's whole day, so fetching again is
 * cheap and returns the same lists. "Not for me" removes the song here at
 * once, then tells the server, which leaves it out from then on.
 */

let snapshot = { reco: null, daily: null, error: null, loading: false, loaded: false };
const listeners = new Set();
let pending = null;

function set(patch) {
  snapshot = { ...snapshot, ...patch };
  listeners.forEach((fn) => fn());
}

const withCovers = (mixes) => (mixes || []).map((m) => ({ ...m, tracks: m.tracks.map(withCover) }));

export function loadMixes({ force = false } = {}) {
  if (pending) return pending;
  if (snapshot.loaded && !force) return Promise.resolve(snapshot);
  set({ loading: true, error: null });
  pending = Promise.allSettled([api.recommendations(), api.daily()])
    .then(([reco, daily]) => {
      set({
        reco: reco.status === "fulfilled"
          ? { ...reco.value, collections: withCovers(reco.value.collections) } : snapshot.reco,
        daily: daily.status === "fulfilled"
          ? { ...daily.value, playlists: withCovers(daily.value.playlists) } : snapshot.daily,
        error: reco.status === "rejected" && daily.status === "rejected"
          ? (reco.reason?.message || "Could not load your mixes") : null,
        loading: false,
        loaded: true,
      });
      return snapshot;
    })
    .finally(() => { pending = null; });
  return pending;
}

export function useMixes() {
  const state = useSyncExternalStore(
    (fn) => { listeners.add(fn); return () => listeners.delete(fn); },
    () => snapshot, () => snapshot);
  useEffect(() => { loadMixes(); }, []);
  return state;
}

/** "reco:daily_mix" or "daily:deep_focus" -> that mix, or null. */
export function findMix(state, id) {
  const [where, key] = String(id || "").split(":");
  const list = where === "daily" ? state.daily?.playlists : state.reco?.collections;
  return (list || []).find((m) => m.key === key) || null;
}

/** "Not for me": out of every list now, and never again. */
export async function notForMe(trackId) {
  const drop = (mixes) => (mixes || []).map((m) => ({ ...m, tracks: m.tracks.filter((t) => t.id !== trackId) }));
  set({
    reco: snapshot.reco && { ...snapshot.reco, collections: drop(snapshot.reco.collections) },
    daily: snapshot.daily && { ...snapshot.daily, playlists: drop(snapshot.daily.playlists) },
  });
  await api.recommendationFeedback(trackId, "not_interested");
}

export async function moreLikeThis(trackId) {
  await api.recommendationFeedback(trackId, "more_like_this");
}

/** After Reset recommendations or Clear history: start again. */
export function forgetMixes() {
  snapshot = { reco: null, daily: null, error: null, loading: false, loaded: false };
  listeners.forEach((fn) => fn());
}
