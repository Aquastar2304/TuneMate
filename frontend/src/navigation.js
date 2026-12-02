import { useCallback, useEffect, useRef, useState } from "react";

/* Navigation for the whole app: one history, walked the same way by every
 * kind of "back".
 *
 * Screens are hash routes (#/name/id/extra), so each screen opened is a real
 * browser history entry. Each entry carries its position in this session's
 * history in history.state.idx, so the app always knows whether there is a
 * screen behind the current one. The full-screen player is an entry too (same
 * address, history.state.overlay = "player"), so going back closes it and
 * leaves you on the page you opened it from, with the music still playing.
 *
 * Every kind of back ends in back():
 *   - Android's system Back button and back gesture (Capacitor "backButton"),
 *   - the in-app edge swipe (useEdgeSwipe.js),
 *   - the browser's Back button (it moves the history itself; we follow),
 *   - the app's own Back buttons.
 * back() closes an open popup first, then steps back one entry; only on the
 * root screen with nothing behind it does it report "nowhere to go", and only
 * then does the Android app go to the background. One gesture can reach the
 * app twice on some phones (the system gesture and the in-page swipe); back()
 * takes the first and ignores a second within BACK_GAP ms.
 *
 * Also kept per history entry, so going back finds a page as it was left:
 *   - the scroll position (useScrollMemory),
 *   - small pieces of page state such as a chosen filter (useEntryState).
 */

const LAST_ROUTE = "tm-last-route";
const LAST_IDX = "tm-last-idx";
const SCROLLS = "tm-scroll";
const BACK_GAP = 300;
export const ROOT = "home";

export function parseHash() {
  const raw = window.location.hash.replace(/^#\/?/, "");
  if (!raw) return { name: ROOT };
  const [name, id, extra] = raw.split("/").map(decodeURIComponent);
  const numeric = Number(id);
  return {
    name,
    id: id !== undefined && id !== "" && !Number.isNaN(numeric) ? numeric : id,
    extra: extra === "" ? undefined : extra,
  };
}

// The screen to come back to after Android closes the app in the background.
const rememberable = (hash) => hash && hash !== "#/" && !hash.startsWith("#/shared/");

function restoreLastRoute() {
  try {
    const saved = localStorage.getItem(LAST_ROUTE);
    if ((!window.location.hash || window.location.hash === "#/") && rememberable(saved)) {
      window.history.replaceState({ idx: 0 }, "", saved);
    }
  } catch { /* storage blocked: start on Home */ }
}

const store = {
  get(key, fallback) {
    try { const v = sessionStorage.getItem(key); return v === null ? fallback : JSON.parse(v); }
    catch { return fallback; }
  },
  set(key, value) {
    try { sessionStorage.setItem(key, JSON.stringify(value)); } catch { /* blocked */ }
  },
};

/** This entry's position in history (0 = where the session started). */
export const currentIdx = () => {
  const s = window.history.state;
  return s && typeof s.idx === "number" ? s.idx : 0;
};
/** A key for this history entry: its position and its address. */
export const entryKey = () => `${currentIdx()}|${window.location.hash || "#/"}`;

let lastBackAt = 0;

/* Open popups, top last. Each registers how it closes (useDismiss), so Back
 * closes the top one. A popup that can't be dismissed (first-run setup)
 * registers nothing to call: Back is then swallowed rather than taken as
 * "leave the app". Found on Android: a dialog with no close-on-backdrop
 * handler used to eat every Back while it was open. */
const dismissers = [];

export function useDismiss(onDismiss) {
  const live = useRef(onDismiss);
  live.current = onDismiss;
  useEffect(() => {
    const entry = { close: () => (live.current ? live.current() : undefined) };
    dismissers.push(entry);
    return () => {
      const at = dismissers.lastIndexOf(entry);
      if (at >= 0) dismissers.splice(at, 1);
    };
  }, []);
}

/* A backdrop with no handler of its own: press its own Cancel-like button. */
function closeScrim(scrim) {
  scrim.dispatchEvent(new MouseEvent("click", { bubbles: true }));
  setTimeout(() => {
    if (!scrim.isConnected) return;
    const buttons = [...scrim.querySelectorAll("button")];
    const cancel = buttons.find((b) => /^(close|cancel|not now|skip|done|no)$/i.test(
      (b.getAttribute("aria-label") || b.textContent || "").trim()));
    cancel?.click();
  }, 0);
}

function remember() {
  try {
    const hash = window.location.hash;
    if (rememberable(hash)) localStorage.setItem(LAST_ROUTE, hash);
    else localStorage.removeItem(LAST_ROUTE);
  } catch { /* storage blocked */ }
}
const overlayHandlers = new Map();      // name -> {open(), close()}

export function useHashRoute() {
  const [route, setRoute] = useState(() => { restoreLastRoute(); return parseHash(); });
  // "forward" for a new screen, "back" / "again" when returning to one.
  const [direction, setDirection] = useState("none");
  const idx = useRef(0);
  const shownHash = useRef(window.location.hash);

  useEffect(() => {
    // The entry the session starts on is the bottom of its history.
    if (!(window.history.state && typeof window.history.state.idx === "number")) {
      window.history.replaceState({ ...(window.history.state || {}), idx: 0 }, "");
    }
    idx.current = currentIdx();
    store.set(LAST_IDX, idx.current);

    // A new screen (state not stamped yet) or a return to one (stamped).
    const onHashChange = () => {
      const state = window.history.state;
      const before = idx.current;
      if (state && typeof state.idx === "number") {
        idx.current = state.idx;
        setDirection(state.idx < before ? "back" : "again");
      } else {
        idx.current = before + 1;
        window.history.replaceState({ ...(state || {}), idx: idx.current }, "");
        setDirection("forward");
      }
      store.set(LAST_IDX, idx.current);
      shownHash.current = window.location.hash;
      setRoute(parseHash());
      remember();
    };

    // Same-address entries (the full-screen player): open or close it to
    // match the entry the browser is now on. Address changes are handled by
    // onHashChange, which fires as well.
    // Browsers fire popstate before hashchange; for a change of address the
    // position is left for onHashChange, which needs the old one to tell
    // Back from Forward.
    const onPopState = (e) => {
      const state = e.state || {};
      if (window.location.hash === shownHash.current && typeof state.idx === "number") {
        idx.current = state.idx;
        store.set(LAST_IDX, idx.current);
      }
      for (const [name, handler] of overlayHandlers) {
        if (state.overlay === name) handler.open();
        else handler.close();
      }
    };

    window.addEventListener("hashchange", onHashChange);
    window.addEventListener("popstate", onPopState);
    return () => {
      window.removeEventListener("hashchange", onHashChange);
      window.removeEventListener("popstate", onPopState);
    };
  }, []);

  const go = useCallback((name, id, extra) => {
    const parts = [name];
    if (id !== undefined && id !== null) parts.push(encodeURIComponent(id));
    if (extra !== undefined && extra !== null) parts.push(encodeURIComponent(extra));
    const hash = "#/" + parts.join("/");
    if (hash === window.location.hash) return;          // no duplicate entry for the same screen
    window.location.hash = hash;
  }, []);

  /** Change this screen's address without adding a history entry (typing
   *  in search: Back then leaves search in one step, not one per letter). */
  const replace = useCallback((name, id, extra) => {
    const parts = [name];
    if (id !== undefined && id !== null && id !== "") parts.push(encodeURIComponent(id));
    if (extra !== undefined && extra !== null) parts.push(encodeURIComponent(extra));
    const hash = "#/" + parts.join("/");
    if (hash === window.location.hash) return;
    window.history.replaceState({ ...(window.history.state || {}), idx: idx.current }, "", hash);
    shownHash.current = hash;
    setDirection("replace");
    setRoute(parseHash());
    remember();
  }, []);

  /**
   * Back one step. Returns false only on the root screen with nothing
   * behind it (the Android app then goes to the background).
   */
  const back = useCallback((fallback = ROOT) => {
    const now = Date.now();
    if (now - lastBackAt < BACK_GAP) return true;       // the same gesture, reported twice
    lastBackAt = now;

    // 1. An open popup closes first (or, if it can't be closed, Back is
    //    used up here and never leaves the app).
    if (dismissers.length) {
      dismissers[dismissers.length - 1].close();
      return true;
    }
    const scrims = document.querySelectorAll(".scrim");
    if (scrims.length) {
      closeScrim(scrims[scrims.length - 1]);
      return true;
    }
    // 2. A screen (or the player) behind this one: go to it.
    if (currentIdx() > 0) {
      window.history.back();
      return true;
    }
    // 3. Opened straight onto an inner screen (a link, a restored screen):
    //    swap it for the fallback in place, so nothing is left to bounce to.
    if (parseHash().name !== fallback) {
      window.history.replaceState({ idx: 0 }, "", "#/" + (fallback === ROOT ? "" : fallback));
      idx.current = 0;
      shownHash.current = window.location.hash;
      setDirection("back");
      setRoute(parseHash());
      return true;
    }
    // 4. The root screen, nothing behind it.
    return false;
  }, []);

  return [route, go, back, direction, replace];
}

/**
 * Make an overlay (the full-screen player) part of history.
 * Returns open() and close(): open() adds an entry; close() goes back over
 * it, so Back, the swipe and the browser all close it the same way.
 */
export function useHistoryOverlay(name, isOpen, setOpen, canOpen = () => true) {
  const live = useRef({ isOpen, setOpen, canOpen });
  live.current = { isOpen, setOpen, canOpen };

  useEffect(() => {
    overlayHandlers.set(name, {
      open: () => {
        // Forward onto a player entry (browser Forward): open it if there is
        // something to show, else step past it.
        if (live.current.canOpen()) live.current.setOpen(true);
        else window.history.back();
      },
      close: () => live.current.setOpen(false),
    });
    return () => overlayHandlers.delete(name);
  }, [name]);

  const open = useCallback(() => {
    if (live.current.isOpen) return;
    const idx = currentIdx() + 1;
    window.history.pushState({ idx, overlay: name }, "", window.location.href);
    store.set(LAST_IDX, idx);
    live.current.setOpen(true);
  }, [name]);

  const close = useCallback(() => {
    if (window.history.state?.overlay === name) window.history.back();    // popstate closes it
    else live.current.setOpen(false);
  }, [name]);

  return [open, close];
}

/**
 * Keep each history entry's scroll position: a new screen starts at the
 * top, a screen returned to scrolls back to where it was, waiting for its
 * content to load (but never fighting the listener's own scrolling).
 */
export function useScrollMemory(scrollerSelector, routeKey, direction) {
  const positions = useRef(store.get(SCROLLS, {}));

  useEffect(() => {
    // Listened for on the document (scroll events don't bubble, so in the
    // capture phase): the scroller may not exist yet when this starts, while
    // the app is still loading.
    let timer = null;
    const onScroll = (e) => {
      const el = e.target;
      if (!(el instanceof Element) || !el.matches(scrollerSelector)) return;
      positions.current[entryKey()] = el.scrollTop;
      clearTimeout(timer);
      timer = setTimeout(() => {
        // Keep the store small: the 60 most recent entries.
        const keys = Object.keys(positions.current);
        if (keys.length > 60) keys.slice(0, keys.length - 60).forEach((k) => delete positions.current[k]);
        store.set(SCROLLS, positions.current);
      }, 250);
    };
    document.addEventListener("scroll", onScroll, { passive: true, capture: true });
    return () => { document.removeEventListener("scroll", onScroll, { capture: true }); clearTimeout(timer); };
  }, [scrollerSelector]);

  useEffect(() => {
    const el = document.querySelector(scrollerSelector);
    if (!el) return undefined;
    const target = direction === "back" || direction === "again" ? (positions.current[entryKey()] || 0) : 0;
    if (target <= 0) { el.scrollTop = 0; return undefined; }
    let stopped = false;
    const stop = () => { stopped = true; };
    el.addEventListener("touchstart", stop, { passive: true, once: true });
    el.addEventListener("wheel", stop, { passive: true, once: true });
    const began = Date.now();
    let retry = null;
    const step = () => {
      if (stopped) return;
      el.scrollTop = target;
      // Content still loading: keep trying for a moment.
      if (Math.abs(el.scrollTop - target) > 2 && Date.now() - began < 2500) retry = setTimeout(step, 60);
    };
    retry = setTimeout(step, 0);
    return () => {
      stopped = true;
      clearTimeout(retry);
      el.removeEventListener("touchstart", stop);
      el.removeEventListener("wheel", stop);
    };
  }, [routeKey]);   // eslint-disable-line react-hooks/exhaustive-deps
}

/**
 * useState that belongs to this history entry: a filter or tab chosen on a
 * page is still chosen when the listener comes back to that page.
 */
export function useEntryState(name, initial) {
  const key = useRef(null);
  if (key.current === null) key.current = `tm-entry:${entryKey()}:${name}`;
  const [value, setValue] = useState(() => store.get(key.current, initial));
  useEffect(() => { store.set(key.current, value); }, [value]);
  return [value, setValue];
}
