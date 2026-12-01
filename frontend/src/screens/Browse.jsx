import { useEntryState } from "../navigation.js";
import { useEffect, useState } from "react";
import { ChevronRight, Play } from "lucide-react";
import { api } from "../api.js";
import { Loading, Section } from "../components/Bits.jsx";
import HScroll from "../components/HScroll.jsx";
import { usePlayer } from "../player/PlayerProvider.jsx";
import { useReference } from "../regionalArt.js";
import { orderForDisplay } from "../displayOrder.js";
import { messageFor } from "../messages.js";

/* Browse Categories.
 *
 * Three kinds, and each is backed by something real:
 *
 *   Genres      the genre column, read from the catalogue itself, so a
 *               genre with no tracks never appears.
 *   Moods       the seven mood profiles from section 5, resolved by the
 *               recommender against the audio features.
 *   Activities  a named mapping onto those same moods. The mapping is
 *               the only editorial judgement here and it is stated in
 *               the open, below.
 *
 * Regional (2.0): the reviewed Indian recordings, by language. Only
 * languages that have songs are offered, and each opens real songs.
 */

const MOODS = [
  { id: "energetic",     label: "Energetic",  hue: 8 },
  { id: "uplifting",     label: "Happy",      hue: 42 },
  { id: "calm",          label: "Calm",       hue: 190 },
  { id: "focus",         label: "Focus",      hue: 262 },
  { id: "calm-creative", label: "Creative",   hue: 288 },
  { id: "melancholic",   label: "Melancholy", hue: 222 },
  { id: "neutral",       label: "Anything",   hue: 150 },
];

/* Activity -> mood. Each one says which mood it listens to, so nothing
 * here pretends to be a tag the catalogue does not have. */
export const ACTIVITIES = [
  { id: "studying",   label: "Studying",   mood: "focus",         hue: 262 },
  { id: "coding",     label: "Coding",     mood: "focus",         hue: 248 },
  { id: "working",    label: "Working",    mood: "focus",         hue: 230 },
  { id: "gym",        label: "Gym",        mood: "energetic",     hue: 4 },
  { id: "running",    label: "Running",    mood: "energetic",     hue: 20 },
  { id: "walking",    label: "Walking",    mood: "uplifting",     hue: 48 },
  { id: "meditation", label: "Meditation", mood: "calm",          hue: 176 },
  { id: "sleeping",   label: "Sleeping",   mood: "calm",          hue: 205 },
  { id: "creating",   label: "Creating",   mood: "calm-creative", hue: 292 },
];

function tile(hue) {
  return {
    background:
      `linear-gradient(145deg, hsl(${hue} 62% 46%), hsl(${hue + 24} 58% 26%))`,
  };
}

const LANG_HUES = [262, 28, 330, 190, 150, 8, 42, 288, 222, 110, 350, 205, 60, 175, 300];

/* Regional, by language: a row of languages, then that language's songs.
 * Both rows scroll sideways (swipe, drag or arrows). */
function RegionalByLanguage({ onSeeAll }) {
  const ref = useReference();
  const { playTracks } = usePlayer();
  const [languages, setLanguages] = useState(null);
  const [picked, setPicked] = useEntryState("lang", null);   // kept when coming back
  const [songs, setSongs] = useState(null);

  useEffect(() => {
    api.regionalOverview()
      .then((o) => {
        // Real languages first; "Instrumental (no lyrics)" at the end.
        const langs = o.languages.filter((l) => l.tracks > 0)
          .sort((a, b) => (a.key === "zxx") - (b.key === "zxx"));
        setLanguages(langs);
        setPicked((p) => p || langs[0]?.key || null);
      })
      .catch(() => setLanguages([]));
  }, []);
  useEffect(() => {
    if (!picked) return undefined;
    let live = true;
    setSongs(null);
    api.regionalTracks({ language: picked, limit: 20 })
      .then((page) => {
        if (live) setSongs(orderForDisplay(page.tracks.filter((t) => t.playable), `browse:${picked}`));
      })
      .catch(() => { if (live) setSongs([]); });
    return () => { live = false; };
  }, [picked]);

  if (languages === null) return <Loading label="Loading regional music" />;
  if (!languages.length) return null;
  const native = (code) => (ref?.languages || []).find((l) => l.code === code)?.native;
  const name = languages.find((l) => l.key === picked)?.label || "";
  const context = { kind: "regional", id: `lang-${picked}`, name: `Regional · ${name}` };

  return (
    <>
      <HScroll label="Regional languages" className="br-langs">
        {languages.map((l, i) => {
          const n = native(l.key);
          return (
            <button key={l.key} className={`cat br-lang ${picked === l.key ? "on" : ""}`}
                    style={tile(LANG_HUES[i % LANG_HUES.length])} aria-pressed={picked === l.key}
                    onClick={() => setPicked(l.key)}>
              {l.label}
              {n && n !== l.label && <span className="cat-n">{n}</span>}
            </button>
          );
        })}
      </HScroll>

      <div className="section-head br-songs-head">
        <h3>{name}</h3>
        <button className="more" onClick={() => onSeeAll(picked)}>
          See all <ChevronRight size={14} aria-hidden="true" />
        </button>
      </div>
      {songs === null && <Loading label="Loading songs" />}
      {songs && songs.length > 0 && (
        <HScroll label={`${name} songs`} className="br-songs">
          {songs.map((t, i) => (
            <button key={t.id} className="br-song" onClick={() => playTracks(songs, i, context)}
                    aria-label={`Play ${t.title} by ${t.artist}`}>
              <span className="br-song-art">
                <img src={t.cover_url} alt="" loading="lazy" draggable="false" />
                <span className="br-song-play" aria-hidden="true"><Play size={16} fill="currentColor" /></span>
              </span>
              <span className="br-song-title">{t.title}</span>
              <span className="br-song-artist">{t.artist}</span>
            </button>
          ))}
        </HScroll>
      )}
    </>
  );
}

export default function Browse({ onOpenGenre, onOpenMood, onRegionalLanguage = () => {} }) {
  const [genres, setGenres] = useState(null);

  useEffect(() => {
    api.genres(5).then(setGenres).catch(() => setGenres([]));
  }, []);

  return (
    <>
      <div className="page-head">
        <p className="eyebrow">Browse</p>
        <h1>Categories</h1>
      </div>

      <Section title="Regional" subtitle={messageFor("browseRegional")}>
        <RegionalByLanguage onSeeAll={onRegionalLanguage} />
      </Section>

      <Section title="Moods">
        <div className="cats">
          {MOODS.map((mood) => (
            <button key={mood.id} className="cat" style={tile(mood.hue)}
                    onClick={() => onOpenMood(mood.id, mood.label)}>
              {mood.label}
            </button>
          ))}
        </div>
      </Section>

      <Section title="Activities">
        <div className="cats">
          {ACTIVITIES.map((activity) => (
            <button key={activity.id} className="cat" style={tile(activity.hue)}
                    onClick={() => onOpenMood(activity.mood, activity.label)}>
              {activity.label}
              <span className="cat-n">{activity.mood}</span>
            </button>
          ))}
        </div>
      </Section>

      <Section title="Genres">
        {genres === null && <Loading label="Reading the catalogue" />}
        {genres !== null && (
          <div className="cats">
            {genres.map((item, index) => (
              <button
                key={item.genre}
                className="cat"
                style={tile((index * 37) % 360)}
                onClick={() => onOpenGenre(item.genre)}
              >
                {item.genre}
              </button>
            ))}
          </div>
        )}
      </Section>
    </>
  );
}
