import { useEffect, useState } from "react";

/* The current time, kept fresh so "starts in 4 min" counts down on its own.
 *
 * Ticks every `everyMs` (15 s by default: a minute-level countdown never
 * looks stale), and at once when the app comes back to the foreground,
 * since timers are paused while the phone is locked or the app is hidden.
 */
export default function useNow(everyMs = 15000) {
  const [now, setNow] = useState(() => new Date());

  useEffect(() => {
    const tick = () => setNow(new Date());
    const timer = setInterval(tick, everyMs);
    const onVisible = () => { if (document.visibilityState === "visible") tick(); };
    document.addEventListener("visibilitychange", onVisible);
    window.addEventListener("focus", tick);
    return () => {
      clearInterval(timer);
      document.removeEventListener("visibilitychange", onVisible);
      window.removeEventListener("focus", tick);
    };
  }, [everyMs]);

  return now;
}
