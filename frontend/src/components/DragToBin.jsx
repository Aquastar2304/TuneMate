import { useEffect, useRef, useState } from "react";
import { Trash2 } from "lucide-react";
import { createPortal } from "react-dom";

/* Long-press an item, drag it onto the bin, let go: it is deleted, the way
 * apps are removed from a phone's home screen.
 *
 *   const bin = useDragToBin({ onDrop: (item) => ..., ghost: (item) => <... /> });
 *   <div {...bin.bind(item)} className={bin.lifted(item) ? "lifting" : ""}>...</div>
 *   {bin.layer}
 *
 * Works with a finger or a mouse (hold, then drag). A tap still opens the
 * item; a swipe still scrolls; the release after a drag never opens it.
 */
const HOLD_MS = 420;
const SLOP_PX = 9;

export function useDragToBin({ onDrop, ghost }) {
  const [drag, setDrag] = useState(null);     // {item, x, y, over, dropping}
  const binRef = useRef(null);
  const suppressClick = useRef(false);
  const press = useRef(null);

  // While an item is held, the finger moves it, not the page.
  useEffect(() => {
    if (!drag) return undefined;
    const block = (e) => { if (e.cancelable) e.preventDefault(); };
    window.addEventListener("touchmove", block, { passive: false });
    return () => window.removeEventListener("touchmove", block);
  }, [Boolean(drag)]);                        // eslint-disable-line react-hooks/exhaustive-deps

  const overBin = (x, y) => {
    const box = binRef.current?.getBoundingClientRect();
    if (!box) return false;
    const pad = 28;
    return x > box.left - pad && x < box.right + pad && y > box.top - pad && y < box.bottom + pad;
  };

  const lift = (item, x, y) => {
    try { navigator.vibrate?.(18); } catch { /* not everywhere */ }
    suppressClick.current = true;
    setDrag({ item, x, y, over: false, dropping: false });

    const move = (e) => setDrag((d) => d && !d.dropping
      ? { ...d, x: e.clientX, y: e.clientY, over: overBin(e.clientX, e.clientY) } : d);
    const end = (e) => {
      window.removeEventListener("pointermove", move);
      window.removeEventListener("pointerup", end);
      window.removeEventListener("pointercancel", cancel);
      const into = overBin(e.clientX, e.clientY);
      if (into) {
        try { navigator.vibrate?.([12, 40, 24]); } catch { /* not everywhere */ }
        setDrag((d) => d && { ...d, dropping: true });
        setTimeout(() => { setDrag(null); onDrop(item); }, 260);
      } else {
        setDrag(null);
      }
      setTimeout(() => { suppressClick.current = false; }, 80);
    };
    const cancel = () => {
      window.removeEventListener("pointermove", move);
      window.removeEventListener("pointerup", end);
      window.removeEventListener("pointercancel", cancel);
      setDrag(null);
      setTimeout(() => { suppressClick.current = false; }, 80);
    };
    window.addEventListener("pointermove", move);
    window.addEventListener("pointerup", end);
    window.addEventListener("pointercancel", cancel);
  };

  const bind = (item) => ({
    onPointerDown: (e) => {
      if (e.button !== undefined && e.button !== 0) return;
      const x0 = e.clientX, y0 = e.clientY;
      const stop = () => {
        clearTimeout(press.current);
        window.removeEventListener("pointermove", watch);
        window.removeEventListener("pointerup", stop);
        window.removeEventListener("pointercancel", stop);
      };
      const watch = (ev) => { if (Math.hypot(ev.clientX - x0, ev.clientY - y0) > SLOP_PX) stop(); };
      press.current = setTimeout(() => { stop(); lift(item, x0, y0); }, HOLD_MS);
      window.addEventListener("pointermove", watch);
      window.addEventListener("pointerup", stop);
      window.addEventListener("pointercancel", stop);
    },
    // The release after a drag must not open the item underneath.
    onClickCapture: (e) => {
      if (suppressClick.current) { e.preventDefault(); e.stopPropagation(); }
    },
    onContextMenu: (e) => e.preventDefault(),
  });

  const layer = drag ? createPortal(
    <div className="bin-layer" aria-live="polite">
      <div className={`bin-ghost ${drag.over ? "over" : ""} ${drag.dropping ? "dropping" : ""}`}
           style={{ left: drag.x, top: drag.y }}>
        {ghost(drag.item)}
      </div>
      <div ref={binRef} className={`bin ${drag.over ? "over" : ""}`}>
        <Trash2 size={26} />
        <span>{drag.over ? "Release to delete" : "Drag here to delete"}</span>
      </div>
    </div>,
    document.body) : null;

  return {
    bind,
    layer,
    lifted: (item) => Boolean(drag && drag.item === item),
  };
}
