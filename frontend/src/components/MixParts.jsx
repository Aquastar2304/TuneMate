import { useState } from "react";
import { Play, Sparkles, ThumbsDown, ThumbsUp, X } from "lucide-react";
import { Overlay } from "./Bits.jsx";
import { usePlayer } from "../player/PlayerProvider.jsx";
import { moreLikeThis, notForMe } from "../mixes.js";

/* Pieces of "Made Just For You" and the daily playlists (Phase 4/5).
 *
 * A mix's cover is a mosaic of its first four songs' real artwork; when
 * fewer than four have artwork, a gradient with the mix's name instead.
 * Nothing is invented.
 */

const HUES = { daily_mix: 265, mood_today: 200, regional_favourites: 28, language_mix: 330,
  activity_mix: 150, discovery_mix: 185, new_for_you: 95, hidden_gems: 45,
  all_time_favourites: 350, throwback: 15, new_on_tunemate: 95, morning_energy: 40,
  deep_focus: 215, workout_energy: 5, evening_unwind: 280, late_night: 245, weekend_vibes: 320,
  regional_discoveries: 25, language_favourites: 330, missed: 170, new_independent: 110 };

export function MixCover({ mix, className = "" }) {
  const covers = mix.tracks.map((t) => t.cover_url).filter(Boolean).slice(0, 4);
  const hue = HUES[mix.key] ?? 265;
  if (covers.length === 4) {
    return (
      <span className={`mix-cover mosaic ${className}`} aria-hidden="true">
        {covers.map((url, i) => <img key={i} src={url} alt="" loading="lazy" />)}
      </span>
    );
  }
  return (
    <span className={`mix-cover plain ${className}`} aria-hidden="true"
          style={{ background: `linear-gradient(145deg, hsl(${hue} 70% 55%), hsl(${(hue + 40) % 360} 65% 35%))` }}>
      <span>{mix.title}</span>
    </span>
  );
}

export function MixCard({ mix, onOpen }) {
  const { playTracks } = usePlayer();
  const context = { kind: "mix", id: mix.key, name: mix.title };
  return (
    <div className="card mix-card">
      <button onClick={onOpen} style={{ all: "unset", cursor: "pointer", display: "contents" }}
              aria-label={`Open ${mix.title}`}>
        <MixCover mix={mix} />
        <span style={{ minWidth: 0 }}>
          <span className="ct" style={{ display: "block" }}>
            {mix.title}
            {mix.now && <span className="mix-now">Now</span>}
          </span>
          <span className="cs" style={{ display: "block" }}>{mix.subtitle}</span>
        </span>
      </button>
      <button className="pop" onClick={() => playTracks(mix.tracks, 0, context)}
              aria-label={`Play ${mix.title}`} title={`Play ${mix.title}`}>
        <Play size={20} fill="currentColor" />
      </button>
    </div>
  );
}

/* "Why this song?": the reason, and how much each part of the score
 * counted. Then "Not for me" or "More like this". */
export function WhySheet({ track, onClose, onDone }) {
  const [busy, setBusy] = useState(false);
  const [said, setSaid] = useState(null);
  const factors = track.factors?.length ? track.factors : (track.reason ? [track.reason] : []);

  const act = async (kind) => {
    setBusy(true);
    try {
      if (kind === "no") await notForMe(track.id);
      else await moreLikeThis(track.id);
      setSaid(kind);
      onDone?.(kind);
      if (kind === "no") onClose();
    } catch {
      setSaid("error");
    } finally {
      setBusy(false);
    }
  };

  return (
    <Overlay>
      <div className="scrim" role="dialog" aria-modal="true" aria-label={`Why ${track.title}?`}
           onClick={(e) => { if (e.target === e.currentTarget) onClose(); }}>
        <div className="modal why-sheet">
          <button className="mini why-close" onClick={onClose} aria-label="Close"><X size={18} /></button>
          <p className="eyebrow"><Sparkles size={13} /> Why this song?</p>
          <h3>{track.title}</h3>
          <p className="why-artist">{track.artist}</p>
          {factors.length > 0 ? (
            <ul className="why-factors">
              {factors.map((f, i) => (
                <li key={i}>
                  <span>{f.text}</span>
                  {f.share != null && (
                    <span className="why-bar" role="img"
                          aria-label={`${Math.round(f.share * 100)} percent of the match`}>
                      <span style={{ width: `${Math.max(6, Math.round(f.share * 100))}%` }} />
                    </span>
                  )}
                </li>
              ))}
            </ul>
          ) : (
            <p className="why-artist">Picked for you.</p>
          )}
          {said === "yes" && <p className="why-said" role="status">Got it. You'll see more like this.</p>}
          {said === "error" && <p className="why-said warn" role="status">That didn't save. Try again.</p>}
          <div className="mfoot why-actions">
            <button className="btn ghost small" disabled={busy} onClick={() => act("no")}>
              <ThumbsDown size={15} /> Not for me
            </button>
            <button className="btn small" disabled={busy || said === "yes"} onClick={() => act("yes")}>
              <ThumbsUp size={15} /> More like this
            </button>
          </div>
        </div>
      </div>
    </Overlay>
  );
}
