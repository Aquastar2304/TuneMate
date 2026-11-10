import { useState } from "react";
import { formatDuration } from "../api.js";
import { REPEAT, usePlayer } from "../player/PlayerProvider.jsx";

/* The bar across the bottom. It is a view onto the engine in
 * PlayerProvider, which owns the <audio> element, so this component can
 * re-render freely without interrupting the sound.
 */

function Queue({ onClose }) {
  const { queue, order, cursor, jumpTo } = usePlayer();
  const currentIndex = order[cursor];

  return (
    <div className="queue-pop" role="dialog" aria-label="Play queue">
      <header>
        <h3 style={{ flex: 1 }}>Queue</h3>
        <span style={{ color: "var(--dim)", fontSize: 13, marginRight: 8 }}>
          {queue.length} tracks
        </span>
        <button className="mini" onClick={onClose} aria-label="Close queue">
          &#10005;
        </button>
      </header>
      <div className="qlist">
        {order.map((queueIndex) => {
          const item = queue[queueIndex];
          if (!item) return null;
          return (
            <button
              key={`${item.id}-${queueIndex}`}
              className={`qitem ${queueIndex === currentIndex ? "current" : ""}`}
              onClick={() => jumpTo(queueIndex)}
            >
              {item.cover_url
                ? <img src={item.cover_url} alt="" loading="lazy" />
                : <span className="ph" aria-hidden="true" />}
              <span style={{ minWidth: 0, flex: 1 }}>
                <span className="qt" style={{ display: "block" }}>
                  {item.title}
                </span>
                <span className="qa" style={{ display: "block" }}>
                  {item.artist}
                </span>
              </span>
              {queueIndex === currentIndex && (
                <span style={{ color: "var(--accent)", fontSize: 12 }}>&#9654;</span>
              )}
            </button>
          );
        })}
      </div>
    </div>
  );
}

const SLEEP_CHOICES = [
  { value: 15, label: "15 minutes" },
  { value: 30, label: "30 minutes" },
  { value: 45, label: "45 minutes" },
  { value: 60, label: "1 hour" },
  { value: "track", label: "End of this track" },
];

function clock(seconds) {
  const m = Math.floor(seconds / 60);
  return `${m}:${String(seconds % 60).padStart(2, "0")}`;
}

/* Sleep timer: stop after a while, fading out rather than cutting off. */
function SleepMenu({ onClose }) {
  const { sleep, setSleepTimer } = usePlayer();
  const chosen = sleep ? (sleep.mode === "track" ? "track" : sleep.minutes) : null;

  return (
    <div className="sleep-pop" role="dialog" aria-label="Sleep timer">
      <p className="sleep-head">Sleep timer</p>
      {SLEEP_CHOICES.map((choice) => (
        <button
          key={choice.value}
          className={`sleep-opt ${chosen === choice.value ? "on" : ""}`}
          onClick={() => { setSleepTimer(choice.value); onClose(); }}
        >
          {choice.label}
          {chosen === choice.value && <span aria-hidden="true">&#10003;</span>}
        </button>
      ))}
      {sleep && (
        <button className="sleep-opt off"
                onClick={() => { setSleepTimer(null); onClose(); }}>
          Turn off timer
        </button>
      )}
    </div>
  );
}

export default function Player() {
  const {
    track, playing, position, duration, volume, muted, shuffle, repeat,
    problem, hasAudio, queue,
    toggle, next, previous, seek, setVolume, setMuted,
    toggleShuffle, cycleRepeat, isLiked, toggleLike, sleep, sleepLeft,
  } = usePlayer();
  const [queueOpen, setQueueOpen] = useState(false);
  const [sleepOpen, setSleepOpen] = useState(false);

  if (!track) return null;

  const total = duration || (track.duration_ms || 0) / 1000;
  const liked = isLiked(track.id);

  return (
    <>
      {queueOpen && <Queue onClose={() => setQueueOpen(false)} />}
      {sleepOpen && <SleepMenu onClose={() => setSleepOpen(false)} />}

      <div className="player">
        {/* ------------------------------------------- what is playing */}
        <div className="p-now">
          {track.cover_url
            ? <img src={track.cover_url} alt={`${track.title} cover art`} />
            : <span className="ph" aria-hidden="true">&#9834;</span>}
          <div style={{ minWidth: 0 }}>
            <p className="pt">{track.title}</p>
            <p className="pa">{problem || track.artist}</p>
          </div>
          <button
            className={`mini ${liked ? "on" : ""}`}
            onClick={() => toggleLike(track.id)}
            aria-pressed={liked}
            aria-label={liked ? "Remove from Liked Songs" : "Add to Liked Songs"}
            title={liked ? "Remove from Liked Songs" : "Add to Liked Songs"}
          >
            {liked ? "\u2665" : "\u2661"}
          </button>
        </div>

        {/* ----------------------------------------------- transport */}
        <div className="p-mid">
          <div className="p-buttons">
            <button
              className={`mini ${shuffle ? "on" : ""}`}
              onClick={toggleShuffle}
              aria-pressed={shuffle}
              aria-label="Shuffle"
              title={shuffle ? "Shuffle on" : "Shuffle off"}
            >
              &#10802;
            </button>
            <button className="mini" onClick={previous} aria-label="Previous"
                    title="Previous (Shift + Left)">
              &#9198;
            </button>
            <button
              className="p-play"
              onClick={toggle}
              disabled={!hasAudio}
              aria-label={playing ? "Pause" : "Play"}
              title={playing ? "Pause (Space)" : "Play (Space)"}
            >
              {playing ? "\u275A\u275A" : "\u25B6"}
            </button>
            <button className="mini" onClick={next} aria-label="Next"
                    title="Next (Shift + Right)">
              &#9197;
            </button>
            <button
              className={`mini ${repeat !== REPEAT.OFF ? "on" : ""}`}
              onClick={cycleRepeat}
              aria-label={`Repeat ${repeat}`}
              title={repeat === REPEAT.ONE ? "Repeat this track"
                : repeat === REPEAT.ALL ? "Repeat queue" : "Repeat off"}
            >
              {repeat === REPEAT.ONE ? "\u{1F502}" : "\u{1F501}"}
            </button>
          </div>

          <div className="p-seek">
            <span className="tm">{formatDuration(position * 1000)}</span>
            <input
              type="range"
              min={0}
              max={total || 0}
              value={Math.min(position, total || 0)}
              step="any"
              disabled={!hasAudio || !total}
              style={{ "--fill": `${total ? Math.min(100, (position / total) * 100) : 0}%` }}
              aria-label="Seek"
              onChange={(e) => seek(Number(e.target.value))}
            />
            <span className="tm right">{formatDuration(total * 1000)}</span>
          </div>
        </div>

        {/* ------------------------------------------ queue + volume */}
        <div className="p-right">
          <button
            className={`sleep-btn ${sleep ? "on" : ""}`}
            onClick={() => { setSleepOpen((open) => !open); setQueueOpen(false); }}
            aria-pressed={Boolean(sleep)}
            aria-label="Sleep timer"
            title={sleep ? "Sleep timer on" : "Sleep timer"}
          >
            <span aria-hidden="true">&#9790;</span>
            {sleep?.mode === "minutes" && sleepLeft !== null && (
              <span className="sleep-left">{clock(sleepLeft)}</span>
            )}
            {sleep?.mode === "track" && <span className="sleep-left">end</span>}
          </button>
          <button
            className={`mini ${queueOpen ? "on" : ""}`}
            onClick={() => { setQueueOpen((open) => !open); setSleepOpen(false); }}
            aria-pressed={queueOpen}
            aria-label="Queue"
            title="Queue"
          >
            &#9776;
          </button>
          <button
            className="mini"
            onClick={() => setMuted(!muted)}
            aria-label={muted ? "Unmute" : "Mute"}
            title={muted ? "Unmute (M)" : "Mute (M)"}
          >
            {muted || volume === 0 ? "\u{1F507}" : volume < 0.5 ? "\u{1F508}" : "\u{1F50A}"}
          </button>
          <input
            className="vol"
            type="range"
            min={0}
            max={1}
            step={0.01}
            value={muted ? 0 : volume}
            style={{ "--fill": `${(muted ? 0 : volume) * 100}%` }}
            aria-label="Volume"
            onChange={(e) => setVolume(Number(e.target.value))}
          />
          <span style={{ color: "var(--dim)", fontSize: 12, minWidth: 54,
                         textAlign: "right" }}>
            {queue.length} queued
          </span>
        </div>
      </div>
    </>
  );
}
