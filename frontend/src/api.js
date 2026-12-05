import { withArt } from "./art.js";
// One place that talks to the backend.
//
// Section 9 gives every error the same shape, so there is exactly one
// place here that unpacks it and exactly one error type to catch.

const ROOT = import.meta.env.VITE_API_BASE || "";
const BASE = ROOT + "/api/v1";
const TOKEN_KEY = "tunemate.token";

// Error codes that mean the stored token is no use any more. The client
// signs out cleanly on these instead of showing a raw error.
export const SESSION_ENDED = new Set([
  "USER_NOT_FOUND", "INVALID_TOKEN", "TOKEN_EXPIRED", "NOT_AUTHENTICATED",
]);

export class ApiError extends Error {
  constructor(code, message, status) {
    super(message);
    this.code = code;
    this.status = status;
  }
}

export const token = {
  get: () => localStorage.getItem(TOKEN_KEY),
  // A new or ended session never sees another account's kept lists.
  set: (value) => { clearCache(); localStorage.setItem(TOKEN_KEY, value); },
  clear: () => { clearCache(); localStorage.removeItem(TOKEN_KEY); },
};

/* Wait for a sleeping backend to wake.
 *
 * The free hosting tier stops the API after about fifteen minutes with no
 * traffic. The next request is held while a fresh container boots and
 * loads two language models, which takes well over the 20 seconds a
 * normal request allows - so the very first call of a visit used to fail
 * with "That took longer than usual" even though nothing was wrong.
 *
 * This polls /health, which needs no token, until it answers. If the
 * server is warm it returns in under a second and the listener never sees
 * a thing; if it is cold, onWaiting fires so the interface can say so.
 */
export async function waitForServer({ onWaiting, maxMs = 150000 } = {}) {
  const began = Date.now();
  // Only announce the wait if it is actually noticeable.
  const notice = setTimeout(() => onWaiting && onWaiting(), 1500);
  try {
    while (Date.now() - began < maxMs) {
      const controller = new AbortController();
      const timer = setTimeout(() => controller.abort(), 70000);
      try {
        const response = await fetch(ROOT + "/health", {
          signal: controller.signal, cache: "no-store",
        });
        clearTimeout(timer);
        if (response.ok) return true;
      } catch {
        clearTimeout(timer);
      }
      await new Promise((resolve) => setTimeout(resolve, 2500));
    }
    return false;
  } finally {
    clearTimeout(notice);
  }
}

async function request(path, { method = "GET", body, timeout = 30000,
                               keepalive = false } = {}) {
  // Never an infinite spinner: the request aborts and screen 1 offers a
  // retry instead (section 10, empty and error states).
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeout);

  let response;
  try {
    response = await fetch(BASE + path, {
      method,
      signal: controller.signal,
      // Lets a last upload finish while the page is being closed.
      keepalive,
      headers: {
        "Content-Type": "application/json",
        ...(token.get() ? { Authorization: `Bearer ${token.get()}` } : {}),
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  } catch (error) {
    clearTimeout(timer);
    if (error.name === "AbortError") {
      throw new ApiError("TIMEOUT", "That took longer than usual.", 0);
    }
    throw new ApiError("OFFLINE", "Cannot reach the server.", 0);
  }
  clearTimeout(timer);

  if (response.status === 204) return null;

  const payload = await response.json().catch(() => null);
  if (!response.ok) {
    const detail = payload && payload.error ? payload.error : {};
    throw new ApiError(
      detail.code || "UNKNOWN",
      detail.message || "Something went wrong.",
      response.status
    );
  }
  // Every song gets a cover: its own, or music artwork drawn for it.
  return withArt(payload);
}

/* Read-only lists that hardly change (regional music, genres, the catalogue
 * browse, reference data) are kept for a few minutes, so going back to a
 * page shows it at once instead of loading it again. Saving preferences
 * clears them, since "Regional for you" depends on the answers. */
const CACHE_MS = 3 * 60 * 1000;
var cache = new Map();          // var: token.clear() may run before this line
function cached(path) {
  const hit = cache.get(path);
  if (hit && Date.now() - hit.at < CACHE_MS) return hit.promise;
  const promise = request(path).catch((error) => { cache.delete(path); throw error; });
  cache.set(path, { at: Date.now(), promise });
  return promise;
}
export function clearCache() { cache.clear(); }

export const api = {
  // Often the first call of a visit, so they get room for a cold start.
  register: (body) =>
    request("/auth/register", { method: "POST", body, timeout: 70000 }),
  // Sign-up in two steps when the server verifies email: start sends a
  // 6-digit code, verify creates the account. Without verification, start
  // answers with the token straight away.
  registerStart: (body) =>
    request("/auth/register/start", { method: "POST", body, timeout: 70000 }),
  registerVerify: (email, code) =>
    request("/auth/register/verify", { method: "POST", body: { email, code }, timeout: 70000 }),
  registerResend: (email) =>
    request("/auth/register/resend", { method: "POST", body: { email }, timeout: 70000 }),
  // Signing in with a code, and a phone on the account (Twilio Verify).
  authMethods: () => request("/auth/methods"),
  codeStart: (body) =>
    request("/auth/code/start", { method: "POST", body, timeout: 70000 }),
  codeVerify: (body) =>
    request("/auth/code/verify", { method: "POST", body, timeout: 70000 }),
  phoneStart: (phone, channel) =>
    request("/auth/me/phone/start", { method: "POST", body: { phone, channel } }),
  phoneVerify: (phone, code) =>
    request("/auth/me/phone/verify", { method: "POST", body: { phone, code } }),
  phoneRemove: () => request("/auth/me/phone", { method: "DELETE" }),
  setAvatar: (image) => request("/auth/me/avatar", { method: "PUT", body: { image } }),
  removeAvatar: () => request("/auth/me/avatar", { method: "DELETE" }),
  deleteHobby: (id) => request(`/hobbies/${id}`, { method: "DELETE" }),
  login: (body) =>
    request("/auth/login", { method: "POST", body, timeout: 70000 }),
  me: () => request("/auth/me"),
  updateMe: (body) => request("/auth/me", { method: "PATCH", body }),

  analyze: (text) =>
    request("/hobbies/analyze", { method: "POST", body: { text }, timeout: 30000 }),
  confirm: (hobbies, rawText) =>
    request("/hobbies/confirm", {
      method: "POST",
      body: { hobbies, raw_text: rawText },
      timeout: 30000,
    }),
  hobbies: () => request("/hobbies"),
  patchHobby: (id, body) => request(`/hobbies/${id}`, { method: "PATCH", body }),
  removeHobby: (id) => request(`/hobbies/${id}`, { method: "DELETE" }),

  playlists: () => request("/playlists"),
  playlist: (id) => request(`/playlists/${id}`),
  refreshPlaylist: (id) =>
    request(`/playlists/${id}/refresh`, { method: "POST", timeout: 30000 }),

  feedback: (body) => request("/feedback/track", { method: "POST", body }),

  // ---------------------------------------------------- the catalogue
  // Everything a listener can browse on their own, as opposed to what
  // the hobby pipeline generates for them.
  browse: ({ q, genre, sort = "recent", playableOnly = false,
             limit = 50, offset = 0 } = {}) => {
    const p = new URLSearchParams({ sort, limit, offset });
    if (q) p.set("q", q);
    if (genre) p.set("genre", genre);
    if (playableOnly) p.set("playable_only", "true");
    return q ? request(`/catalogue/tracks?${p}`) : cached(`/catalogue/tracks?${p}`);
  },
  moodTracks: (mood, limit = 50) =>
    request(`/catalogue/mood/${encodeURIComponent(mood)}?limit=${limit}`),
  genres: (minimum = 3) =>
    cached(`/catalogue/genres?minimum=${minimum}&playable_only=true`),
  searchAll: (q, limit = 20) =>
    request(`/catalogue/search/all?q=${encodeURIComponent(q)}&limit=${limit}`),

  // ----------------------------------------------------- the library
  likes: () => request("/library/likes"),
  like: (trackId) => request(`/library/likes/${trackId}`, { method: "PUT" }),
  unlike: (trackId) =>
    request(`/library/likes/${trackId}`, { method: "DELETE" }),

  myPlaylists: () => request("/library/playlists"),
  myPlaylist: (id) => request(`/library/playlists/${id}`),
  createPlaylist: (body) =>
    request("/library/playlists", { method: "POST", body }),
  updatePlaylist: (id, body) =>
    request(`/library/playlists/${id}`, { method: "PATCH", body }),
  deletePlaylist: (id) =>
    request(`/library/playlists/${id}`, { method: "DELETE" }),
  addToPlaylist: (id, trackIds) =>
    request(`/library/playlists/${id}/tracks`,
            { method: "POST", body: { track_ids: trackIds } }),
  removeFromPlaylist: (id, trackId) =>
    request(`/library/playlists/${id}/tracks/${trackId}`,
            { method: "DELETE" }),
  reorderPlaylist: (id, trackIds) =>
    request(`/library/playlists/${id}/order`,
            { method: "PUT", body: { track_ids: trackIds } }),

  sharePlaylist: (id) =>
    request(`/library/playlists/${id}/share`, { method: "POST" }),
  unsharePlaylist: (id) =>
    request(`/library/playlists/${id}/share`, { method: "DELETE" }),
  // Public: works with no account, which is the point of a share link.
  sharedPlaylist: (token) =>
    request(`/shared/${encodeURIComponent(token)}`),

  // TuneMate 2.0: onboarding answers and listening history.
  reference: () => cached("/reference"),
  preferences: () => request("/me/preferences"),
  savePreferences: (body) => { clearCache(); return request("/me/preferences", { method: "PATCH", body }); },
  sendListening: (events, { keepalive = false } = {}) =>
    request("/me/listening-events", { method: "POST", body: { events }, keepalive }),
  clearListening: () => request("/me/listening-history", { method: "DELETE" }),

  // TuneMate 2.0: regional music (reviewed, openly licensed recordings).
  regionalOverview: (country = "IN", region = null) =>
    cached(`/regional/${country}/overview${region ? `?region=${encodeURIComponent(region)}` : ""}`),
  regionalTracks: ({ country = "IN", region, language, style, q, limit = 40, offset = 0 } = {}) => {
    const params = new URLSearchParams({ limit: String(limit), offset: String(offset) });
    if (region) params.set("region", region);
    if (language) params.set("language", language);
    if (style) params.set("style", style);
    if (q && q.trim()) params.set("q", q.trim());
    return q && q.trim() ? request(`/regional/${country}/tracks?${params}`)
      : cached(`/regional/${country}/tracks?${params}`);
  },
  regionalSearch: (q, country = "IN") =>
    request(`/regional/${country}/search?q=${encodeURIComponent(q)}`),
  regionalForYou: () => cached("/regional/for-you"),

  // TuneMate 2.0: Made Just For You, daily playlists, listening insights.
  recommendations: () => request("/me/recommendations", { timeout: 60000 }),
  recommendationFeedback: (trackId, signal, undo = false) =>
    request("/me/recommendations/feedback", { method: "POST", body: { track_id: trackId, signal, undo } }),
  resetRecommendations: () => request("/me/recommendations", { method: "DELETE" }),
  daily: () => request("/me/daily", { timeout: 60000 }),
  // Notifications (in the app) and "Jump back in".
  notifications: () => request("/me/notifications"),
  unreadNotifications: () => request("/me/notifications/unread"),
  readNotification: (id) => request(`/me/notifications/${id}/read`, { method: "POST" }),
  readAllNotifications: () => request("/me/notifications/read-all", { method: "POST" }),
  recentItems: () => request("/me/recent-items"),
  insights: (period = "all") => request(`/me/insights?period=${encodeURIComponent(period)}`),
  recap: (month) => request(`/me/insights/recap/${encodeURIComponent(month)}`),

  recent: () => request("/library/recent"),
  logPlay: (trackId) =>
    request(`/library/recent/${trackId}`, { method: "POST" }),
  // NOT usable as an <audio src>. This endpoint requires the bearer token,
  // and an audio element cannot send request headers: the browser sends a
  // bare GET, gets 401, and nothing plays. Play track.audio_url instead,
  // which the playlist payload already carries. Use this only from fetch().
  streamUrl: (trackId) => `${BASE}/tracks/${trackId}/stream`,

  // Recorded Songs (screens/Record.jsx, screens/RecordedSongs.jsx). Private;
  // each version plays from a signed link the list hands out.
  recordings: () => request("/me/recordings"),
  createRecording: (body) => request("/me/recordings", { method: "POST", body }),
  editRecording: (id, body) => request(`/me/recordings/${id}`, { method: "PATCH", body }),
  deleteRecording: (id) => request(`/me/recordings/${id}`, { method: "DELETE" }),
  uploadRecording: (id, version, blob, onProgress) => upload(`/me/recordings/${id}/files/${version}`, blob, onProgress),
};

/** A path the server handed out (a signed recording link), as a full address. */
export const apiUrl = (path) => (/^https?:/.test(path) ? path : ROOT + path);

/* Sending a file, with progress (fetch can't report upload progress). */
function upload(path, blob, onProgress = () => {}) {
  return new Promise((resolve, reject) => {
    const xhr = new XMLHttpRequest();
    xhr.open("PUT", BASE + path);
    xhr.timeout = 180000;
    xhr.setRequestHeader("Content-Type", blob.type || "application/octet-stream");
    if (token.get()) xhr.setRequestHeader("Authorization", `Bearer ${token.get()}`);
    xhr.upload.onprogress = (e) => { if (e.lengthComputable) onProgress(e.loaded / e.total); };
    xhr.onload = () => {
      let payload = null;
      try { payload = JSON.parse(xhr.responseText); } catch { /* not JSON */ }
      if (xhr.status >= 200 && xhr.status < 300) { onProgress(1); resolve(payload); return; }
      const detail = payload?.error || {};
      reject(new ApiError(detail.code || "UNKNOWN", detail.message || "The upload failed.", xhr.status));
    };
    xhr.onerror = () => reject(new ApiError("OFFLINE", "Cannot reach the server.", 0));
    xhr.ontimeout = () => reject(new ApiError("TIMEOUT", "The upload took too long.", 0));
    xhr.send(blob);
  });
}

export const MOODS = [
  "energetic",
  "focus",
  "calm",
  "calm-creative",
  "uplifting",
  "melancholic",
  "neutral",
];

export const DAY_CODES = ["MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN"];

export function browserTimezone() {
  try {
    return Intl.DateTimeFormat().resolvedOptions().timeZone || "UTC";
  } catch {
    return "UTC";
  }
}

export function minutesOfDay(clock) {
  const [h, m] = clock.split(":").map(Number);
  return h * 60 + m;
}

// Minutes until a hobby's window opens next, so the home screen can show
// an Up next banner. Windows that cross midnight are handled by taking
// the modulo rather than special-casing them.
export function minutesUntil(hobby, now = new Date()) {
  if (!hobby.start_time) return null;
  const days = hobby.days || ["DAILY"];
  const nowMinutes = now.getHours() * 60 + now.getMinutes();
  const todayCode = DAY_CODES[(now.getDay() + 6) % 7];

  let best = null;
  for (let offset = 0; offset < 8; offset += 1) {
    const code = DAY_CODES[(DAY_CODES.indexOf(todayCode) + offset) % 7];
    if (!days.includes("DAILY") && !days.includes(code)) continue;
    const delta = offset * 1440 + minutesOfDay(hobby.start_time) - nowMinutes;
    if (delta >= 0 && (best === null || delta < best)) best = delta;
  }
  return best;
}

export function formatGap(minutes) {
  if (minutes === null) return "no time set";
  if (minutes === 0) return "now";
  if (minutes < 60) return `in ${minutes} min`;
  const hours = Math.round(minutes / 60);
  if (hours < 24) return `in ${hours} h`;
  return `in ${Math.round(hours / 24)} d`;
}

export function formatDuration(ms) {
  if (!ms) return "--:--";
  const total = Math.round(ms / 1000);
  return `${Math.floor(total / 60)}:${String(total % 60).padStart(2, "0")}`;
}
