import { useRef, useState } from "react";
import { moved, useDragReorder } from "../useDragReorder.js";
import {
  Check, GripVertical, ListMusic, Maximize2, Moon, PanelRight, Pause, Play, Repeat, Repeat1, Shuffle,
  SkipBack, SkipForward, Volume1, Volume2, VolumeX, X,
} from "lucide-react";
import { formatDuration } from "../api.js";
import { REPEAT, usePlayer } from "../player/PlayerProvider.jsx";
import { LikeButton } from "./Motion.jsx";

/* The bar across the bottom: a view onto the engine in PlayerProvider,
 * which owns the <audio> element, so re-rendering never cuts the sound. */

export const SLEEP_CHOICES = [
  { value: 15, label: "15 minutes" },
  { value: 30, label: "30 minutes" },
  { value: 45, label: "45 minutes" },
  { value: 60, label: "1 hour" },
  { value: "track", label: "End of this track" },
];

export function clock(seconds) {
  const m = Math.floor(seconds / 60);
  return `${m}:${String(seconds % 60).padStart(2, "0")}`;
}

export function SleepMenu({ onClose, className = "sleep-pop" }) {
  const { sleep, setSleepTimer } = usePlayer();
  const chosen = sleep ? (sleep.mode === "track" ? "track" : sleep.minutes) : null;
  return (
    <div className={`${className} pop-in`} role="dialog" aria-label="Sleep timer">
      <p className="sleep-head">Sleep timer</p>
      {SLEEP_CHOICES.map((choice) => (
        <button key={choice.value}
                className={`sleep-opt ${chosen === choice.value ? "on" : ""}`}
                onClick={() => { setSleepTimer(choice.value); onClose(); }}>
          {choice.label}
          {chosen === choice.value && <Check size={16} />}
        </button>
      ))}
      {sleep && (
        <button className="sleep-opt off" onClick={() => { setSleepTimer(null); onClose(); }}>
          Turn off timer
        </button>
      )}
    </div>
  );
}

export function QueueList({ onPick }) {
  const { queue, order, cursor, jumpTo, playing, moveInQueue } = usePlayer();
  const listRef = useRef(null);
  const { drag, handleProps, rowProps, wasDragged } = useDragReorder({
    listRef, rowSelector: ".qitem", onDrop: moveInQueue,
  });
  const current = order[cursor];
  // Positions in the play order, previewed in their new order mid-drag.
  const positions = order.map((_, pos) => pos);
  const shown = drag ? moved(positions, drag.from, drag.to) : positions;

  return (
    <div className="qlist" ref={listRef}>
      {shown.map((pos) => {
        const queueIndex = order[pos];
        const item = queue[queueIndex];
        if (!item) return null;
        const isCurrent = queueIndex === current;
        const held = drag && pos === drag.from;
        const pick = () => {
          if (wasDragged()) return;
          jumpTo(queueIndex);
          onPick?.();
        };
        return (
          <div key={`${item.id}-${queueIndex}`} role="button" tabIndex={0}
               className={`qitem ${isCurrent ? "current" : ""} ${held ? "dragging" : ""}`}
               onClick={pick}
               onKeyDown={(e) => { if (e.key === "Enter") pick(); }}
               {...rowProps(pos)}>
            {item.cover_url ? <img src={item.cover_url} alt="" loading="lazy" draggable="false" />
                            : <span className="ph" aria-hidden="true" />}
            <span style={{ minWidth: 0, flex: 1 }}>
              <span className="qt" style={{ display: "block" }}>{item.title}</span>
              <span className="qa" style={{ display: "block" }}>{item.artist}</span>
            </span>
            {isCurrent && (
              <span className={`eq ${playing ? "" : "paused"}`} aria-hidden="true"><i /><i /><i /></span>
            )}
            <button type="button" className="qgrip" title="Drag to reorder"
                    aria-label={`Drag to move ${item.title}`} {...handleProps(pos)}
                    onClick={(e) => e.stopPropagation()}>
              <GripVertical size={16} />
            </button>
          </div>
        );
      })}
    </div>
  );
}

export function VolumeIcon({ muted, volume, size = 18 }) {
  if (muted || volume === 0) return <VolumeX size={size} />;
  return volume < 0.5 ? <Volume1 size={size} /> : <Volume2 size={size} />;
}

export function RepeatIcon({ repeat, size = 18 }) {
  return repeat === REPEAT.ONE ? <Repeat1 size={size} /> : <Repeat size={size} />;
}

export default function Player({ onExpand, panelOpen, onTogglePanel }) {
  const {
    track, playing, position, duration, volume, muted, shuffle, repeat,
    problem, hasAudio, queue,
    toggle, next, previous, seek, setVolume, setMuted,
    toggleShuffle, cycleRepeat, sleep, sleepLeft,
  } = usePlayer();
  const [queueOpen, setQueueOpen] = useState(false);
  const [sleepOpen, setSleepOpen] = useState(false);

  if (!track) return null;
  const total = duration || (track.duration_ms || 0) / 1000;
  const fill = total ? Math.min(100, (position / total) * 100) : 0;

  return (
    <>
      {queueOpen && (
        <div className="queue-pop pop-in" role="dialog" aria-label="Play queue">
          <header>
            <h3 style={{ flex: 1 }}>Queue</h3>
            <span style={{ color: "var(--dim)", fontSize: 13, marginRight: 8 }}>{queue.length} tracks</span>
            <button className="mini" onClick={() => setQueueOpen(false)} aria-label="Close queue"><X size={16} /></button>
          </header>
          <QueueList />
        </div>
      )}
      {sleepOpen && <SleepMenu onClose={() => setSleepOpen(false)} />}

      <div className="player">
        {/* phones: the whole left part opens the full player */}
        <div className="p-now">
          <button className="p-open" onClick={onExpand} aria-label="Open the full player">
            {track.cover_url
              ? <img key={track.id} className="art-in" src={track.cover_url} alt="" />
              : <span className="ph" aria-hidden="true"><ListMusic size={20} /></span>}
            <span style={{ minWidth: 0 }}>
              <span key={`t${track.id}`} className="pt text-in" style={{ display: "block" }}>{track.title}</span>
              <span className="pa" style={{ display: "block" }}>{problem || track.artist}</span>
            </span>
          </button>
          <LikeButton trackId={track.id} title={track.title} />
        </div>

        <div className="p-mid">
          <div className="p-buttons">
            <button className={`mini ${shuffle ? "on dot" : ""}`} onClick={toggleShuffle}
                    aria-pressed={shuffle} aria-label="Shuffle" title={shuffle ? "Shuffle on" : "Shuffle off"}>
              <Shuffle size={18} />
            </button>
            <button className="mini" onClick={previous} aria-label="Previous" title="Previous (Shift + Left)">
              <SkipBack size={20} fill="currentColor" />
            </button>
            <button className="p-play" onClick={toggle} disabled={!hasAudio}
                    aria-label={playing ? "Pause" : "Play"} title={playing ? "Pause (Space)" : "Play (Space)"}>
              {playing ? <Pause key="pause" size={18} fill="currentColor" className="swap-in" />
                       : <Play key="play" size={18} fill="currentColor" className="swap-in nudge" />}
            </button>
            <button className="mini" onClick={next} aria-label="Next" title="Next (Shift + Right)">
              <SkipForward size={20} fill="currentColor" />
            </button>
            <button className={`mini ${repeat !== REPEAT.OFF ? "on dot" : ""}`} onClick={cycleRepeat}
                    aria-label={`Repeat ${repeat}`}
                    title={repeat === REPEAT.ONE ? "Repeat this track" : repeat === REPEAT.ALL ? "Repeat queue" : "Repeat off"}>
              <RepeatIcon repeat={repeat} />
            </button>
          </div>

          <div className="p-seek">
            <span className="tm">{formatDuration(position * 1000)}</span>
            <input type="range" min={0} max={total || 0} value={Math.min(position, total || 0)} step="any"
                   disabled={!hasAudio || !total} style={{ "--fill": `${fill}%` }} aria-label="Seek"
                   onChange={(e) => seek(Number(e.target.value))} />
            <span className="tm right">{formatDuration(total * 1000)}</span>
          </div>
        </div>

        <div className="p-right">
          <button className={`sleep-btn ${sleep ? "on" : ""}`}
                  onClick={() => { setSleepOpen((o) => !o); setQueueOpen(false); }}
                  aria-pressed={Boolean(sleep)} aria-label="Sleep timer" title={sleep ? "Sleep timer on" : "Sleep timer"}>
            <Moon size={17} />
            {sleep?.mode === "minutes" && sleepLeft !== null && <span className="sleep-left">{clock(sleepLeft)}</span>}
            {sleep?.mode === "track" && <span className="sleep-left">end</span>}
          </button>
          <button className={`mini ${queueOpen ? "on" : ""}`}
                  onClick={() => { setQueueOpen((o) => !o); setSleepOpen(false); }}
                  aria-pressed={queueOpen} aria-label="Queue" title="Queue">
            <ListMusic size={18} />
          </button>
          <button className="mini" onClick={() => setMuted(!muted)}
                  aria-label={muted ? "Unmute" : "Mute"} title={muted ? "Unmute (M)" : "Mute (M)"}>
            <VolumeIcon muted={muted} volume={volume} />
          </button>
          <input className="vol" type="range" min={0} max={1} step={0.01} value={muted ? 0 : volume}
                 style={{ "--fill": `${(muted ? 0 : volume) * 100}%` }} aria-label="Volume"
                 onChange={(e) => setVolume(Number(e.target.value))} />
          {onTogglePanel && (
            <button className={`mini panel-toggle ${panelOpen ? "on" : ""}`} onClick={onTogglePanel}
                    aria-pressed={Boolean(panelOpen)} aria-label="Now playing panel" title="Now playing panel">
              <PanelRight size={17} />
            </button>
          )}
          <button className="mini" onClick={onExpand} aria-label="Full screen player" title="Full screen player">
            <Maximize2 size={16} />
          </button>
        </div>
      </div>
    </>
  );
}
