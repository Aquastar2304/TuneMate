import { useEffect, useMemo, useRef, useState } from "react";
import { ChevronLeft, ExternalLink, MapPin, Play, Search, Shuffle, X } from "lucide-react";
import { api } from "../api.js";
import { Empty, Loading } from "../components/Bits.jsx";
import TrackList from "../components/TrackList.jsx";
import { DownloadAllButton } from "../components/DownloadButton.jsx";
import { usePlayer } from "../player/PlayerProvider.jsx";
import { labelsFor, sourceName, useReference, withCover } from "../regionalArt.js";
import "./regional.css";

/* TuneMate Regional (2.0, phases 2-3).
 *
 *   #/regional            India: search, language and style filters, every
 *                         state with its real song count, the songs
 *   #/regional/IN-KA      one state: its songs, filters, credits
 *
 * Only reviewed, openly licensed recordings are here (Wikimedia Commons,
 * Internet Archive). Counts are real: a state with no music yet says so
 * instead of being padded with something that does not belong to it.
 */

const PAGE = 40;

function useDebounced(value, ms = 250) {
  const [out, setOut] = useState(value);
  useEffect(() => {
    const t = setTimeout(() => setOut(value), ms);
    return () => clearTimeout(t);
  }, [value, ms]);
  return out;
}

function FilterChips({ label, items, value, onChange }) {
  if (!items.length) return null;
  return (
    <div className="rg-filter">
      <span className="rg-filter-label">{label}</span>
      <div className="chips rg-chips no-swipe" role="group" aria-label={label}>
        {items.map((item) => {
          const on = value === item.key;
          return (
            <button key={item.key} type="button" aria-pressed={on}
                    className={`chip ${on ? "on" : ""}`}
                    onClick={() => onChange(on ? null : item.key)}>
              {item.label}
              {item.native && item.native !== item.label && (
                <span className="rg-native">{item.native}</span>
              )}
              <span className="rg-count">{item.tracks}</span>
            </button>
          );
        })}
      </div>
    </div>
  );
}

function StateTile({ region, onOpen }) {
  const has = region.tracks > 0;
  return (
    <button type="button" className={`rg-state ${has ? "has" : "none"}`}
            onClick={() => onOpen(region.code)}
            aria-label={`${region.label}, ${has ? `${region.tracks} songs` : "no songs yet"}`}>
      <span className="rg-state-name">{region.label}</span>
      <span className="rg-state-count">
        {has ? `${region.tracks} ${region.tracks === 1 ? "song" : "songs"}` : "No songs yet"}
      </span>
      {region.type === "union_territory" && <span className="rg-ut">UT</span>}
    </button>
  );
}

function Credits({ tracks }) {
  const credited = tracks.filter((t) => t.credit || t.attribution_url);
  if (!credited.length) return null;
  return (
    <details className="rg-credits">
      <summary>Credits and licences ({credited.length})</summary>
      <ul>
        {credited.map((t) => (
          <li key={t.id}>
            <strong>{t.title}</strong>
            <span>{t.credit || `${t.artist}, via ${sourceName(t)}`}</span>
            {t.attribution_url && (
              <a href={t.attribution_url} target="_blank" rel="noopener noreferrer">
                Source <ExternalLink size={12} aria-hidden="true" />
              </a>
            )}
          </li>
        ))}
      </ul>
    </details>
  );
}

/* The songs for the current filters, a page at a time. */
function useRegionalTracks({ region, language, style, q }) {
  const [state, setState] = useState({ tracks: null, total: 0, loading: true, error: null });
  const request = useRef(0);
  const load = async (offset = 0) => {
    const mine = ++request.current;
    setState((s) => ({ ...s, loading: true, error: null }));
    try {
      const page = await api.regionalTracks({ region, language, style, q, limit: PAGE, offset });
      if (mine !== request.current) return;
      const tracks = page.tracks.map(withCover);
      setState((s) => ({
        tracks: offset ? [...(s.tracks || []), ...tracks] : tracks,
        total: page.total, loading: false, error: null,
      }));
    } catch (error) {
      if (mine === request.current) setState((s) => ({ ...s, loading: false, error: error.message }));
    }
  };
  useEffect(() => { load(0); }, [region, language, style, q]);   // eslint-disable-line react-hooks/exhaustive-deps
  return { ...state, more: () => load(state.tracks?.length || 0) };
}

export default function Regional({ regionCode = null, onGo, onAddTo }) {
  const ref = useReference();
  const labels = useMemo(() => labelsFor(ref), [ref]);
  const [overview, setOverview] = useState(null);
  const [problem, setProblem] = useState(null);
  const [language, setLanguage] = useState(null);
  const [style, setStyle] = useState(null);
  const [term, setTerm] = useState("");
  const q = useDebounced(term.trim());
  const { playTracks } = usePlayer();

  useEffect(() => {
    api.regionalOverview().then(setOverview).catch((error) => setProblem(error.message));
  }, []);
  // On a state page the filters count only that state's songs.
  const [facets, setFacets] = useState(null);
  useEffect(() => {
    setFacets(null);
    if (!regionCode) return undefined;
    let live = true;
    api.regionalOverview("IN", regionCode)
      .then((data) => { if (live) setFacets(data); })
      .catch(() => {});                 // fall back to the country-wide chips
    return () => { live = false; };
  }, [regionCode]);
  // A new state starts with no filters.
  useEffect(() => { setLanguage(null); setStyle(null); setTerm(""); }, [regionCode]);

  const region = regionCode
    ? overview?.regions.find((r) => r.code === regionCode) || null : null;
  const list = useRegionalTracks({ region: regionCode, language, style, q: q || null });

  // States matching the search box (overview only).
  const matchedStates = useMemo(() => {
    if (regionCode || !q || !overview) return [];
    const needle = q.toLowerCase();
    return overview.regions.filter((r) => r.label.toLowerCase().includes(needle));
  }, [overview, q, regionCode]);

  const chipSource = (regionCode && facets) || overview;
  const languageItems = (chipSource?.languages || []).map((l) => ({
    ...l, native: labels.native(l.key),
  }));
  const styleItems = chipSource?.styles || [];

  const states = useMemo(() => {
    if (!overview) return [];
    return [...overview.regions].sort((a, b) => (b.tracks - a.tracks)
      || a.label.localeCompare(b.label));
  }, [overview]);
  const withMusic = states.filter((s) => s.tracks > 0).length;

  const context = {
    kind: "regional", id: regionCode || "IN",
    name: region ? `Regional · ${region.label}` : "Regional · India",
  };
  const playAll = (shuffle = false) => {
    const tracks = list.tracks || [];
    if (!tracks.length) return;
    const start = shuffle ? Math.floor(Math.random() * tracks.length) : 0;
    playTracks(tracks, start, context);
  };

  if (problem) {
    return <div className="notice warn">{problem}</div>;
  }
  if (!overview) return <Loading label="Loading regional music" />;

  const filtersOn = Boolean(language || style || q);

  return (
    <div className="regional">
      {regionCode ? (
        <header className="rg-hero rg-hero-state">
          <button className="rg-back" onClick={() => onGo("regional")}>
            <ChevronLeft size={16} /> All of India
          </button>
          <p className="eyebrow">{region?.type === "union_territory" ? "Union territory" : "State"}</p>
          <h1><MapPin size={26} aria-hidden="true" /> {region?.label || labels.region(regionCode)}</h1>
          <p className="hero-sub">
            {region?.tracks
              ? `${region.tracks} openly licensed ${region.tracks === 1 ? "recording" : "recordings"}`
              : "No openly licensed recordings from here yet"}
          </p>
        </header>
      ) : (
        <header className="rg-hero">
          <p className="eyebrow">Regional</p>
          <h1>Sounds of India</h1>
          <p className="hero-sub">Discover the music, culture and sounds of India.</p>
          <p className="rg-stats">
            <strong>{overview.total}</strong> songs ·{" "}
            <strong>{withMusic}</strong> of {states.length} states and UTs ·{" "}
            <strong>{overview.languages.length}</strong> languages
          </p>
        </header>
      )}

      <label className="rg-search">
        <Search size={16} aria-hidden="true" />
        <input className="field" value={term} onChange={(e) => setTerm(e.target.value)}
               placeholder={regionCode ? "Search songs or artists" : "Search songs, artists or states"}
               aria-label="Search regional music" />
        {term && (
          <button type="button" className="rg-clear" aria-label="Clear search"
                  onClick={() => setTerm("")}><X size={14} /></button>
        )}
      </label>

      <FilterChips label="Language" items={languageItems} value={language} onChange={setLanguage} />
      <FilterChips label="Style" items={styleItems} value={style} onChange={setStyle} />

      {matchedStates.length > 0 && (
        <section className="section">
          <div className="section-head"><h2>States</h2></div>
          <div className="rg-states">
            {matchedStates.map((r) => (
              <StateTile key={r.code} region={r} onOpen={(code) => onGo("regional", code)} />
            ))}
          </div>
        </section>
      )}

      {!regionCode && !filtersOn && (
        <section className="section">
          <div className="section-head">
            <h2>States and union territories</h2>
          </div>
          <div className="rg-states">
            {states.map((r) => (
              <StateTile key={r.code} region={r} onOpen={(code) => onGo("regional", code)} />
            ))}
          </div>
          <p className="rg-honest">
            We only add music its creators have openly licensed, so some states have
            few or no songs yet. Each one shows its real count.
          </p>
        </section>
      )}

      <section className="section">
        <div className="section-head">
          <h2>
            {filtersOn ? "Matching songs" : regionCode ? "Songs" : "All regional songs"}
            {list.tracks && <span className="rg-total"> · {list.total}</span>}
          </h2>
          {list.tracks?.length > 0 && (
            <div className="row">
              <button className="btn small" onClick={() => playAll(false)}>
                <Play size={15} fill="currentColor" /> Play all
              </button>
              <button className="btn ghost small" onClick={() => playAll(true)}>
                <Shuffle size={15} /> Shuffle
              </button>
              {/* The songs loaded so far; "Load more" brings in the rest. */}
              <DownloadAllButton tracks={list.tracks} className="btn ghost small" />
            </div>
          )}
        </div>

        {list.error && <div className="notice warn">{list.error}</div>}
        {list.tracks === null && list.loading && <Loading label="Loading songs" />}
        {list.tracks && list.tracks.length === 0 && !list.loading && (
          <Empty icon={<MapPin size={34} strokeWidth={1.8} />}
                 title={filtersOn ? "Nothing matches" : "No songs here yet"}>
            {filtersOn
              ? "Try another language or style, or clear the search."
              : "We have not found openly licensed recordings from here yet."}
          </Empty>
        )}
        {list.tracks && list.tracks.length > 0 && (
          <>
            <TrackList tracks={list.tracks} context={context} onAddTo={onAddTo} />
            {list.tracks.length < list.total && (
              <button className="btn ghost small rg-more" disabled={list.loading}
                      onClick={list.more}>
                {list.loading ? "Loading…" : "Load more"}
              </button>
            )}
            <Credits tracks={list.tracks} />
          </>
        )}
      </section>
    </div>
  );
}
