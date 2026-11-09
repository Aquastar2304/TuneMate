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
  const [problem, setProblem] = useState(null);

  // The track's own CDN URL, not /tracks/{id}/stream.
  //
  // That endpoint requires `Authorization: Bearer <jwt>`, and an <audio>
  // element cannot send request headers - the browser issued a bare GET,
  // got 401, fired onError, and nothing played while the UI still showed a
  // track. The playlist payload already carries audio_url, and Jamendo
  // serves it over HTTPS as audio/mpeg with Accept-Ranges, so seeking
  // works. Use api.streamUrl only from fetch(), which can set headers.
  const source = track?.audio_url || null;

  useEffect(() => {
    setVerdict(null);
    setPosition(0);
    setProblem(null);
    const audio = audioRef.current;
    if (!audio || !track || !source) {
      setPlaying(false);
      return;
    }
    audio.load();
    audio.play()
      .then(() => { setPlaying(true); setProblem(null); })
      .catch((error) => {
        setPlaying(false);
        // NotAllowedError only means the browser wants a user gesture; the
        // track is fine, so say so rather than calling it unplayable.
        if (error && error.name === "NotAllowedError") {
          setProblem("Tap play to start");
        } else if (error && error.name !== "AbortError") {
          setProblem("Playback unavailable");
        }
      });
  }, [track?.id, source]);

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

  /** Step through the queue, landing only on tracks that have audio. */
  const step = (offset) => {
    const index = queue.findIndex((t) => t.id === track.id);
    const rest = offset > 0
      ? queue.slice(index + 1)
      : queue.slice(0, Math.max(index, 0)).reverse();
    const next = rest.find((t) => t.audio_url);
    if (next) onChange(next);
  };

  const skip = () => {
    report("skip");
    step(1);
  };

  const toggle = () => {
    const audio = audioRef.current;
    if (!audio || !source) return;
    if (playing) {
      audio.pause();
      setPlaying(false);
    } else {
      // This call is inside the click handler, so the gesture is still
      // live and NotAllowedError cannot apply here.
      audio.play()
        .then(() => { setPlaying(true); setProblem(null); })
        .catch((error) => {
          setPlaying(false);
          if (!error || error.name !== "AbortError") {
            setProblem("Playback unavailable");
          }
        });
    }
  };

  const nextPlayable = () => step(1);

  const rate = (event) => {
    setVerdict(verdict === event ? null : event);
    if (verdict !== event) report(event);
  };

  return (
    <div className="player">
      <div className="inner">
        {source && (
          <audio
            ref={audioRef}
            src={source}
            preload="metadata"
            onTimeUpdate={(e) => setPosition(e.target.currentTime)}
            onLoadedMetadata={(e) => setDuration(e.target.duration || 0)}
            onEnded={() => { report("complete"); nextPlayable(); }}
            onError={() => {
              // The element failed on the media itself: a dead link or a
              // format the browser will not decode. Say so, then move on
              // rather than leaving a stuck player.
              setPlaying(false);
              setProblem("Playback unavailable - skipping");
              nextPlayable();
            }}
          />
        )}

        <input
          className="seek"
          type="range"
          min={0}
          max={duration || 0}
          value={position}
          step="any"
          disabled={!source || !duration}
          aria-label="Seek"
          onChange={(e) => {
            const audio = audioRef.current;
            if (!audio) return;
            const seconds = Number(e.target.value);
            // Seeking needs Accept-Ranges from the host; Jamendo sends it.
            audio.currentTime = seconds;
            setPosition(seconds);
          }}
        />
        <div className="times">
          <span>{formatDuration(position * 1000)}</span>
          {/* Until the element reports metadata, show the catalogue's
              own duration rather than a dash. */}
          <span>{formatDuration((duration * 1000) || track.duration_ms)}</span>
        </div>

        <div className="transport" style={{ marginTop: 6 }}>
          <div style={{ flex: 1, minWidth: 0 }}>
            <p className="title" style={{ margin: 0, fontWeight: 600 }}>{track.title}</p>
            <p className="artist" style={{ margin: 0, color: "var(--muted)", fontSize: 13 }}>
              {problem ? problem : track.artist}
            </p>
          </div>
          <button className={`icon ${verdict === "dislike" ? "on" : ""}`}
                  onClick={() => rate("dislike")} aria-label="Dislike">&#x1F44E;</button>
          <button className={`icon ${verdict === "like" ? "on" : ""}`}
                  onClick={() => rate("like")} aria-label="Like">&#x1F44D;</button>
          <button className="icon" onClick={() => step(-1)} aria-label="Previous">&#x23EE;</button>
          <button className="icon primary" onClick={toggle} disabled={!source}
                  aria-label={playing ? "Pause" : "Play"}>
            {playing ? "❚❚" : "▶"}
          </button>
          <button className="icon" onClick={skip} aria-label="Next">&#x23ED;</button>
        </div>
      </div>
    </div>
  );
}
