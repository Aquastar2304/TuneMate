import { useState } from "react";
import { ArrowDownToLine, Ban, Check, CircleAlert, X } from "lucide-react";
import { downloads, useDownloads } from "../offline/downloads.js";

/* Download controls (Phase 1b). Shown only for songs the server marked
 * downloadable; everything else gets no button at all, rather than one
 * that fails.
 *
 * One song: tap to save, tap again while it saves to cancel, and tap a
 * saved song to remove its download. A ring shows how far it has got.
 */

function Ring({ value, size }) {
  const r = (size - 4) / 2;
  const c = 2 * Math.PI * r;
  return (
    <svg className="dl-ring" width={size} height={size} viewBox={`0 0 ${size} ${size}`} aria-hidden="true">
      <circle cx={size / 2} cy={size / 2} r={r} className="dl-ring-track" />
      <circle cx={size / 2} cy={size / 2} r={r} className="dl-ring-fill"
              strokeDasharray={c} strokeDashoffset={c * (1 - (value ?? 0.08))}
              transform={`rotate(-90 ${size / 2} ${size / 2})`} />
    </svg>
  );
}

export function DownloadButton({ track, size = 18, className = "mini", source = downloads,
                                showUnavailable = false }) {
  const state = useDownloads(source);
  const [said, setSaid] = useState(false);
  if (track?.kind === "recording") return null;    // already yours, in Recorded Songs
  if (!track?.downloadable || !track.audio_url) {
    // Where there is room (the players), say why instead of hiding it.
    if (!showUnavailable || !track) return null;
    const why = track.download_reason || "This song can't be downloaded";
    return (
      <span className="dl-wrap">
        <button className={`${className} dl-btn off`} aria-disabled="true"
                aria-label={`Download not available: ${why}`} title={why}
                onClick={() => { setSaid(true); setTimeout(() => setSaid(false), 3200); }}>
          <Ban size={size - 2} />
        </button>
        {said && <span className="dl-why" role="status">{why}</span>}
      </span>
    );
  }
  const id = track.id;
  const saved = state.saved.has(id);
  const progress = state.progress.has(id) ? state.progress.get(id) : undefined;
  const failed = state.failed.get(id);

  if (progress !== undefined) {
    const percent = progress == null ? null : Math.round(progress * 100);
    return (
      <button className={`${className} dl-btn busy`} onClick={() => source.cancel(id)}
              aria-label={`Downloading ${track.title}${percent != null ? `, ${percent}%` : ""}. Cancel`}
              title="Cancel download">
        <Ring value={progress} size={size + 6} />
        <X size={size - 8} className="dl-x" />
      </button>
    );
  }
  if (saved) {
    return (
      <button className={`${className} dl-btn done`} onClick={() => source.remove(id).catch(() => {})}
              aria-pressed="true" aria-label={`Downloaded. Remove the download of ${track.title}`}
              title="Downloaded (tap to remove)">
        <Check size={size} strokeWidth={2.6} />
      </button>
    );
  }
  return (
    <button className={`${className} dl-btn ${failed ? "failed" : ""}`}
            onClick={() => source.save(track).catch(() => {})}
            aria-label={failed ? `Download of ${track.title} failed: ${failed}. Try again`
                               : `Download ${track.title}`}
            title={failed || "Download for offline listening"}>
      {failed ? <CircleAlert size={size} /> : <ArrowDownToLine size={size} />}
    </button>
  );
}

/* Download every allowed song in a list. Songs that can't be downloaded
 * are counted, not hidden, so nobody wonders why a few are missing. */
export function DownloadAllButton({ tracks, source = downloads, className = "btn ghost" }) {
  const state = useDownloads(source);
  const [result, setResult] = useState(null);
  const allowed = tracks.filter((t) => t.downloadable && t.audio_url);
  if (!allowed.length) return null;

  const done = allowed.filter((t) => state.saved.has(t.id)).length;
  const mineRunning = state.batch && allowed.some((t) => state.progress.has(t.id));
  const notAllowed = tracks.filter((t) => t.playable ?? t.audio_url).length - allowed.length;

  let body;
  if (mineRunning) {
    body = (
      <button className={`${className} dl-all busy`} onClick={() => source.cancel()}>
        <X size={16} /> Downloading {done} of {allowed.length}
      </button>
    );
  } else if (done === allowed.length) {
    body = (
      <button className={`${className} dl-all done`} disabled aria-disabled="true">
        <Check size={16} /> Downloaded
      </button>
    );
  } else {
    body = (
      <button className={`${className} dl-all`} disabled={state.batch}
              onClick={async () => setResult(await source.saveAll(tracks))}>
        <ArrowDownToLine size={16} /> {done ? `Download ${allowed.length - done} more` : "Download"}
      </button>
    );
  }
  return (
    <>
      {body}
      {result?.failed > 0 && !mineRunning && (
        <span className="dl-note" role="status">{result.failed} couldn't download</span>
      )}
      {notAllowed > 0 && !mineRunning && done < allowed.length && (
        <span className="dl-note">{notAllowed} can't be downloaded (artist's choice)</span>
      )}
    </>
  );
}
