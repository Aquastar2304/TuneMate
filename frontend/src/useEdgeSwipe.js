import { useEffect } from "react";

/* Swipe in from the left edge to go back, as in a native app.
 *
 * Start a touch within EDGE px of the left edge and drag right: a round
 * arrow follows the finger and fills in once far enough; let go there and
 * `onBack` runs (the app's history-based back). Anything else cancels it:
 * a mostly vertical move (that is a scroll), a touch that starts on a
 * slider (volume, seek), a drag handle or the photo cropper, a sideways
 * row that can still scroll back (so the swipe scrolls the row instead),
 * and any time a popup is open or a song is being dragged. A sideways row
 * already at its start does not block it: there is nothing to scroll back.
 *
 * On Android with gesture navigation the system takes the very edge for
 * its own back gesture and reports it as Back; with button navigation this
 * swipe is the gesture. Either way it ends in the same back() of
 * navigation.js, which counts one gesture once even if both report it.
 */
const EDGE = 28;
const TRIGGER = 76;
const BLOCKERS = 'input[type="range"], .crop-frame, .grip, select, textarea';
const ROWS = '.no-swipe, .chips, .swipe, .hs-track, .mix-row, .tiles';

/* A sideways row under the finger that can still move back to the left. */
function rowCanScrollBack(target) {
  let el = target.closest && target.closest(ROWS);
  while (el) {
    if (el.scrollLeft > 2) return true;
    el = el.parentElement && el.parentElement.closest(ROWS);
  }
  return false;
}

export default function useEdgeSwipe(onBack) {
  useEffect(() => {
    let start = null;
    let arrow = null;

    const cleanup = () => {
      arrow?.remove();
      arrow = null;
      start = null;
    };
    const busy = () => document.body.classList.contains("modal-open")
      || document.body.classList.contains("is-dragging")
      || document.querySelector(".bin-layer");

    const onStart = (e) => {
      if (e.touches.length !== 1 || busy()) return;
      const t = e.touches[0];
      if (t.clientX > EDGE) return;
      if (e.target.closest && e.target.closest(BLOCKERS)) return;
      if (rowCanScrollBack(e.target)) return;
      start = { x: t.clientX, y: t.clientY, active: false };
    };

    const onMove = (e) => {
      if (!start) return;
      const t = e.touches[0];
      const dx = t.clientX - start.x;
      const dy = t.clientY - start.y;
      if (!start.active) {
        if (Math.abs(dy) > 12 && Math.abs(dy) > dx) { start = null; return; }   // a scroll
        if (dx > 10 && dx > Math.abs(dy) * 1.3) {
          start.active = true;
          arrow = document.createElement("div");
          arrow.className = "swipe-back";
          arrow.innerHTML = '<svg viewBox="0 0 24 24" width="22" height="22" fill="none" '
            + 'stroke="currentColor" stroke-width="2.6" stroke-linecap="round" '
            + 'stroke-linejoin="round"><path d="m15 18-6-6 6-6"/></svg>';
          document.body.appendChild(arrow);
        } else {
          return;
        }
      }
      if (e.cancelable) e.preventDefault();      // the page does not scroll meanwhile
      const pull = Math.min(dx, TRIGGER + 24);
      const ready = dx >= TRIGGER;
      arrow.style.transform =
        `translate(${pull - 48}px, ${t.clientY - 24}px) scale(${0.7 + 0.3 * Math.min(1, dx / TRIGGER)})`;
      arrow.classList.toggle("ready", ready);
    };

    const onEnd = () => {
      if (!start) return;
      const go = start.active && arrow?.classList.contains("ready");
      cleanup();
      if (go) onBack();
    };

    window.addEventListener("touchstart", onStart, { passive: true });
    window.addEventListener("touchmove", onMove, { passive: false });
    window.addEventListener("touchend", onEnd);
    window.addEventListener("touchcancel", cleanup);
    return () => {
      window.removeEventListener("touchstart", onStart);
      window.removeEventListener("touchmove", onMove);
      window.removeEventListener("touchend", onEnd);
      window.removeEventListener("touchcancel", cleanup);
      cleanup();
    };
  }, [onBack]);
}
