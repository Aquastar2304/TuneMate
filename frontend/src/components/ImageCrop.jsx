import { useEffect, useRef, useState } from "react";
import { ZoomIn, ZoomOut } from "lucide-react";
import { Overlay } from "./Bits.jsx";

/* Crop a picture to a square: drag to move it, slide to zoom. With `round`
 * the frame is a circle, as a profile picture is shown.
 *
 * The result is a JPEG data URL `size` pixels square, small enough to keep
 * in the database (profile pictures and playlist covers both use it).
 */
const FRAME = 260;

export default function ImageCrop({ file, round = false, size = 256, title = "Crop",
                                    onCancel, onDone }) {
  const [img, setImg] = useState(null);
  const [zoom, setZoom] = useState(1);
  const [pos, setPos] = useState({ x: 0, y: 0 });     // image top-left in the frame
  const [problem, setProblem] = useState(null);
  const drag = useRef(null);

  useEffect(() => {
    // A load that was superseded (or cancelled by revoking its URL) must
    // not report anything, or it would show an error over a good picture.
    let live = true;
    const url = URL.createObjectURL(file);
    const image = new Image();
    image.onload = () => { if (live) { setProblem(null); setImg(image); } };
    image.onerror = () => { if (live) setProblem("That file is not a picture we can open."); };
    image.src = url;
    return () => { live = false; URL.revokeObjectURL(url); };
  }, [file]);

  // The smallest scale that still covers the frame; zoom multiplies it.
  const base = img ? Math.max(FRAME / img.naturalWidth, FRAME / img.naturalHeight) : 1;
  const scale = base * zoom;
  const w = img ? img.naturalWidth * scale : 0;
  const h = img ? img.naturalHeight * scale : 0;
  const clamp = (p) => ({
    x: Math.min(0, Math.max(FRAME - w, p.x)),
    y: Math.min(0, Math.max(FRAME - h, p.y)),
  });

  // Centre the picture when it loads, and keep it covering as zoom changes.
  useEffect(() => {
    if (img) setPos(clamp({ x: (FRAME - w) / 2, y: (FRAME - h) / 2 }));
  }, [img]);                                   // eslint-disable-line react-hooks/exhaustive-deps
  const setZoomAround = (next) => {
    const centre = { x: (FRAME / 2 - pos.x) / scale, y: (FRAME / 2 - pos.y) / scale };
    const s2 = base * next;
    setZoom(next);
    setPos(() => {
      const nw = img.naturalWidth * s2, nh = img.naturalHeight * s2;
      const p = { x: FRAME / 2 - centre.x * s2, y: FRAME / 2 - centre.y * s2 };
      return { x: Math.min(0, Math.max(FRAME - nw, p.x)), y: Math.min(0, Math.max(FRAME - nh, p.y)) };
    });
  };

  const down = (e) => {
    e.currentTarget.setPointerCapture?.(e.pointerId);
    drag.current = { x: e.clientX, y: e.clientY, from: pos };
  };
  const move = (e) => {
    if (!drag.current) return;
    const d = drag.current;
    setPos(clamp({ x: d.from.x + e.clientX - d.x, y: d.from.y + e.clientY - d.y }));
  };
  const up = () => { drag.current = null; };

  const done = () => {
    const canvas = document.createElement("canvas");
    canvas.width = size; canvas.height = size;
    const ctx = canvas.getContext("2d");
    ctx.imageSmoothingQuality = "high";
    // The frame's square, in the picture's own pixels.
    ctx.drawImage(img, -pos.x / scale, -pos.y / scale, FRAME / scale, FRAME / scale,
                  0, 0, size, size);
    let quality = 0.86;
    let url = canvas.toDataURL("image/jpeg", quality);
    while (url.length > 380000 && quality > 0.4) {
      quality -= 0.12;
      url = canvas.toDataURL("image/jpeg", quality);
    }
    onDone(url);
  };

  return (
    <Overlay onDismiss={onCancel}>
    <div className="scrim" role="dialog" aria-modal="true" aria-label={title}
         onClick={(e) => { if (e.target === e.currentTarget) onCancel(); }}>
      <div className="modal crop-modal">
        <h3>{title}</h3>
        {problem ? <div className="notice warn" style={{ marginTop: 12 }}>{problem}</div> : (
          <div className="mbody">
            <div className={`crop-frame ${round ? "round" : ""}`}
                 style={{ width: FRAME, height: FRAME }}
                 onPointerDown={down} onPointerMove={move} onPointerUp={up} onPointerCancel={up}>
              {img && <img src={img.src} alt="" draggable="false"
                           style={{ width: w, height: h, transform: `translate(${pos.x}px, ${pos.y}px)` }} />}
            </div>
            <label className="crop-zoom">
              <ZoomOut size={16} aria-hidden="true" />
              <input type="range" min="1" max="3" step="0.01" value={zoom} disabled={!img}
                     onChange={(e) => setZoomAround(Number(e.target.value))} aria-label="Zoom" />
              <ZoomIn size={16} aria-hidden="true" />
            </label>
            <small className="crop-hint">Drag to move</small>
          </div>
        )}
        <div className="mfoot">
          <button className="btn ghost small" onClick={onCancel}>Cancel</button>
          <button className="btn small" disabled={!img} onClick={done}>Save</button>
        </div>
      </div>
    </div>
    </Overlay>
  );
}
