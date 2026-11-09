import { useCallback, useEffect, useState } from "react";
import { api } from "../api.js";
import TrackList from "../components/TrackList.jsx";
import { Empty, Loading, PlayBar } from "../components/Bits.jsx";

/* Explore Music: the whole shared catalogue, browsable on its own terms.
 *
 * This is the half of the app that has nothing to do with hobbies. Every
 * record is reachable here, including the ones with features but no
 * audio, which are shown dimmed and labelled rather than hidden.
 */

const SORTS = [
  { id: "recent", label: "Recently added" },
  { id: "title",  label: "Song name" },
  { id: "artist", label: "Artist" },
  { id: "genre",  label: "Genre" },
];

const PAGE = 50;

export default function Explore({ initialQuery = "", initialGenre = null,
                                  onAddTo }) {
  const [query, setQuery] = useState(initialQuery);
  const [genre, setGenre] = useState(initialGenre);
  const [sort, setSort] = useState("recent");
  const [playableOnly, setPlayableOnly] = useState(true);

  const [tracks, setTracks] = useState([]);
  const [total, setTotal] = useState(0);
  const [offset, setOffset] = useState(0);
  const [loading, setLoading] = useState(true);
  const [problem, setProblem] = useState(null);
  const [genres, setGenres] = useState([]);

  useEffect(() => {
    api.genres(12).then(setGenres).catch(() => setGenres([]));
  }, []);

  const load = useCallback(async (nextOffset, append) => {
    setLoading(true);
    setProblem(null);
    try {
      const page = await api.browse({
        q: query || undefined, genre: genre || undefined,
        sort, playableOnly, limit: PAGE, offset: nextOffset,
      });
      setTotal(page.total);
      setOffset(nextOffset);
      setTracks((previous) =>
        append ? [...previous, ...page.tracks] : page.tracks);
    } catch (error) {
      setProblem(error.message);
    } finally {
      setLoading(false);
    }
  }, [query, genre, sort, playableOnly]);

  // Any change of filter starts a fresh page.
  useEffect(() => { load(0, false); }, [load]);

  const shown = tracks.length;
  const more = shown < total;

  return (
    <>
      <div className="page-head">
        <p className="eyebrow">Explore</p>
        <h1>All music</h1>
        <p className="lede">
          The whole TuneMate catalogue: {total.toLocaleString()} matching
          {" "}{total === 1 ? "track" : "tracks"}. Search it, sort it, and
          build your own playlists from it.
        </p>
      </div>

      {/* ------------------------------------------------- filtering */}
      <div className="row" style={{ marginBottom: 14 }}>
        <input
          className="field"
          style={{ maxWidth: 300 }}
          type="search"
          value={query}
          placeholder="Search songs, artists, genres"
          aria-label="Search the catalogue"
          onChange={(e) => setQuery(e.target.value)}
        />
        <select className="sel" value={sort} aria-label="Sort by"
                onChange={(e) => setSort(e.target.value)}>
          {SORTS.map((option) => (
            <option key={option.id} value={option.id}>{option.label}</option>
          ))}
        </select>
        <button
          className={`chip ${playableOnly ? "on" : ""}`}
          onClick={() => setPlayableOnly((on) => !on)}
          aria-pressed={playableOnly}
          title="Metadata-only records have audio features but no audio"
        >
          {playableOnly ? "Playable only" : "Including no-audio records"}
        </button>
      </div>

      {genres.length > 0 && (
        <div className="chips" style={{ marginBottom: 20 }}>
          <button className={`chip ${genre ? "" : "on"}`}
                  onClick={() => setGenre(null)}>
            All genres
          </button>
          {genres.map((item) => (
            <button
              key={item.genre}
              className={`chip ${genre === item.genre ? "on" : ""}`}
              onClick={() => setGenre(genre === item.genre ? null : item.genre)}
            >
              {item.genre}
            </button>
          ))}
        </div>
      )}

      {problem && <div className="notice warn">{problem}</div>}

      {shown > 0 && <PlayBar tracks={tracks} context={{ kind: "explore",
                                                        name: "Explore" }} />}

      {loading && shown === 0 && <Loading label="Loading the catalogue" />}

      {!loading && shown === 0 && (
        <Empty icon="&#9906;" title="Nothing matched">
          Try a different search, or clear the genre filter.
        </Empty>
      )}

      {shown > 0 && (
        <TrackList
          tracks={tracks}
          context={{ kind: "explore", name: "Explore" }}
          onAddTo={onAddTo}
        />
      )}

      {more && (
        <div style={{ textAlign: "center", marginTop: 24 }}>
          <button className="btn ghost" disabled={loading}
                  onClick={() => load(offset + PAGE, true)}>
            {loading ? "Loading…" : `Load more (${shown} of ${total})`}
          </button>
        </div>
      )}
    </>
  );
}
