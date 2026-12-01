/* Artwork for songs that have none.
 *
 * Jamendo and Audius songs carry their own covers, and many Internet
 * Archive recordings now carry their item's real artwork. The rest (mostly
 * field and archive recordings) get music artwork drawn here: a vinyl
 * record, a waveform, equaliser bars, rings or sound hills, in colours
 * picked from the song's style and id. Never letters, and two songs rarely
 * look the same.
 *
 * withArt() runs on every API response (api.js), so every screen, list,
 * player and mix gets a cover without each one asking for it.
 */

const STYLE_HUES = {
  folk: 28, classical: 262, devotional: 42, traditional: 12,
  regional_pop: 320, indie: 190, instrumental: 160, modern_regional: 280,
};

function rng(seed) {                         // mulberry32: same id, same picture
  let a = seed >>> 0;
  return () => {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

const f = (n) => Math.round(n * 10) / 10;

function background(hue, hue2, id) {
  return `<defs><linearGradient id="b${id}" x1="0" y1="0" x2="1" y2="1">`
    + `<stop offset="0" stop-color="hsl(${hue} 70% 52%)"/>`
    + `<stop offset="1" stop-color="hsl(${hue2} 65% 16%)"/></linearGradient>`
    + `<radialGradient id="l${id}" cx="0.25" cy="0.2" r="0.9">`
    + `<stop offset="0" stop-color="rgba(255,255,255,0.28)"/><stop offset="1" stop-color="rgba(255,255,255,0)"/>`
    + `</radialGradient></defs>`
    + `<rect width="120" height="120" fill="url(#b${id})"/><rect width="120" height="120" fill="url(#l${id})"/>`;
}

const MOTIFS = [
  // Vinyl record with grooves and a coloured label.
  (r, hue) => {
    const cx = f(62 + r() * 10), cy = f(64 + r() * 8);
    let grooves = "";
    for (let g = 20; g < 46; g += 3.2) grooves += `<circle cx="${cx}" cy="${cy}" r="${f(g)}" fill="none" stroke="rgba(255,255,255,0.07)" stroke-width="0.8"/>`;
    return `<circle cx="${cx}" cy="${cy}" r="48" fill="#111" opacity="0.92"/>${grooves}`
      + `<circle cx="${cx}" cy="${cy}" r="15" fill="hsl(${(hue + 160) % 360} 75% 62%)"/>`
      + `<circle cx="${cx}" cy="${cy}" r="2.6" fill="#111"/>`
      + `<path d="M${f(cx - 30)} ${f(cy - 30)} A 42 42 0 0 1 ${f(cx + 12)} ${f(cy - 40)}" stroke="rgba(255,255,255,0.22)" stroke-width="3" fill="none" stroke-linecap="round"/>`;
  },
  // Waveform across the middle.
  (r) => {
    let bars = "";
    const n = 26;
    for (let i = 0; i < n; i += 1) {
      const x = 10 + i * (100 / n);
      const h = f(6 + Math.abs(Math.sin(i * 0.55 + r() * 2)) * 34 * (0.5 + r() * 0.5));
      bars += `<rect x="${f(x)}" y="${f(60 - h / 2)}" width="2.2" height="${h}" rx="1.1" fill="rgba(255,255,255,0.85)"/>`;
    }
    return bars;
  },
  // Equaliser bars from the bottom.
  (r, hue) => {
    let bars = "";
    for (let i = 0; i < 9; i += 1) {
      const h = f(18 + r() * 66);
      bars += `<rect x="${f(12 + i * 11.2)}" y="${f(108 - h)}" width="7" height="${h}" rx="3.5" `
        + `fill="hsla(${(hue + i * 9) % 360}, 90%, 85%, ${f(0.55 + r() * 0.4)})"/>`;
    }
    return bars;
  },
  // Rings spreading out, like sound.
  (r) => {
    const cx = f(30 + r() * 60), cy = f(30 + r() * 60);
    let rings = "";
    for (let k = 1; k <= 7; k += 1) {
      rings += `<circle cx="${cx}" cy="${cy}" r="${k * 11}" fill="none" stroke="rgba(255,255,255,${f(0.42 - k * 0.05)})" stroke-width="${f(2.6 - k * 0.25)}"/>`;
    }
    return rings + `<circle cx="${cx}" cy="${cy}" r="6" fill="rgba(255,255,255,0.9)"/>`;
  },
  // Sound hills: layered waves.
  (r, hue) => {
    let hills = "";
    for (let k = 0; k < 4; k += 1) {
      const base = 62 + k * 14, amp = 6 + r() * 10, ph = r() * 6;
      let d = `M0 ${base}`;
      for (let x = 0; x <= 120; x += 10) d += ` L${x} ${f(base + Math.sin(x / 18 + ph) * amp)}`;
      hills += `<path d="${d} L120 120 L0 120 Z" fill="hsla(${(hue + 20 + k * 14) % 360}, 70%, ${70 - k * 12}%, 0.55)"/>`;
    }
    return hills + `<circle cx="${f(84 + r() * 16)}" cy="${f(28 + r() * 10)}" r="11" fill="rgba(255,255,255,0.8)"/>`;
  },
];

const cache = new Map();

/** A music artwork for one song (a data: URL), the same every time. */
export function songArt(track) {
  const id = Number(track?.id) || 0;
  const style = track?.styles?.[0];
  const key = `${id}:${style || ""}`;
  if (cache.has(key)) return cache.get(key);
  const r = rng(id * 2654435761 + 17);
  const hue = style && STYLE_HUES[style] != null
    ? (STYLE_HUES[style] + Math.round(r() * 40) - 20 + 360) % 360
    : Math.round(r() * 360);
  const hue2 = (hue + 30 + Math.round(r() * 40)) % 360;
  const motif = MOTIFS[id % MOTIFS.length];
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 120 120">${background(hue, hue2, id)}${motif(r, hue)}</svg>`;
  const url = "data:image/svg+xml," + encodeURIComponent(svg);
  cache.set(key, url);
  return url;
}

/** Real artwork, as opposed to a drawing made here. */
export const isRealArt = (url) => Boolean(url) && !String(url).startsWith("data:");

const looksLikeTrack = (v) => v && typeof v === "object" && typeof v.id === "number"
  && typeof v.title === "string" && "audio_url" in v;

/** Give every track in an API answer a cover, wherever it sits. */
export function withArt(value, depth = 0) {
  if (depth > 6 || value == null || typeof value !== "object") return value;
  if (Array.isArray(value)) {
    for (const item of value) withArt(item, depth + 1);
    return value;
  }
  if (looksLikeTrack(value) && !value.cover_url) value.cover_url = songArt(value);
  for (const k in value) {
    const v = value[k];
    if (v && typeof v === "object") withArt(v, depth + 1);
  }
  return value;
}
