// Registering the service worker and subscribing to Web Push.
//
// iOS only allows this once the app has been added to the home screen,
// which is the known limitation section 8 says to state rather than fight.

import {
  nativePermission, nativeReminders, requestNativePermission, scheduleHobbyReminders,
} from "./reminders.js";

const BASE = (import.meta.env.VITE_API_BASE || "") + "/api/v1";

function urlBase64ToUint8Array(base64) {
  const padded = (base64 + "=".repeat((4 - (base64.length % 4)) % 4))
    .replace(/-/g, "+")
    .replace(/_/g, "/");
  const raw = atob(padded);
  return Uint8Array.from([...raw].map((c) => c.charCodeAt(0)));
}

export const pushSupported = () =>
  "serviceWorker" in navigator && "PushManager" in window && "Notification" in window;

export async function registerServiceWorker(token) {
  if (!("serviceWorker" in navigator)) return null;
  const registration = await navigator.serviceWorker.register("/sw.js");
  // The worker cannot read localStorage, so hand it the token.
  const ready = await navigator.serviceWorker.ready;
  if (token && ready.active) ready.active.postMessage({ type: "TOKEN", token });
  return registration;
}

// The Android app, whatever its version. An app from before the native
// reminder scheduler has the bridge but not the plugin.
const inApp = () => Boolean(window.Capacitor?.isNativePlatform?.());
const OFF_KEY = "tm-reminders-off";
const setOff = (off) => {
  try { if (off) localStorage.setItem(OFF_KEY, "1"); else localStorage.removeItem(OFF_KEY); }
  catch { /* storage blocked */ }
};
const isOff = () => { try { return localStorage.getItem(OFF_KEY) === "1"; } catch { return false; } };

/* The real state of reminders on this device, for this account:
 *   "granted"     on: permission given AND (app) the scheduler is there /
 *                 (browser) a live subscription the server also holds
 *   "default"     off, and can be turned on
 *   "denied"      blocked in the phone's or browser's settings
 *   "update-app"  the installed app is too old for reminders
 *   "unsupported" this browser cannot do push at all
 * Never "granted" unless it would actually work. */
export async function reminderStatus(user, token) {
  if (inApp()) {
    if (!nativeReminders()) return "update-app";
    const permission = await nativePermission();
    if (permission === "denied") return "denied";
    if (permission !== "granted") return "default";
    return isOff() ? "default" : "granted";
  }
  if (!pushSupported()) return "unsupported";
  if (Notification.permission === "denied") return "denied";
  if (Notification.permission !== "granted" || isOff()) return "default";
  try {
    const registration = await navigator.serviceWorker.getRegistration();
    const subscription = await registration?.pushManager.getSubscription();
    if (!subscription) return "default";
    if (!user?.push_enabled && token) {
      // The browser still has it but the server lost it (another account
      // signed in here, or it was cleared): save it back for this account.
      const saved = await fetch(`${BASE}/auth/push-subscription`, {
        method: "PATCH",
        headers: { "Content-Type": "application/json", Authorization: `Bearer ${token}` },
        body: JSON.stringify({ subscription: subscription.toJSON() }),
      });
      if (!saved.ok) return "default";
    }
    return "granted";
  } catch {
    return "default";
  }
}

/* Turn reminders off on this device (Profile switch). */
export async function disableNotifications(token) {
  setOff(true);
  if (inApp()) {
    if (nativeReminders()) await scheduleHobbyReminders([], [], null).catch(() => {});
    return { ok: true };
  }
  try {
    const registration = await navigator.serviceWorker.getRegistration();
    const subscription = await registration?.pushManager.getSubscription();
    await subscription?.unsubscribe();
  } catch { /* already gone */ }
  await fetch(`${BASE}/auth/push-subscription`, {
    method: "PATCH",
    headers: { "Content-Type": "application/json", Authorization: `Bearer ${token}` },
    body: JSON.stringify({ subscription: null }),
  }).catch(() => {});
  return { ok: true };
}

export async function enableNotifications(token) {
  // Inside the Android app: reminders are scheduled on the phone itself
  // (reminders.js), which only needs Android's notification permission.
  if (inApp()) {
    if (!nativeReminders()) {
      return { ok: false, reason: "Reminders show in your Notifications on this version of the app." };
    }
    const permission = await requestNativePermission();
    if (permission !== "granted") {
      return { ok: false, reason: "Allow notifications for TuneMate in your phone's Settings." };
    }
    setOff(false);
    return { ok: true };
  }
  if (!window.isSecureContext) {
    return { ok: false, reason: "Reminders need a secure (https) connection." };
  }
  if (!pushSupported()) {
    return { ok: false, reason: /iPhone|iPad/.test(navigator.userAgent)
      ? "On iPhone, add TuneMate to your Home Screen first, then turn reminders on."
      : "This browser can't show reminders. Try Chrome." };
  }

  const permission = await Notification.requestPermission();
  if (permission !== "granted") {
    return {
      ok: false,
      reason: permission === "denied"
        ? "Notifications are blocked. Allow them for TuneMate in your phone or browser settings, then try again."
        : "Notifications were not turned on.",
    };
  }

  const keyResponse = await fetch(`${BASE}/push/vapid-public-key`);
  const { public_key: publicKey } = await keyResponse.json();
  if (!publicKey) {
    return { ok: false, reason: "The server has no VAPID key configured." };
  }

  const registration = await registerServiceWorker(token);
  const subscription =
    (await registration.pushManager.getSubscription()) ||
    (await registration.pushManager.subscribe({
      userVisibleOnly: true,
      applicationServerKey: urlBase64ToUint8Array(publicKey),
    }));

  const saved = await fetch(`${BASE}/auth/push-subscription`, {
    method: "PATCH",
    headers: {
      "Content-Type": "application/json",
      Authorization: `Bearer ${token}`,
    },
    body: JSON.stringify({ subscription: subscription.toJSON() }),
  });
  if (!saved.ok) {
    return { ok: false, reason: "Could not save the subscription." };
  }
  setOff(false);
  return { ok: true };
}

// A first guess before reminderStatus() has answered.
export const notificationState = () => "default";
