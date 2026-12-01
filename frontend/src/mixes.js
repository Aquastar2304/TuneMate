import { useEffect, useSyncExternalStore } from "react";
import { api } from "./api.js";
import { withCover } from "./regionalArt.js";
import { orderForDisplay, windowIndex } from "./displayOrder.js";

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

/* Display order (displayOrder.js): each mix is shuffled for the current
 * 4.5-hour window, English songs with real covers first, regional songs
 * spread through. One shared set keeps a song from opening two mixes.
 * Only the order shown changes; the server's lists are untouched. */
function arrange(mixes, prefix, usedLeads) {
  return (mixes || []).map((m) => ({
    ...m, tracks: orderForDisplay(m.tracks.map(withCover), `${prefix}:${m.key}`, { usedLeads }),
  }));
}

/* Leads already used on Home by the mixes, for the other rows there. */
export let mixLeads = new Set();

export function loadMixes({ force = false } = {}) {
  if (pending) return pending;
  if (snapshot.loaded && !force) return Promise.resolve(snapshot);
  set({ loading: true, error: null });
  pending = Promise.allSettled([api.recommendations(), api.daily()])
    .then(([reco, daily]) => {
      const usedLeads = new Set();
      const recoOut = reco.status === "fulfilled"
        ? { ...reco.value, collections: arrange(reco.value.collections, "mix", usedLeads) } : snapshot.reco;
      const dailyOut = daily.status === "fulfilled"
        ? { ...daily.value, playlists: arrange(daily.value.playlists, "daily", usedLeads) } : snapshot.daily;
      mixLeads = usedLeads;
      set({
        window: windowIndex(),
        reco: recoOut,
        daily: dailyOut,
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
  // A new 4.5-hour window (app left open, or reopened later): new order.
  useEffect(() => { loadMixes({ force: snapshot.loaded && snapshot.window !== windowIndex() }); }, []);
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
