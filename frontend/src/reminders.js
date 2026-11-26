/* Hobby reminders scheduled on the phone itself (the Android app).
 *
 * The app's web view has no web push, and a server-sent reminder needs the
 * server awake at the right minute. So inside the app, each hobby's times
 * are handed to Android's own notification scheduler: at 6:00 every
 * running day the phone shows "Time for running" with the first songs of
 * that hobby's playlist and a Play now button, even with the app closed,
 * the server asleep or the phone offline.
 *
 * Uses the official Capacitor LocalNotifications plugin through the bridge
 * Capacitor injects into the page, so the website needs no Capacitor code.
 * In a normal browser none of this exists and every call is a no-op; the
 * browser gets server push instead (push.js).
 */

const PLUGIN = "LocalNotifications";
const CHANNEL = "hobby-reminders";
const ACTION_TYPE = "HOBBY_REMINDER";
const ID_BASE = 700000;                 // our notifications: 700000 and up
// Capacitor numbers weekdays from Sunday = 1.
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
  try {
    const { display } = await call("checkPermissions");
    return display === "granted" ? "granted" : display === "denied" ? "denied" : "default";
  } catch {
    return "default";
  }
}

export async function requestNativePermission() {
  if (!bridge()) return "unsupported";
  try {
    const { display } = await call("requestPermissions");
    return display === "granted" ? "granted" : "denied";
  } catch {
    return "denied";
  }
}

/* Which weekdays a hobby's `days` list means. */
function weekdaysFor(days = []) {
  const set = new Set();
  for (const day of days) {
    if (day === "DAILY") return null;                  // every day
    if (day === "WEEKDAYS") WEEKDAYS.forEach((d) => set.add(d));
    else if (day === "WEEKENDS") WEEKEND.forEach((d) => set.add(d));
    else if (WEEKDAY[day]) set.add(day);
  }
  return set.size ? [...set] : null;
}

function message(hobby, playlist, songs) {
  const activity = hobby.activity.charAt(0).toUpperCase() + hobby.activity.slice(1);
  const up = songs.length ? ` Up first: ${songs.join(" · ")}.` : "";
  return {
    title: `Time for ${hobby.activity}`,
    body: `${playlist ? playlist.name : `${activity} mix`} is ready.${up}`,
  };
}

/* Replace every scheduled reminder with one set built from `hobbies`.
 * `loadPlaylist(id)` fetches a playlist with its tracks, for the titles. */
export async function scheduleHobbyReminders(hobbies, playlists, loadPlaylist) {
  if (!bridge()) return { scheduled: 0 };
  if ((await nativePermission()) !== "granted") return { scheduled: 0 };

  try {
    await call("createChannel", {
      id: CHANNEL, name: "Hobby reminders",
      description: "When a hobby starts, with music for it",
      importance: 4, visibility: 1, vibration: true,
    });
  } catch { /* Android 7 and older have no channels */ }
  try {
    await call("registerActionTypes", {
      types: [{ id: ACTION_TYPE, actions: [{ id: "play", title: "Play now", foreground: true }] }],
    });
  } catch { /* the notification still works without the button */ }

  // Clear ours, then schedule afresh: hobbies may have changed.
  try {
    const { notifications = [] } = await call("getPending");
    const ours = notifications.filter((n) => n.id >= ID_BASE).map((n) => ({ id: n.id }));
    if (ours.length) await call("cancel", { notifications: ours });
  } catch { /* nothing pending */ }

  const notifications = [];
  for (const hobby of hobbies) {
    if (!hobby.start_time || hobby.notifications_on === false || !hobby.id) continue;
    const [hour, minute] = hobby.start_time.split(":").map(Number);
    const playlist = playlists.find((p) => p.hobby_id === hobby.id) || null;
    let songs = [];
    if (playlist) {
      try {
        const detail = await loadPlaylist(playlist.id);
        songs = (detail.tracks || [])
          .filter((t) => t.playable ?? Boolean(t.audio_url))
          .slice(0, 2).map((t) => t.title);
      } catch { /* the reminder still goes, without titles */ }
    }
    const { title, body } = message(hobby, playlist, songs);
    const base = {
      title, body, largeBody: body,
      channelId: CHANNEL, actionTypeId: ACTION_TYPE,
      smallIcon: "ic_stat_tunemate", iconColor: "#a78bfa",
      extra: { playlistId: playlist?.id ?? null, hobbyId: hobby.id },
    };
    const days = weekdaysFor(hobby.days);
    if (!days) {
      notifications.push({ ...base, id: ID_BASE + hobby.id * 10,
        schedule: { on: { hour, minute }, allowWhileIdle: true } });
    } else {
      for (const day of days) {
        notifications.push({ ...base, id: ID_BASE + hobby.id * 10 + WEEKDAY[day],
          schedule: { on: { weekday: WEEKDAY[day], hour, minute }, allowWhileIdle: true } });
      }
    }
  }
  if (notifications.length) await call("schedule", { notifications });
  return { scheduled: notifications.length };
}

/* A reminder was tapped, or its Play now button. */
export function onReminderOpened(handler) {
  const cap = bridge();
  if (!cap || !cap.addListener) return () => {};
  const listener = cap.addListener(PLUGIN, "localNotificationActionPerformed",
    (event) => handler(event?.notification?.extra || {}, event?.actionId));
  return () => listener?.remove?.();
}
