/* Hobby reminders scheduled on the phone itself (the Android app).
 *
 * The app's web view has no web push, and a server-sent reminder needs the
 * server awake at the right minute. So inside the app, each hobby's times
 * go to the app's own native scheduler (ReminderPlugin.java): an exact
 * alarm per reminder, a notification with the hobby's name, one short line
 * and the playlist's cover, and a Play now button. It works with the app
 * closed, the server asleep or the phone offline, and after a reboot.
 *
 * Talks to it through the bridge Capacitor injects into the page, so the
 * website needs no Capacitor code. In a normal browser none of this exists
 * and every call is a no-op; browsers get server push instead (push.js).
 */

const PLUGIN = "Reminders";
const ID_BASE = 700000;
// Weekdays numbered from Sunday = 1, as Android's calendar does.
const WEEKDAY = { SUN: 1, MON: 2, TUE: 3, WED: 4, THU: 5, FRI: 6, SAT: 7 };
const WEEKEND = ["SAT", "SUN"];
const WEEKDAYS = ["MON", "TUE", "WED", "THU", "FRI"];

function bridge() {
  const cap = typeof window !== "undefined" ? window.Capacitor : null;
  if (!cap || !cap.nativePromise) return null;
  if (cap.isNativePlatform && !cap.isNativePlatform()) return null;
  if (cap.isPluginAvailable && !cap.isPluginAvailable(PLUGIN)) return null;
  return cap;
}

const call = (method, options = {}) => bridge().nativePromise(PLUGIN, method, options);

export const nativeReminders = () => Boolean(bridge());

/* "granted" | "denied" | "default", like Notification.permission. */
export async function nativePermission() {
  if (!bridge()) return "unsupported";
  try { return (await call("permission")).state || "default"; } catch { return "default"; }
}

export async function requestNativePermission() {
  if (!bridge()) return "unsupported";
  try { return (await call("requestPermission")).state || "denied"; } catch { return "denied"; }
}

/* Which weekdays a hobby's `days` list means; null for every day. */
function weekdaysFor(days = []) {
  const set = new Set();
  for (const day of days) {
    if (day === "DAILY") return null;
    if (day === "WEEKDAYS") WEEKDAYS.forEach((d) => set.add(d));
    else if (day === "WEEKENDS") WEEKEND.forEach((d) => set.add(d));
    else if (WEEKDAY[day]) set.add(day);
  }
  return set.size ? [...set] : null;
}

/* Replace every scheduled reminder with one set built from `hobbies`.
 * `loadPlaylist(id)` fetches a playlist with its tracks, for the cover. */
export async function scheduleHobbyReminders(hobbies, playlists, loadPlaylist) {
  if (!bridge()) return { scheduled: 0 };
  if ((await nativePermission()) !== "granted") return { scheduled: 0 };

  const reminders = [];
  for (const hobby of hobbies) {
    if (!hobby.start_time || hobby.notifications_on === false || !hobby.id) continue;
    const [hour, minute] = hobby.start_time.split(":").map(Number);
    const playlist = playlists.find((p) => p.hobby_id === hobby.id) || null;
    let cover = playlist?.cover_url || "";
    if (!cover && playlist) {
      try {
        const detail = await loadPlaylist(playlist.id);
        cover = (detail.tracks || []).find((t) => t.cover_url)?.cover_url || "";
      } catch { /* no cover, still a reminder */ }
    }
    const base = {
      title: hobby.activity.charAt(0).toUpperCase() + hobby.activity.slice(1),
      body: "Your mix is ready",
      cover: cover.startsWith("http") ? cover : "",
      playlistId: playlist?.id ?? 0,
      hour, minute,
    };
    const days = weekdaysFor(hobby.days);
    if (!days) {
      reminders.push({ ...base, id: ID_BASE + hobby.id * 10, weekday: 0 });
    } else {
      for (const day of days) {
        reminders.push({ ...base, id: ID_BASE + hobby.id * 10 + WEEKDAY[day], weekday: WEEKDAY[day] });
      }
    }
  }
  return call("schedule", { reminders });
}

/* A reminder was tapped ("open") or its Play now button ("play"). */
export function onReminderOpened(handler) {
  const cap = bridge();
  if (!cap || !cap.addListener) return () => {};
  const listener = cap.addListener(PLUGIN, "reminderOpened",
    (event) => handler({ playlistId: event?.playlistId ?? null }, event?.action));
  return () => listener?.remove?.();
}
