import { useEffect, useState } from "react";
import { api } from "../api.js";
import { Loading, Section } from "../components/Bits.jsx";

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
 * Languages are deliberately absent. The catalogue holds one track
 * tagged "indian" and nothing in Telugu, Kannada or Hindi, so offering
 * those categories would be inventing data.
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

export default function Browse({ onOpenGenre, onOpenMood }) {
  const [genres, setGenres] = useState(null);

  useEffect(() => {
    api.genres(5).then(setGenres).catch(() => setGenres([]));
  }, []);

  return (
    <>
      <div className="page-head">
        <p className="eyebrow">Browse</p>
        <h1>Categories</h1>
        <p className="lede">
          Pick a mood, an activity or a genre. Moods and activities are
          scored from each song by the same engine that builds your hobby
          playlists, so they work even though the catalogue carries no
          mood tags.
        </p>
      </div>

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

      <Section title="Activities"
               subtitle="each listens to the mood named on the tile">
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

      <Section title="Genres"
               subtitle="read from the catalogue, not from a fixed list">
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
                <span className="cat-n">
                  {item.track_count} {item.track_count === 1 ? "track" : "tracks"}
                </span>
              </button>
            ))}
          </div>
        )}
      </Section>
    </>
  );
}
