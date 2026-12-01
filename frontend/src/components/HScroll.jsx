import { useCallback, useEffect, useRef, useState } from "react";
import { ChevronLeft, ChevronRight } from "lucide-react";

/* A row that scrolls sideways: swipe on a phone, drag or arrows with a
 * mouse, shift + wheel or a trackpad anywhere. Arrows appear only on the
 * side there is more to see, and only on devices with a pointer that
 * hovers (phones swipe instead). The page itself never scrolls sideways.
 */
export default function HScroll({ children, label, className = "" }) {
  const ref = useRef(null);
  const [edge, setEdge] = useState({ left: false, right: false });
  const drag = useRef(null);

  const measure = useCallback(() => {
    const el = ref.current;
    if (!el) return;
    setEdge({ left: el.scrollLeft > 4, right: el.scrollLeft + el.clientWidth < el.scrollWidth - 4 });
  }, []);

  useEffect(() => {
    measure();
    const el = ref.current;
    if (!el) return undefined;
    const ro = typeof ResizeObserver !== "undefined" ? new ResizeObserver(measure) : null;
    ro?.observe(el);
    return () => ro?.disconnect();
  }, [measure, children]);

  const page = (dir) => {
    const el = ref.current;
    if (el) el.scrollBy({ left: dir * Math.max(160, el.clientWidth * 0.8), behavior: "smooth" });
  };

  // Drag to scroll with a mouse; a drag never counts as a click.
  const onPointerDown = (e) => {
    if (e.pointerType !== "mouse" || e.button !== 0) return;
    drag.current = { x: e.clientX, left: ref.current.scrollLeft, moved: false };
  };
  const onPointerMove = (e) => {
    const d = drag.current;
    if (!d) return;
    const dx = e.clientX - d.x;
    if (Math.abs(dx) > 5) d.moved = true;
    if (d.moved) ref.current.scrollLeft = d.left - dx;
  };
  const onPointerUp = () => { setTimeout(() => { drag.current = null; }, 0); };
  const onClickCapture = (e) => {
    if (drag.current?.moved) { e.preventDefault(); e.stopPropagation(); }
  };

  return (
    <div className={`hscroll ${className}`}>
      {edge.left && (
        <button type="button" className="hs-arrow left" onClick={() => page(-1)}
                aria-label={`Scroll ${label || "row"} left`}>
          <ChevronLeft size={18} />
        </button>
      )}
      <div ref={ref} className="hs-track no-swipe" role="group" aria-label={label}
           onScroll={measure} onPointerDown={onPointerDown} onPointerMove={onPointerMove}
           onPointerUp={onPointerUp} onPointerLeave={onPointerUp} onClickCapture={onClickCapture}>
        {children}
      </div>
      {edge.right && (
        <button type="button" className="hs-arrow right" onClick={() => page(1)}
                aria-label={`Scroll ${label || "row"} right`}>
          <ChevronRight size={18} />
        </button>
      )}
    </div>
  );
}
