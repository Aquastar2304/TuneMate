import { useEffect, useRef, useState } from "react";
import { Search } from "lucide-react";
import { api } from "../api.js";
import { usePlayer } from "../player/PlayerProvider.jsx";

/* The global search box, with live suggestions.
 *
 * Results are grouped into songs, artists and genres. There is no album
 * group: the catalogue has no album column, and a section built on
 * invented data would be worse than no section at all.
 */
export default function SearchBar({ onSubmit, onOpenGenre }) {
  const [term, setTerm] = useState("");
  const [hits, setHits] = useState(null);
  const [open, setOpen] = useState(false);
  const boxRef = useRef(null);
  const { playNow } = usePlayer();

  // Debounced: one request per pause in typing, not one per keystroke.
  useEffect(() => {
    if (term.trim().length < 2) { setHits(null); return undefined; }
    const timer = setTimeout(() => {
      api.searchAll(term.trim(), 6)
        .then((result) => { setHits(result); setOpen(true); })
        .catch(() => setHits(null));
    }, 220);
    return () => clearTimeout(timer);
  }, [term]);

  useEffect(() => {
    const away = (event) => {
      if (boxRef.current && !boxRef.current.contains(event.target)) {
        setOpen(false);
      }
    };
    document.addEventListener("mousedown", away);
    return () => document.removeEventListener("mousedown", away);
  }, []);

  const submit = (event) => {
    event.preventDefault();
    if (term.trim()) { setOpen(false); onSubmit(term.trim()); }
  };

  const nothing = hits && !hits.tracks.length && !hits.artists.length
    && !hits.genres.length && !hits.playlists.length;

  return (
    <div className="search-wrap" ref={boxRef}>
      <form onSubmit={submit} role="search">
        <span className="glass" aria-hidden="true"><Search size={16} /></span>
        <input
          className="search-input"
          type="search"
          value={term}
          placeholder="Songs, artists or genres"
          aria-label="Search music"
          onChange={(e) => setTerm(e.target.value)}
          onFocus={() => hits && setOpen(true)}
        />
      </form>

      {open && hits && (
        <div className="suggest">
          {hits.tracks.length > 0 && (
            <>
              <p className="sg-head">Songs</p>
              {hits.tracks.map((track) => (
                <button
                  key={track.id}
                  onClick={() => {
                    setOpen(false);
                    if (track.playable) playNow(track);
                    else onSubmit(term.trim());
                  }}
                >
                  {track.cover_url
                    ? <img src={track.cover_url} alt="" />
                    : <span style={{ width: 32 }} aria-hidden="true" />}
                  <span style={{ minWidth: 0, flex: 1 }}>
                    <span style={{ display: "block", fontSize: 13.5,
                                   fontWeight: 600 }}>
                      {track.title}
                    </span>
                    <span style={{ display: "block", fontSize: 12,
                                   color: "var(--dim)" }}>
                      {track.artist}
                    </span>
                  </span>
                  {!track.playable && (
                    <span className="unavailable">No audio</span>
                  )}
                </button>
              ))}
            </>
          )}

          {hits.artists.length > 0 && (
            <>
              <p className="sg-head">Artists</p>
              {hits.artists.map((artist) => (
                <button key={artist}
                        onClick={() => { setOpen(false); onSubmit(artist); }}>
                  <span style={{ fontSize: 13.5 }}>{artist}</span>
                </button>
              ))}
            </>
          )}

          {hits.genres.length > 0 && (
            <>
              <p className="sg-head">Genres</p>
              {hits.genres.map((genre) => (
                <button key={genre}
                        onClick={() => { setOpen(false); onOpenGenre(genre); }}>
                  <span style={{ fontSize: 13.5 }}>{genre}</span>
                </button>
              ))}
            </>
          )}

          {hits.playlists.length > 0 && (
            <>
              <p className="sg-head">Your playlists</p>
              {hits.playlists.map((playlist) => (
                <button key={playlist.id}
                        onClick={() => { setOpen(false); onSubmit(playlist.name); }}>
                  <span style={{ fontSize: 13.5 }}>{playlist.name}</span>
                </button>
              ))}
            </>
          )}

          {nothing && (
            <p className="sg-head" style={{ padding: 14 }}>No matches</p>
          )}
        </div>
      )}
    </div>
  );
}
