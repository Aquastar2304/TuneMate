import { useEffect, useRef, useState } from "react";
import { api, formatDuration } from "../api.js";

// Screen 5, as a persistent bar so playback survives navigation.
//
// Every transport action also reports feedback (section 5): a completed
// play and a like pull the hobby's target vector toward the track, a skip
// inside 15 seconds pushes it away.
export default function NowPlaying({ track, queue, hobbyId, onChange }) {
  const audioRef = useRef(null);
  const [playing, setPlaying] = useState(false);
  const [position, setPosition] = useState(0);
  const [duration, setDuration] = useState(0);
  const [verdict, setVerdict] = useState(null);

  useEffect(() => {
    setVerdict(null);
    setPosition(0);
    const audio = audioRef.current;
    if (!audio || !track) return;
    audio.load();
    audio.play().then(() => setPlaying(true)).catch(() => setPlaying(false));
  }, [track?.id]);

  if (!track) return null;

  const report = (event) => {
    if (!track) return;
    api
      .feedback({
        track_id: track.id,
        hobby_id: hobbyId ?? null,
        event,
        position_ms: Math.round((audioRef.current?.currentTime || 0) * 1000),
      })
      .catch(() => {});   // feedback is best effort; never block playback
  };

  const step = (offset) => {
    const index = queue.findIndex((t) => t.id === track.id);
    const next = queue[index + offset];
    if (next) onChange(next);
  };

  const skip = () => {
    report("skip");
    step(1);
  };

  const toggle = () => {
    const audio = audioRef.current;
    if (!audio) return;
    if (playing) {
      audio.pause();
      setPlaying(false);
    } else {
      audio.play().then(() => setPlaying(true)).catch(() => {});
    }
  };

  const rate = (event) => {
    setVerdict(verdict === event ? null : event);
    if (verdict !== event) report(event);
  };

  return (
    <div className="player">
      <div className="inner">
        <audio
          ref={audioRef}
          src={api.streamUrl(track.id)}
          onTimeUpdate={(e) => setPosition(e.target.currentTime)}
          onLoadedMetadata={(e) => setDuration(e.target.duration || 0)}
          onEnded={() => { report("complete"); step(1); }}
          onError={() => setPlaying(false)}
        />

        <input
          className="seek"
          type="range"
          min={0}
          max={duration || 0}
          value={position}
          aria-label="Seek"
          onChange={(e) => {
            audioRef.current.currentTime = Number(e.target.value);
            setPosition(Number(e.target.value));
          }}
        />
        <div className="times">
          <span>{formatDuration(position * 1000)}</span>
          <span>{formatDuration(duration * 1000)}</span>
        </div>

        <div className="transport" style={{ marginTop: 6 }}>
          <div style={{ flex: 1, minWidth: 0 }}>
            <p className="title" style={{ margin: 0, fontWeight: 600 }}>{track.title}</p>
            <p className="artist" style={{ margin: 0, color: "var(--muted)", fontSize: 13 }}>
              {track.artist}
            </p>
          </div>
          <button className={`icon ${verdict === "dislike" ? "on" : ""}`}
                  onClick={() => rate("dislike")} aria-label="Dislike">&#x1F44E;</button>
          <button className={`icon ${verdict === "like" ? "on" : ""}`}
                  onClick={() => rate("like")} aria-label="Like">&#x1F44D;</button>
          <button className="icon" onClick={() => step(-1)} aria-label="Previous">&#x23EE;</button>
          <button className="icon primary" onClick={toggle}
                  aria-label={playing ? "Pause" : "Play"}>
            {playing ? "❚❚" : "▶"}
          </button>
          <button className="icon" onClick={skip} aria-label="Next">&#x23ED;</button>
        </div>
      </div>
    </div>
  );
}
