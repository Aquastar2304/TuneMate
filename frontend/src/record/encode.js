/* Turning cleaned audio back into a file that is small enough to keep.
 *
 * Preferred: Opus (the codec phones already record music in) through the
 * browser's own WebCodecs encoder, wrapped here in an Ogg container. Ogg is
 * used rather than the recorder's WebM because Ogg pages carry the play
 * position, so the finished file knows its length and can be seeked; a
 * MediaRecorder WebM file has no duration and seeks badly.
 *
 * Fallback, where WebCodecs or Ogg playback is missing (older Safari): a
 * 16-bit WAV, used only while it stays under the size limit.
 */

/* ------------------------------------------------------------- Ogg pages */
const CRC = (() => {
  const table = new Uint32Array(256);
  for (let i = 0; i < 256; i += 1) {
    let r = i << 24;
    for (let k = 0; k < 8; k += 1) r = r & 0x80000000 ? (r << 1) ^ 0x04c11db7 : r << 1;
    table[i] = r >>> 0;
  }
  return table;
})();

export function oggCrc(bytes) {
  let crc = 0;
  for (let i = 0; i < bytes.length; i += 1) crc = ((crc << 8) ^ CRC[((crc >>> 24) ^ bytes[i]) & 0xff]) >>> 0;
  return crc >>> 0;
}

/** One Ogg page holding whole packets. */
function page(packets, { granule, serial, seq, bos = false, eos = false }) {
  const lacing = [];
  for (const p of packets) {
    let left = p.length;
    while (left >= 255) { lacing.push(255); left -= 255; }
    lacing.push(left);
  }
  const bodyLength = packets.reduce((a, p) => a + p.length, 0);
  const out = new Uint8Array(27 + lacing.length + bodyLength);
  const view = new DataView(out.buffer);
  out.set([0x4f, 0x67, 0x67, 0x53], 0);           // "OggS"
  out[4] = 0;                                      // version
  out[5] = (bos ? 2 : 0) | (eos ? 4 : 0);
  view.setBigInt64(6, BigInt(granule), true);
  view.setUint32(14, serial, true);
  view.setUint32(18, seq, true);
  out[26] = lacing.length;
  out.set(lacing, 27);
  let at = 27 + lacing.length;
  for (const p of packets) { out.set(p, at); at += p.length; }
  view.setUint32(22, oggCrc(out), true);
  return out;
}

function opusHead(channels, preSkip) {
  const head = new Uint8Array(19);
  const view = new DataView(head.buffer);
  head.set(new TextEncoder().encode("OpusHead"), 0);
  head[8] = 1;
  head[9] = channels;
  view.setUint16(10, preSkip, true);
  view.setUint32(12, 48000, true);
  view.setInt16(16, 0, true);
  head[18] = 0;
  return head;
}

function opusTags() {
  const vendor = new TextEncoder().encode("TuneMate");
  const tags = new Uint8Array(8 + 4 + vendor.length + 4);
  const view = new DataView(tags.buffer);
  tags.set(new TextEncoder().encode("OpusTags"), 0);
  view.setUint32(8, vendor.length, true);
  tags.set(vendor, 12);
  view.setUint32(12 + vendor.length, 0, true);
  return tags;
}

/**
 * Wrap Opus packets in an Ogg file.
 * packets: [{data: Uint8Array, samples: number}] at 48 kHz.
 * totalSamples: how many real samples there were (the end is trimmed to it).
 */
export function oggOpus(packets, { channels, preSkip = 312, totalSamples, serial = 0x54756e65 }) {
  const pages = [];
  let seq = 0;
  pages.push(page([opusHead(channels, preSkip)], { granule: 0, serial, seq: seq++, bos: true }));
  pages.push(page([opusTags()], { granule: 0, serial, seq: seq++ }));
  let granule = preSkip;
  let group = [];
  let segments = 0;
  const end = preSkip + (totalSamples ?? packets.reduce((a, p) => a + p.samples, 0));
  packets.forEach((p, i) => {
    const need = Math.floor(p.data.length / 255) + 1;
    if (group.length && (segments + need > 255 || group.length >= 50)) {
      pages.push(page(group.map((g) => g.data), { granule, serial, seq: seq++ }));
      group = []; segments = 0;
    }
    group.push(p);
    segments += need;
    granule += p.samples;
    if (i === packets.length - 1) {
      pages.push(page(group.map((g) => g.data), { granule: Math.min(granule, end), serial, seq: seq++, eos: true }));
    }
  });
  return new Blob(pages, { type: "audio/ogg" });
}

/* ------------------------------------------------------------------ WAV */
export function wav(channels, sr) {
  const n = channels[0].length;
  const c = channels.length;
  const out = new DataView(new ArrayBuffer(44 + n * c * 2));
  const text = (at, s) => { for (let i = 0; i < s.length; i += 1) out.setUint8(at + i, s.charCodeAt(i)); };
  text(0, "RIFF"); out.setUint32(4, 36 + n * c * 2, true); text(8, "WAVE");
  text(12, "fmt "); out.setUint32(16, 16, true); out.setUint16(20, 1, true); out.setUint16(22, c, true);
  out.setUint32(24, sr, true); out.setUint32(28, sr * c * 2, true); out.setUint16(32, c * 2, true);
  out.setUint16(34, 16, true); text(36, "data"); out.setUint32(40, n * c * 2, true);
  let at = 44;
  for (let i = 0; i < n; i += 1) {
    for (let k = 0; k < c; k += 1) {
      const v = Math.max(-1, Math.min(1, channels[k][i]));
      out.setInt16(at, v < 0 ? v * 0x8000 : v * 0x7fff, true);
      at += 2;
    }
  }
  return new Blob([out.buffer], { type: "audio/wav" });
}

/* ------------------------------------------------------------- encoding */
const playsOgg = () => {
  try { return Boolean(document.createElement("audio").canPlayType('audio/ogg; codecs="opus"')); }
  catch { return false; }
};

export async function canEncodeOpus(channels = 1) {
  if (typeof window === "undefined" || !window.AudioEncoder || !playsOgg()) return false;
  try {
    const { supported } = await window.AudioEncoder.isConfigSupported(
      { codec: "opus", sampleRate: 48000, numberOfChannels: channels, bitrate: 96000 });
    return Boolean(supported);
  } catch { return false; }
}

/** Encode 48 kHz float channels as Ogg Opus. */
export async function encodeOpus(channels, { bitrate, onProgress = () => {} } = {}) {
  const sr = 48000;
  const c = channels.length;
  const total = channels[0].length;
  const packets = [];
  let preSkip = 312;
  let failed = null;
  const encoder = new window.AudioEncoder({
    output: (chunk, meta) => {
      const data = new Uint8Array(chunk.byteLength);
      chunk.copyTo(data);
      packets.push({ data, samples: Math.round(((chunk.duration ?? 20000) * sr) / 1e6) });
      const desc = meta?.decoderConfig?.description;
      if (desc) {
        const bytes = desc instanceof ArrayBuffer
          ? new Uint8Array(desc) : new Uint8Array(desc.buffer, desc.byteOffset, desc.byteLength);
        if (bytes.length >= 12 && String.fromCharCode(...bytes.slice(0, 8)) === "OpusHead") {
          preSkip = bytes[10] | (bytes[11] << 8);
        }
      }
    },
    error: (e) => { failed = e; },
  });
  encoder.configure({ codec: "opus", sampleRate: sr, numberOfChannels: c,
                      bitrate: bitrate || (c > 1 ? 128000 : 96000) });
  const step = sr;                                   // a second at a time
  for (let at = 0; at < total && !failed; at += step) {
    const frames = Math.min(step, total - at);
    const planar = new Float32Array(frames * c);
    for (let k = 0; k < c; k += 1) planar.set(channels[k].subarray(at, at + frames), k * frames);
    const data = new window.AudioData({ format: "f32-planar", sampleRate: sr, numberOfFrames: frames,
                                        numberOfChannels: c, timestamp: Math.round((at / sr) * 1e6), data: planar });
    encoder.encode(data);
    data.close();
    if (encoder.encodeQueueSize > 8) await new Promise((r) => setTimeout(r, 0));
    onProgress(at / total);
  }
  if (!failed) await encoder.flush();
  try { encoder.close(); } catch { /* already closed by an error */ }
  if (failed) throw failed;
  onProgress(1);
  return oggOpus(packets, { channels: c, preSkip, totalSamples: total });
}

/** Opus where the device can, WAV otherwise; null when neither fits. */
export async function encode(channels, sr, { maxBytes, onProgress } = {}) {
  if (sr === 48000 && await canEncodeOpus(channels.length)) {
    const blob = await encodeOpus(channels, { onProgress });
    return blob.size <= maxBytes ? blob : null;
  }
  const size = 44 + channels[0].length * channels.length * 2;
  if (size > maxBytes) return null;
  return wav(channels, sr);
}
