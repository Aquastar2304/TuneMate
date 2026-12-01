// The service worker: reminders (section 6) and opening offline (2.0, 1b).
//
// For reminders it is what makes a real notification rather than an
// in-page toast: it runs with the browser closed, which is the entire
// point of the scheduler. For offline it keeps the app's own files, so the
// app opens with no connection and plays its downloads.

const CACHE = "tunemate-v2";             // the page itself
const ASSETS = "tunemate-assets";        // scripts, styles, fonts, icons
const SHELL = ["/", "/index.html", "/manifest.webmanifest", "/icon-192.png", "/favicon.png"];
const KEEP_ASSETS = 80;                  // old builds' files are dropped beyond this

// Offline (Phase 1b): the app must open with no connection, so its
// downloads can play. That needs the page and the files it loads. The
// built file names change with every release and carry a content hash,
// so they are read from the page when the worker installs, and a cached
// copy of one never goes stale.
async function cacheShell() {
  const cache = await caches.open(CACHE);
  await cache.addAll(SHELL);
  try {
    const html = await (await cache.match("/")).text();
    const files = [...new Set(html.match(/\/assets\/[^"' )]+/g) || [])];
    const assets = await caches.open(ASSETS);
    await assets.addAll(files);
  } catch {
    // The files are also cached as they load, so a miss here is not fatal.
  }
}

async function trimAssets() {
  const assets = await caches.open(ASSETS);
  const keys = await assets.keys();
  await Promise.all(keys.slice(0, Math.max(0, keys.length - KEEP_ASSETS)).map((k) => assets.delete(k)));
}

self.addEventListener("install", (event) => {
  event.waitUntil(cacheShell().then(() => self.skipWaiting()));
});

self.addEventListener("activate", (event) => {
  event.waitUntil(
    caches
      .keys()
      .then((keys) =>
        Promise.all(keys.filter((k) => k !== CACHE && k !== ASSETS).map((k) => caches.delete(k)))
      )
      .then(trimAssets)
      .then(() => self.clients.claim())
  );
});

self.addEventListener("fetch", (event) => {
  const { request } = event;
  const url = new URL(request.url);
  if (request.method !== "GET" || url.origin !== self.location.origin) {
    return;                              // the API and the music hosts go straight out
  }

  // Built files: cache first. Their names change when their content does.
  if (url.pathname.startsWith("/assets/")) {
    event.respondWith(
      caches.match(request).then((hit) => hit || fetch(request).then((response) => {
        if (response.ok) {
          const copy = response.clone();
          caches.open(ASSETS).then((cache) => cache.put(request, copy));
        }
        return response;
      }))
    );
    return;
  }

  // The page: network first, so a new release shows at once; the saved
  // copy when offline.
  event.respondWith(
    fetch(request)
      .then((response) => {
        if (response.ok && request.mode === "navigate") {
          const copy = response.clone();
          caches.open(CACHE).then((cache) => cache.put("/", copy));
        }
        return response;
      })
      .catch(() => caches.match(request, { ignoreSearch: true })
        .then((hit) => hit || (request.mode === "navigate" ? caches.match("/") : undefined))
        .then((hit) => hit || Response.error()))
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
