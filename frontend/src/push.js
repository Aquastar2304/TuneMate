// Registering the service worker and subscribing to Web Push.
//
// iOS only allows this once the app has been added to the home screen,
// which is the known limitation section 8 says to state rather than fight.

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

export async function enableNotifications(token) {
  if (!pushSupported()) {
    return { ok: false, reason: "This browser cannot show push notifications." };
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
  return { ok: true };
}

export const notificationState = () =>
  pushSupported() ? Notification.permission : "unsupported";
