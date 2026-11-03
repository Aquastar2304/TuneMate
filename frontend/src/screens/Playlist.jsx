import { formatDuration } from "../api.js";

// Screen 4. Track list, play all, shuffle.
//
// A track with no audio source is greyed out rather than failing the whole
// playlist (section 10): the Kaggle catalogue carries features but no
// playable audio until the Jamendo bridge fills it in.
export default function Playlist({ playlist, current, playing, onBack,
                                   onPlay, onShuffle, onRefresh, busy }) {
  const playable = playlist.tracks.filter((t) => t.audio_url);
  const silent = playlist.tracks.length - playable.length;

  return (
    <>
      <div className="topbar">
        <button className="back" onClick={onBack}>&larr; Home</button>
        <div className="spacer" />
        <button className="btn ghost small" onClick={onRefresh} disabled={busy}>
          {busy ? "Refreshing…" : "Refresh"}
        </button>
      </div>

      <h2 style={{ margin: "0 0 4px" }}>{playlist.name}</h2>
      <p className="lede">
        {playlist.tracks.length} tracks
        {silent > 0 && ` · ${silent} without audio yet`}
      </p>

      <div className="row" style={{ marginBottom: 16 }}>
        <button
          className="btn"
          onClick={() => onPlay(playable[0], playable)}
          disabled={playable.length === 0}
        >
          Play all
        </button>
        <button
          className="btn secondary"
          onClick={() => onShuffle(playable)}
          disabled={playable.length === 0}
        >
          Shuffle
        </button>
      </div>

      {playable.length === 0 && (
        <div className="notice">
          None of these tracks has an audio source yet. The recommendations
          are real; the streaming links arrive with the Jamendo bridge.
        </div>
      )}

      {playlist.tracks.map((track, index) => {
        const isCurrent = current && current.id === track.id;
        return (
          <button
            key={track.id}
            className={`track ${isCurrent ? "playing" : ""} ${track.audio_url ? "" : "silent"}`}
            onClick={() => track.audio_url && onPlay(track, playable)}
            disabled={!track.audio_url}
          >
            <span className="index">{isCurrent && playing ? "▶" : index + 1}</span>
            <span className="meta">
              <p className="title">{track.title}</p>
              <p className="artist">{track.artist}{track.genre ? ` · ${track.genre}` : ""}</p>
            </span>
            <span className="dur">{formatDuration(track.duration_ms)}</span>
          </button>
        );
      })}
    </>
  );
}
