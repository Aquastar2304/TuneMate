import { useEffect, useState } from "react";
import {
  ChevronDown, ListMusic, Moon, Pause, Play, Shuffle, SkipBack, SkipForward,
} from "lucide-react";
import { formatDuration } from "../api.js";
import { REPEAT, usePlayer } from "../player/PlayerProvider.jsx";
import { LikeButton } from "./Motion.jsx";
import { DownloadButton } from "./DownloadButton.jsx";
import { QueueList, RepeatIcon, SleepMenu, clock } from "./Player.jsx";

/* The full-screen player, opened from the mini player.
 *
 * Big artwork over a blurred, darkened copy of itself, so each song tints
 * the screen; large controls with room for a thumb; the queue one tap
 * away. It slides up from the bottom and down again to close, and the
 * Escape key or the chevron closes it too.
 */
export default function FullPlayer({ onClose }) {
  const {
    track, playing, position, duration, shuffle, repeat, hasAudio, context,
    toggle, next, previous, seek, toggleShuffle, cycleRepeat, sleep, sleepLeft,
  } = usePlayer();
  const [view, setView] = useState("art");          // "art" | "queue"
  const [sleepOpen, setSleepOpen] = useState(false);
  const [leaving, setLeaving] = useState(false);

  const close = () => {
    setLeaving(true);                 // play the slide-down, then unmount
    setTimeout(onClose, 260);
  };

  useEffect(() => {
    const onKey = (e) => { if (e.key === "Escape") close(); };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  });

  useEffect(() => { if (!track) onClose(); }, [track, onClose]);
  if (!track) return null;

  const total = duration || (track.duration_ms || 0) / 1000;
  const fill = total ? Math.min(100, (position / total) * 100) : 0;

  return (
    <div className={`full-player ${leaving ? "leaving" : ""}`} role="dialog"
         aria-modal="true" aria-label="Now playing">
      {track.cover_url && (
        <div key={track.id} className="fp-backdrop" aria-hidden="true"
             style={{ backgroundImage: `url("${track.cover_url}")` }} />
      )}
      <div className="fp-shade" aria-hidden="true" />

      <div className="fp-inner">
        <header className="fp-top">
          <button className="mini" onClick={close} aria-label="Close the full player" title="Close (Esc)">
            <ChevronDown size={24} />
          </button>
          <div className="fp-from">
            <span>Playing from</span>
            <strong>{context?.name || "TuneMate"}</strong>
          </div>
          <button className={`mini ${view === "queue" ? "on" : ""}`}
                  onClick={() => setView(view === "queue" ? "art" : "queue")}
                  aria-pressed={view === "queue"} aria-label="Queue" title="Queue">
            <ListMusic size={20} />
          </button>
        </header>

        <div className="fp-stage">
          {view === "art" ? (
            track.cover_url
              ? <img key={track.id} className="fp-art art-in" src={track.cover_url} alt={`${track.title} cover art`} />
              : <div className="fp-art fp-art-ph" aria-hidden="true"><ListMusic size={72} /></div>
          ) : (
            <div className="fp-queue fade-in"><QueueList /></div>
          )}
        </div>

        <div className="fp-meta">
          <div style={{ minWidth: 0, flex: 1 }}>
            <h2 key={`t${track.id}`} className="fp-title text-in">{track.title}</h2>
            <p className="fp-artist">{track.artist}{track.genre ? ` · ${track.genre}` : ""}</p>
            {track.credit && (
              <p className="np-credit fp-credit">
                {track.credit}
                {track.attribution_url && (
                  <> · <a href={track.attribution_url} target="_blank" rel="noopener noreferrer">source</a></>
                )}
              </p>
            )}
          </div>
          <DownloadButton track={track} size={22} className="mini big" />
          <LikeButton trackId={track.id} title={track.title} size={24} className="mini big" />
        </div>

        <div className="fp-seek">
          <input type="range" min={0} max={total || 0} value={Math.min(position, total || 0)} step="any"
                 disabled={!hasAudio || !total} style={{ "--fill": `${fill}%` }} aria-label="Seek"
                 onChange={(e) => seek(Number(e.target.value))} />
          <div className="fp-times">
            <span>{formatDuration(position * 1000)}</span>
            <span>{formatDuration(total * 1000)}</span>
          </div>
        </div>

        <div className="fp-controls">
          <button className={`mini ${shuffle ? "on dot" : ""}`} onClick={toggleShuffle}
                  aria-pressed={shuffle} aria-label="Shuffle"><Shuffle size={22} /></button>
          <button className="mini big" onClick={previous} aria-label="Previous">
            <SkipBack size={30} fill="currentColor" />
          </button>
          <button className="fp-play" onClick={toggle} disabled={!hasAudio} aria-label={playing ? "Pause" : "Play"}>
            {playing ? <Pause key="pa" size={30} fill="currentColor" className="swap-in" />
                     : <Play key="pl" size={30} fill="currentColor" className="swap-in nudge" />}
          </button>
          <button className="mini big" onClick={next} aria-label="Next">
            <SkipForward size={30} fill="currentColor" />
          </button>
          <button className={`mini ${repeat !== REPEAT.OFF ? "on dot" : ""}`} onClick={cycleRepeat}
                  aria-label={`Repeat ${repeat}`}><RepeatIcon repeat={repeat} size={22} /></button>
        </div>

        <div className="fp-extra">
          <button className={`sleep-btn ${sleep ? "on" : ""}`} onClick={() => setSleepOpen((o) => !o)}
                  aria-pressed={Boolean(sleep)} aria-label="Sleep timer">
            <Moon size={18} />
            <span className="sleep-left">
              {sleep?.mode === "minutes" && sleepLeft !== null ? clock(sleepLeft)
                : sleep?.mode === "track" ? "end of track" : "Sleep timer"}
            </span>
          </button>
          {sleepOpen && <SleepMenu className="sleep-pop fp-sleep" onClose={() => setSleepOpen(false)} />}
        </div>
      </div>
    </div>
  );
}
