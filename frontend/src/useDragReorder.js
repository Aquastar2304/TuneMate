import { useRef, useState } from "react";

/* Drag a row to a new place in a list, by mouse or by finger.
 *
 * Two ways to pick a row up:
 *   - its handle (handleProps): straight away, mouse or touch;
 *   - a long press anywhere on the row (rowProps), touch only, so a quick
 *     tap still plays and a swipe still scrolls. A short buzz says "lifted".
 *
 * Built on pointer events, not HTML drag-and-drop, which does nothing on
 * phones. Moves and the release are heard on the window: previewing the new
 * order moves the held row in the page, which drops pointer capture, and a
 * row-only listener would then miss the drop. While a row is held the list
 * scrolls by itself near the top and bottom edges.
 *
 * `drag` is {from, to} while a row is held, else null; the caller previews
 * the list in that order. onDrop(from, to) gets the final positions.
 */

export function moved(list, from, to) {
  const next = [...list];
  const [item] = next.splice(from, 1);
  next.splice(to, 0, item);
  return next;
}

const HOLD_MS = 380;           // long-press before a row lifts
const SLOP_PX = 8;             // movement that means "scrolling", not holding
const EDGE_PX = 70;            // auto-scroll zone at the top and bottom

function scrollParent(node) {
  for (let el = node?.parentElement; el; el = el.parentElement) {
    const { overflowY } = getComputedStyle(el);
    if ((overflowY === "auto" || overflowY === "scroll")
        && el.scrollHeight > el.clientHeight) return el;
  }
  return document.scrollingElement;
}

export function useDragReorder({ listRef, rowSelector, onDrop }) {
  const [drag, setDrag] = useState(null);
  const justDropped = useRef(false);
  const pressing = useRef(null);

  // The drop slot is the number of other rows whose middle is above the
  // finger. Measured against the rows as previewed, it stays stable.
  const slotFor = (clientY) => {
    const rows = [...listRef.current.querySelectorAll(rowSelector)]
      .filter((row) => !row.classList.contains("dragging"));
    return rows.filter((row) => {
      const box = row.getBoundingClientRect();
      return box.top + box.height / 2 < clientY;
    }).length;
  };

  const begin = (index, startY) => {
    let state = { from: index, to: index };
    let lastY = startY;
    setDrag(state);
    document.body.classList.add("is-dragging");
    try { navigator.vibrate?.(14); } catch { /* not everywhere */ }

    const scroller = scrollParent(listRef.current);
    let frame = 0;
    const autoScroll = () => {
      const box = scroller === document.scrollingElement
        ? { top: 0, bottom: window.innerHeight } : scroller.getBoundingClientRect();
      const speed = lastY < box.top + EDGE_PX ? -(box.top + EDGE_PX - lastY)
        : lastY > box.bottom - EDGE_PX ? lastY - (box.bottom - EDGE_PX) : 0;
      if (speed) {
        scroller.scrollTop += Math.max(-18, Math.min(18, speed / 3));
        const to = slotFor(lastY);
        if (to !== state.to) { state = { ...state, to }; setDrag(state); }
      }
      frame = requestAnimationFrame(autoScroll);
    };
    frame = requestAnimationFrame(autoScroll);

    const onMove = (event) => {
      lastY = event.clientY;
      const to = slotFor(event.clientY);
      if (to !== state.to) { state = { ...state, to }; setDrag(state); }
    };
    // Holding a row: the finger moves the row, not the page.
    const noScroll = (event) => { if (event.cancelable) event.preventDefault(); };
    const finish = (commit) => {
      cancelAnimationFrame(frame);
      window.removeEventListener("pointermove", onMove);
      window.removeEventListener("pointerup", onUp);
      window.removeEventListener("pointercancel", onCancel);
      window.removeEventListener("touchmove", noScroll);
      document.body.classList.remove("is-dragging");
      setDrag(null);
      // The release also fires a click on the row; that must not play it.
      justDropped.current = true;
      setTimeout(() => { justDropped.current = false; }, 120);
      if (commit && state.from !== state.to) onDrop(state.from, state.to);
    };
    const onUp = () => finish(true);
    const onCancel = () => finish(false);

    window.addEventListener("pointermove", onMove);
    window.addEventListener("pointerup", onUp);
    window.addEventListener("pointercancel", onCancel);
    window.addEventListener("touchmove", noScroll, { passive: false });
  };

  const handleProps = (index) => ({
    onPointerDown: (event) => {
      event.preventDefault();
      event.stopPropagation();
      begin(index, event.clientY);
    },
  });

  const rowProps = (index) => ({
    onPointerDown: (event) => {
      if (event.pointerType === "mouse") return;
      const inner = event.target.closest("button, a, input");
      if (inner && inner !== event.currentTarget) return;
      const startX = event.clientX;
      const startY = event.clientY;
      const stop = () => {
        clearTimeout(pressing.current?.timer);
        window.removeEventListener("pointermove", watch);
        window.removeEventListener("pointerup", stop);
        window.removeEventListener("pointercancel", stop);
        pressing.current = null;
      };
      const watch = (e) => {
        if (Math.hypot(e.clientX - startX, e.clientY - startY) > SLOP_PX) stop();
      };
      const timer = setTimeout(() => { stop(); begin(index, startY); }, HOLD_MS);
      pressing.current = { timer };
      window.addEventListener("pointermove", watch);
      window.addEventListener("pointerup", stop);
      window.addEventListener("pointercancel", stop);
    },
    // A long press would otherwise open the browser's own menu.
    onContextMenu: (event) => { event.preventDefault(); },
  });

  return { drag, handleProps, rowProps, wasDragged: () => justDropped.current };
}
