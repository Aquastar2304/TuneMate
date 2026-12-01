/* What was actually listened to (TuneMate 2.0, phase 1).
 *
 * One "play" runs from the moment a track becomes current until the next
 * track, the end of the track, or the page closing. While it runs, only
 * time that really passed with the audio playing is counted: a seek jumps
 * `currentTime` but adds nothing, and a paused track adds nothing.
 *
 * When a play ends it becomes an event:
 *   complete  the track reached its end
 *   skip      moved on before SKIP_SECONDS
 *   partial   moved on after that
 *   stopped   the page closed / playback was cleared mid-track
 * and goes into a small queue kept in localStorage, sent in batches. A
 * failed upload stays queued and is retried; the server ignores an event
 * it already has (same client_id), so a retry can never double-count.
 *
 * Each event remembers which account it belongs to (the token's subject),
 * so if someone else signs in on the same device their uploads never carry
 * another person's listening.
 *
 * When the server answers "personalisation_off" (they turned it off, or
 * are in the under-18 group) the tracker stops recording and drops the
 * queue, until `resume()` is called.
 */

export const SKIP_SECONDS = 30;
export const QUEUE_KEY = "tm-listen-queue";
export const MAX_QUEUE = 500;
export const BATCH = 100;
// A timeupdate gap longer than this is a seek or a stall, not listening.
const MAX_STEP_SECONDS = 3;

const memoryStorage = () => {
  const data = {};
  return {
    getItem: (k) => (k in data ? data[k] : null),
    setItem: (k, v) => { data[k] = String(v); },
    removeItem: (k) => { delete data[k]; },
  };
};

function defaultStorage() {
  try {
    const probe = "__tm_probe";
    window.localStorage.setItem(probe, "1");
    window.localStorage.removeItem(probe);
    return window.localStorage;
  } catch {
    return memoryStorage();
  }
}

/* The account a token belongs to: the JWT's `sub`, read without
 * verifying (the server verifies; this only keeps queues apart). */
export function tokenOwner(token) {
  if (!token) return null;
  try {
    const part = token.split(".")[1].replace(/-/g, "+").replace(/_/g, "/");
    const payload = JSON.parse(atob(part + "=".repeat((4 - (part.length % 4)) % 4)));
    return payload.sub != null ? String(payload.sub) : null;
  } catch {
    return null;
  }
}

function defaultOwner() {
  try { return tokenOwner(window.localStorage.getItem("tunemate.token")); }
  catch { return null; }
}

function defaultId() {
  if (typeof crypto !== "undefined" && crypto.randomUUID) return crypto.randomUUID();
  return `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 12)}`;
}

/* "hobby:12", "playlist:3", "liked" - the shape the server accepts. */
export function contextKey(meta) {
  if (!meta || !meta.kind) return null;
  const kind = String(meta.kind).toLowerCase().replace(/[^a-z_]/g, "_").slice(0, 20);
  if (!kind) return null;
  if (meta.id === undefined || meta.id === null || meta.id === "") return kind;
  const id = String(meta.id).replace(/[^A-Za-z0-9_-]/g, "-").slice(0, 40);
  return id ? `${kind}:${id}` : kind;
}

export function createListeningTracker({
  send,
  storage = defaultStorage(),
  now = () => Date.now(),
  newId = defaultId,
  owner = defaultOwner,
  online = () => (typeof navigator === "undefined" ? true : navigator.onLine !== false),
} = {}) {
  let current = null;        // {track_id, started_at, seconds, last, context, offline, owner}
  let paused = false;        // server said personalisation is off
  let sending = null;        // the upload in flight, if any

  const readQueue = () => {
    try {
      const raw = JSON.parse(storage.getItem(QUEUE_KEY) || "[]");
      return Array.isArray(raw) ? raw : [];
    } catch {
      return [];
    }
  };
  const writeQueue = (queue) => {
    try {
      if (queue.length) storage.setItem(QUEUE_KEY, JSON.stringify(queue.slice(-MAX_QUEUE)));
      else storage.removeItem(QUEUE_KEY);
    } catch { /* storage full or blocked: events are best-effort */ }
  };

  const finish = (outcome) => {
    const play = current;
    current = null;
    if (!play || paused) return null;
    const seconds = Math.round(play.seconds);
    // A track that never really played (blocked autoplay, instant skip)
    // says nothing about taste.
    if (seconds < 1 && outcome !== "complete") return null;
    const event = {
      client_id: newId(),
      owner: play.owner,
      track_id: play.track_id,
      started_at: play.started_at,
      seconds,
      outcome: outcome || (seconds < SKIP_SECONDS ? "skip" : "partial"),
      context: play.context,
      offline: play.offline,
    };
    writeQueue([...readQueue(), event]);
    return event;
  };

  const tracker = {
    /* A new track became current: close the previous play, start this one. */
    begin(track, meta = null) {
      finish(null);
      if (!track || track.id == null || paused) return;
      // Signed out (a shared playlist opened without an account): there is
      // nobody to record for.
      const who = owner();
      if (!who) return;
      current = {
        track_id: track.id,
        started_at: new Date(now()).toISOString(),
        seconds: 0,
        last: null,
        context: contextKey(meta),
        offline: !online(),
        owner: who,
      };
    },

    /* Called on every timeupdate. Only real, playing time counts. */
    progress(currentTime, playing, duration = 0) {
      if (!current || !Number.isFinite(currentTime)) return;
      const last = current.last;
      current.last = currentTime;
      if (last === null || !playing) return;
      const step = currentTime - last;
      if (step > 0 && step <= MAX_STEP_SECONDS) {
        current.seconds += step;
      } else if (step < -5 && duration > 0 && last >= duration - 2 && currentTime < 2) {
        // Repeat-one loops without an "ended" event: one full play ended,
        // the next one starts.
        const track = { id: current.track_id };
        const context = current.context;
        finish("complete");
        tracker.begin(track, null);
        if (current) { current.context = context; current.last = currentTime; }
      }
    },

    ended() { finish("complete"); },
    stop() { finish("stopped"); },

    /* Send what this account has queued, at most BATCH at a time. */
    async flush({ keepalive = false } = {}) {
      if (sending) return sending;
      const me = owner();
      if (!me || paused) return null;
      const mine = readQueue().filter((e) => e.owner === me).slice(0, BATCH);
      if (!mine.length) return null;
      const payload = mine.map(({ owner: _owner, ...event }) => event);
      sending = (async () => {
        try {
          const result = await send(payload, { keepalive });
          const sent = new Set(mine.map((e) => e.client_id));
          if (result && result.reason === "personalisation_off") {
            paused = true;
            current = null;
            writeQueue(readQueue().filter((e) => e.owner !== me));
          } else {
            writeQueue(readQueue().filter((e) => !sent.has(e.client_id)));
          }
          return result;
        } catch {
          return null;                      // stays queued; tried again later
        } finally {
          sending = null;
        }
      })();
      return sending;
    },

    /* Personalisation was turned back on. */
    resume() { paused = false; },
    pause() { paused = true; current = null; },
    isPaused: () => paused,
    pending: () => readQueue(),
    currentPlay: () => (current ? { ...current } : null),
  };
  return tracker;
}
