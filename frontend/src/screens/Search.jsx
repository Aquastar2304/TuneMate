import { useEntryState } from "../navigation.js";
import { useCallback, useEffect, useState } from "react";
import { ListMusic, Search } from "lucide-react";
import { api } from "../api.js";
import TrackList from "../components/TrackList.jsx";
import { Empty, Loading, PlayBar } from "../components/Bits.jsx";
import Browse from "./Browse.jsx";

/* Search: the one place to find music.
 *
 *   #/search          the search box is empty: Browse (moods, activities,
 *                     genres, Regional by language) is shown
 *   #/search/<words>  results for what is typed in the top search bar,
 *                     updated as the listener types; clearing it goes
 *                     back to Browse
 *   #/genre/<name>    one genre's songs
 *
 * The search box itself is the top bar's (SearchBar.jsx), so there is one
 * box everywhere. Every record is reachable, including the ones with
 * features but no audio, which are shown dimmed and labelled.
 */

const SORTS = [
  { id: "recent", label: "Recently added" },
  { id: "title",  label: "Song name" },
  { id: "artist", label: "Artist" },
];

const PAGE = 50;

export default function SearchResults({ query = "", initialGenre = null, onAddTo,
                                        onOpenGenre = () => {}, onOpenMood = () => {},
                                        onRegionalLanguage = () => {}, onOpenPlaylist = () => {} }) {
  const words = String(query || "").trim();
  if (!words && !initialGenre) {
    return <Browse onOpenGenre={onOpenGenre} onOpenMood={onOpenMood}
                   onRegionalLanguage={onRegionalLanguage} />;
  }
  return <Results query={words} initialGenre={initialGenre} onAddTo={onAddTo}
                  onOpenGenre={onOpenGenre} onOpenPlaylist={onOpenPlaylist} />;
}

function Results({ query, initialGenre, onAddTo, onOpenGenre, onOpenPlaylist }) {
  // Kept with this history entry, so Back from a song returns to the same view.
  const [genre, setGenre] = useEntryState("genre", initialGenre);
  const [sort, setSort] = useEntryState("sort", "recent");
  const [playableOnly, setPlayableOnly] = useEntryState("playable", true);

  const [tracks, setTracks] = useState([]);
  const [total, setTotal] = useState(0);
  const [offset, setOffset] = useState(0);
  const [loading, setLoading] = useState(true);
  const [problem, setProblem] = useState(null);
  const [genres, setGenres] = useState([]);
  const [also, setAlso] = useState({ genres: [], playlists: [] });

  useEffect(() => {
    if (initialGenre) api.genres(12).then(setGenres).catch(() => setGenres([]));
  }, [initialGenre]);

  // Matching genres and the listener's own playlists, above the songs.
  useEffect(() => {
    if (!query || query.length < 2) { setAlso({ genres: [], playlists: [] }); return undefined; }
    let live = true;
    api.searchAll(query, 6)
      .then((hits) => { if (live) setAlso({ genres: hits.genres || [], playlists: hits.playlists || [] }); })
      .catch(() => {});
    return () => { live = false; };
  }, [query]);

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
      setTracks((previous) => (append ? [...previous, ...page.tracks] : page.tracks));
    } catch (error) {
      setProblem(error.message);
    } finally {
      setLoading(false);
    }
  }, [query, genre, sort, playableOnly]);

  // Any change (each pause in typing, a filter) starts a fresh page.
  useEffect(() => { load(0, false); }, [load]);

  const shown = tracks.length;
  const more = shown < total;
  const context = { kind: "search", name: query ? `Search · ${query}` : "Search" };

  return (
    <div className="search-results">
      <div className="page-head">
        <p className="eyebrow">{initialGenre ? "Genre" : "Search"}</p>
        <h1 className="clamp-2">{query ? `Results for “${query}”`
          : (initialGenre || "").replace(/-/g, " ").replace(/^./, (c) => c.toUpperCase())}</h1>
      </div>

      {(also.playlists.length > 0 || also.genres.length > 0) && (
        <div className="chips sr-also" style={{ marginBottom: 16 }}>
          {also.playlists.map((p) => (
            <button key={`p${p.id}`} className="chip" onClick={() => onOpenPlaylist(p.id)}>
              <ListMusic size={14} /> {p.name}
            </button>
          ))}
          {also.genres.map((g) => (
            <button key={`g${g}`} className="chip" onClick={() => onOpenGenre(g)}>{g}</button>
          ))}
        </div>
      )}

      <div className="row sr-tools" style={{ marginBottom: 14 }}>
        <select className="sel" value={sort} aria-label="Sort by" onChange={(e) => setSort(e.target.value)}>
          {SORTS.map((option) => <option key={option.id} value={option.id}>{option.label}</option>)}
        </select>
        <button className={`chip ${playableOnly ? "on" : ""}`} onClick={() => setPlayableOnly((on) => !on)}
                aria-pressed={playableOnly} title="Some records have audio features but no audio">
          {playableOnly ? "Playable only" : "Including no-audio records"}
        </button>
      </div>

      {initialGenre && genres.length > 0 && (
        <div className="chips swipe" style={{ marginBottom: 20 }}>
          {genres.map((item) => (
            <button key={item.genre} className={`chip ${genre === item.genre ? "on" : ""}`}
                    onClick={() => setGenre(item.genre)}>
              {item.genre}
            </button>
          ))}
        </div>
      )}

      {problem && <div className="notice warn">{problem}</div>}
      {shown > 0 && <PlayBar tracks={tracks} context={context} />}
      {loading && shown === 0 && <Loading label="Searching" />}
      {!loading && shown === 0 && (
        <Empty icon={<Search size={34} strokeWidth={1.8} />} title="Nothing matched">
          Try other words, or clear the search to browse.
        </Empty>
      )}
      {shown > 0 && <TrackList tracks={tracks} context={context} onAddTo={onAddTo} />}
      {more && (
        <div style={{ textAlign: "center", marginTop: 24 }}>
          <button className="btn ghost" disabled={loading} onClick={() => load(offset + PAGE, true)}>
            {loading ? "Loading…" : "Load more"}
          </button>
        </div>
      )}
    </div>
  );
}
