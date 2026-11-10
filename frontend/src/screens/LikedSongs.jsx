import { useEffect, useState } from "react";
import { Heart } from "lucide-react";
import { api } from "../api.js";
import TrackList from "../components/TrackList.jsx";
import { Empty, Loading, PlayBar } from "../components/Bits.jsx";
import { usePlayer } from "../player/PlayerProvider.jsx";

/* Liked Songs: every track the listener has hearted, newest first.
 *
 * It reloads whenever the heart count changes, so unliking from the
 * player or from any list removes the row here too.
 */
export default function LikedSongs({ onAddTo, onExplore }) {
  const { likedCount } = usePlayer();
  const [tracks, setTracks] = useState(null);
  const [problem, setProblem] = useState(null);

  useEffect(() => {
    api.likes()
      .then(setTracks)
      .catch((error) => { setTracks([]); setProblem(error.message); });
  }, [likedCount]);

  const context = { kind: "liked", name: "Liked Songs" };

  return (
    <>
      <div className="hero">
        <span className="hero-art" aria-hidden="true"
              style={{ background:
                "linear-gradient(145deg, #8b5cf6, #c084fc)" }}>
          <Heart size={64} strokeWidth={1.6} fill="currentColor" />
        </span>
        <div className="hero-meta">
          <p className="eyebrow">Playlist</p>
          <h1>Liked Songs</h1>
          <p className="hero-sub">
            {tracks === null ? "Loading…"
              : `${tracks.length} ${tracks.length === 1 ? "song" : "songs"}`}
          </p>
        </div>
      </div>

      {problem && <div className="notice warn">{problem}</div>}
      {tracks === null && <Loading label="Loading your likes" />}

      {tracks && tracks.length === 0 && !problem && (
        <Empty
          icon={<Heart size={34} strokeWidth={1.8} />}
          title="Songs you like will live here"
          action={<button className="btn" onClick={onExplore}>
            Explore music
          </button>}
        >
          Tap the heart on any track, anywhere in TuneMate.
        </Empty>
      )}

      {tracks && tracks.length > 0 && (
        <>
          <PlayBar tracks={tracks} context={context} />
          <TrackList
            tracks={tracks}
            context={context}
            extraColumn="liked_at"
            onAddTo={onAddTo}
          />
        </>
      )}
    </>
  );
}
