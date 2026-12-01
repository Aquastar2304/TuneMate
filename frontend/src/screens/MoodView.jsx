import { orderForDisplay } from "../displayOrder.js";
import { useEffect, useState } from "react";
import { ArrowLeft, Music } from "lucide-react";
import { api } from "../api.js";
import TrackList from "../components/TrackList.jsx";
import { Empty, Loading, PlayBar } from "../components/Bits.jsx";

/* One mood or activity category.
 *
 * The tracks come from /catalogue/mood/{mood}: a nearest-neighbour query
 * against that mood target in the six-dimensional feature space, which
 * is the same engine behind the hobby playlists. Nothing here is a tag
 * lookup, because the catalogue has no mood tags to look up.
 */
export default function MoodView({ mood, label, onBack, onAddTo }) {
  const [tracks, setTracks] = useState(null);
  const [problem, setProblem] = useState(null);

  useEffect(() => {
    setTracks(null);
    setProblem(null);
    api.moodTracks(mood, 50)
      .then((list) => setTracks(orderForDisplay(list, `mood:${mood}`)))
      .catch((error) => { setTracks([]); setProblem(error.message); });
  }, [mood]);

  const context = { kind: "mood", id: mood, name: label || mood };

  return (
    <>
      <div className="row" style={{ paddingTop: 14 }}>
        <button className="btn ghost small" onClick={onBack}>
          <ArrowLeft size={16} /> Categories
        </button>
      </div>

      <div className="hero">
        <span className="hero-art" aria-hidden="true"><Music size={64} strokeWidth={1.6} /></span>
        <div className="hero-meta">
          <p className="eyebrow">{mood === label ? "Mood" : "Activity"}</p>
          <h1>{label || mood}</h1>
          <p className="hero-sub">
            Scored for the <strong>{mood}</strong> profile
            {tracks ? ` · ${tracks.length} tracks` : ""}
          </p>
        </div>
      </div>

      {problem && <div className="notice warn">{problem}</div>}
      {tracks === null && <Loading label="Scoring the catalogue" />}

      {tracks && tracks.length === 0 && !problem && (
        <Empty title="Nothing scored for this mood yet">
          Nothing here yet.
        </Empty>
      )}

      {tracks && tracks.length > 0 && (
        <>
          <PlayBar tracks={tracks} context={context} />
          <TrackList tracks={tracks} context={context} onAddTo={onAddTo} />
        </>
      )}
    </>
  );
}
