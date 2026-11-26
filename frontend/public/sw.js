// The whole notification half of the client (section 6).
//
// The service worker is what makes this a real notification rather than
// an in-page toast: it runs with the browser closed, which is the entire
// point of the scheduler.

const CACHE = "tunemate-v1";
const SHELL = ["/", "/index.html", "/manifest.webmanifest"];

self.addEventListener("install", (event) => {
  event.waitUntil(
    caches.open(CACHE).then((cache) => cache.addAll(SHELL)).then(() =>
      self.skipWaiting()
    )
  );
});

self.addEventListener("activate", (event) => {
  event.waitUntil(
    caches
      .keys()
      .then((keys) =>
        Promise.all(keys.filter((k) => k !== CACHE).map((k) => caches.delete(k)))
      )
      .then(() => self.clients.claim())
  );
});

// Network first, falling back to cache, so an offline visit still gets
// the shell and the client can show its cached playlists.
self.addEventListener("fetch", (event) => {
  const { request } = event;
  if (request.method !== "GET" || new URL(request.url).origin !== self.location.origin) {
    return;
  }
  event.respondWith(
    fetch(request)
      .then((response) => {
        if (response.ok && request.mode === "navigate") {
          const copy = response.clone();
          caches.open(CACHE).then((cache) => cache.put(request, copy));
        }
        return response;
      })
      .catch(() => caches.match(request).then((hit) => hit || caches.match("/")))
  );
});

self.addEventListener("push", (event) => {
  const d = event.data.json();
  event.waitUntil(
    self.registration.showNotification(d.title, {
      body: d.body,
      data: d.data,
      tag: `hobby-${d.data.hobby_id}`,
      badge: "/icon-192.png",
      // The playlist's cover where the platform shows one; else the app icon.
      icon: d.image || "/icon-192.png",
      image: d.image || undefined,
      actions: [
        { action: "play", title: "Play" },
        { action: "skip", title: "Not now" },
      ],
    })
  );
});

self.addEventListener("notificationclick", (event) => {
  event.notification.close();
  const data = event.notification.data || {};
  // Tapping the body counts as acceptance; only "Not now" is a dismissal.
  const response = event.action === "skip" ? "dismissed" : "accepted";

  // This is the accept/skip signal the notification acceptance rate is
  // computed from (section 13), so it is reported before anything else.
  event.waitUntil(
    (async () => {
      const token = await readToken();
      await fetch("/api/v1/feedback/notification", {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          ...(token ? { Authorization: `Bearer ${token}` } : {}),
        },
        body: JSON.stringify({ hobby_id: data.hobby_id, response }),
      }).catch(() => {});

      if (response === "accepted" && data.playlist_id) {
        const open = await self.clients.matchAll({
          type: "window",
          includeUncontrolled: true,
        });
        const target = `/?playlist=${data.playlist_id}`;
        if (open.length) {
          await open[0].focus();
          open[0].postMessage({ type: "OPEN_PLAYLIST", playlistId: data.playlist_id });
        } else {
          await self.clients.openWindow(target);
        }
      }
    })()
  );
});

// A service worker cannot read localStorage, so the page hands its token
// over on registration and it is kept in a cache entry.
let cachedToken = null;
self.addEventListener("message", (event) => {
  if (event.data && event.data.type === "TOKEN") {
    cachedToken = event.data.token;
  }
});

async function readToken() {
  return cachedToken;
}
