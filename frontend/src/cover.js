/* The cover shown when a track has no artwork, or its artwork fails to
   load: a music note on the app's dark purple, never an empty square. */
const svg = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 96 96">'
  + '<defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1">'
  + '<stop offset="0" stop-color="#3b2d6b"/><stop offset="1" stop-color="#1b1830"/>'
  + '</linearGradient></defs><rect width="96" height="96" fill="url(#g)"/>'
  + '<path d="M40 64V30l26-6v32" fill="none" stroke="#c4b5fd" stroke-width="5"'
  + ' stroke-linecap="round" stroke-linejoin="round"/>'
  + '<circle cx="33" cy="64" r="8" fill="#c4b5fd"/>'
  + '<circle cx="59" cy="56" r="8" fill="#c4b5fd"/></svg>';

export const FALLBACK_COVER = "data:image/svg+xml," + encodeURIComponent(svg);

/* One listener for every <img> in the app: a broken cover becomes the
   fallback instead of a blank box. Error events do not bubble, so this
   listens in the capture phase. */
export function installCoverFallback() {
  window.addEventListener("error", (event) => {
    const el = event.target;
    if (el instanceof HTMLImageElement && el.src !== FALLBACK_COVER) {
      el.src = FALLBACK_COVER;
    }
  }, true);
}
