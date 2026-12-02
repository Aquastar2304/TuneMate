import { useEffect, useMemo, useRef, useState } from "react";
import { Check, Search, X } from "lucide-react";
import { api } from "../api.js";
import { FALLBACK_COVER } from "../cover.js";
import { Overlay } from "./Bits.jsx";

/* Pick songs for one of your playlists: search or browse, tick as many as
 * you like, add them in one go. Songs already in the playlist show as
 * added and cannot be picked again, so nothing is doubled by accident. */
export default function AddSongs({ playlist, onClose, onAdded }) {
  const [query, setQuery] = useState("");
  const [tracks, setTracks] = useState([]);
  const [total, setTotal] = useState(0);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState(null);
  const [picked, setPicked] = useState(() => new Map());   // id -> track
  const already = useMemo(() => new Set((playlist.tracks || []).map((t) => t.id)), [playlist]);
  const request = useRef(0);

  const load = async (q, offset = 0) => {
    const mine = ++request.current;
    setLoading(true);
    try {
      const page = await api.browse({ q: q.trim() || undefined, playableOnly: true,
                                      sort: q.trim() ? "title" : "recent", limit: 40, offset });
      if (mine !== request.current) return;
      setTracks((prev) => (offset ? [...prev, ...page.tracks] : page.tracks));
      setTotal(page.total ?? page.tracks.length);
      setProblem(null);
    } catch (error) {
      if (mine === request.current) setProblem(error.message);
    } finally {
      if (mine === request.current) setLoading(false);
    }
  };

  // Search as you type, a moment after the last key.
  useEffect(() => {
    const timer = setTimeout(() => load(query), query ? 250 : 0);
    return () => clearTimeout(timer);
  }, [query]);  // eslint-disable-line react-hooks/exhaustive-deps

  const toggle = (track) => {
    if (already.has(track.id)) return;
    setPicked((prev) => {
      const next = new Map(prev);
      if (next.has(track.id)) next.delete(track.id); else next.set(track.id, track);
      return next;
    });
  };

  const add = async () => {
    if (!picked.size) return;
    setBusy(true);
    try {
      const updated = await api.addToPlaylist(playlist.id, [...picked.keys()]);
      onAdded(updated, picked.size);
    } catch (error) {
      setProblem(error.message);
      setBusy(false);
    }
  };

  return (
    <Overlay onDismiss={onClose}>
    <div className="scrim sheet-scrim" role="dialog" aria-modal="true" aria-label="Add songs"
         onClick={(e) => { if (e.target === e.currentTarget) onClose(); }}>
      <div className="modal add-songs">
        <div className="as-head">
          <h3>Add songs</h3>
          <button className="icon-btn" onClick={onClose} aria-label="Close"><X size={18} /></button>
        </div>
        <label className="as-search">
          <Search size={16} aria-hidden="true" />
          <input className="field" placeholder="Search songs or artists" value={query}
                 autoFocus onChange={(e) => setQuery(e.target.value)} />
        </label>

        {problem && <div className="notice warn">{problem}</div>}

        <div className="as-list" role="listbox" aria-multiselectable="true">
          {tracks.map((track) => {
            const inPlaylist = already.has(track.id);
            const on = picked.has(track.id);
            return (
              <button key={track.id} role="option" aria-selected={on || inPlaylist}
                      className={`as-row ${on ? "on" : ""} ${inPlaylist ? "added" : ""}`}
                      disabled={inPlaylist} onClick={() => toggle(track)}>
                <img src={track.cover_url || FALLBACK_COVER} alt="" loading="lazy" />
                <span className="as-text">
                  <span className="as-title">{track.title}</span>
                  <span className="as-artist">{track.artist}</span>
                </span>
                {inPlaylist
                  ? <span className="as-tag">Added</span>
                  : <span className={`as-check ${on ? "on" : ""}`} aria-hidden="true">
                      {on && <Check size={14} strokeWidth={3} />}
                    </span>}
              </button>
            );
          })}
          {!loading && !tracks.length && <p className="as-empty">No songs found</p>}
          {loading && <p className="as-empty">Loading…</p>}
          {!loading && tracks.length < total && (
            <button className="btn ghost small as-more" onClick={() => load(query, tracks.length)}>
              Load more
            </button>
          )}
        </div>

        <div className="as-foot">
          <button className="btn as-add" disabled={!picked.size || busy} onClick={add}>
            {busy ? "Adding…" : picked.size
              ? `Add ${picked.size} ${picked.size === 1 ? "song" : "songs"}` : "Select songs"}
          </button>
        </div>
      </div>
    </div>
    </Overlay>
  );
}
