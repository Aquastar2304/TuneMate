import { Card, Empty, Section } from "../components/Bits.jsx";
import { Plus, Sparkles } from "lucide-react";
import { formatGap, minutesUntil } from "../api.js";
import useNow from "../useNow.js";

/* AI Recommendations: the feature that is TuneMate rather than a
 * generic music app.
 *
 * Every card here came from a sentence the listener wrote about their
 * week. The source sentence is shown on each one, so the extraction is
 * always auditable from the interface, and the mood and time window are
 * shown as chips rather than hidden.
 */
export default function Recommendations({ hobbies, playlists, onOpen,
                                          onAddMore, onRegenerate, busy }) {
  const now = useNow();
  const playlistFor = (hobbyId) =>
    playlists.find((p) => p.hobby_id === hobbyId);

  if (!hobbies.length) {
    return (
      <>
        <div className="page-head">
          <p className="eyebrow">For your hobbies</p>
          <h1>AI Recommendations</h1>
        </div>
        <Empty
          icon={<Sparkles size={34} strokeWidth={1.8} />}
          title="Tell TuneMate about your week"
          action={<button className="btn" onClick={onAddMore}>
            Describe my routine
          </button>}
        >
          Write a few sentences about what you do and when. TuneMate finds
          the activities, works out their times, and builds a playlist for
          each one.
        </Empty>
      </>
    );
  }

  return (
    <>
      <div className="page-head">
        <p className="eyebrow">For your hobbies</p>
        <h1>AI Recommendations</h1>
        <p className="lede">
          Built from your own description of your week. Each playlist is
          matched to the mood of that activity, and refreshes as you rate
          the music.
        </p>
        <div className="row" style={{ marginTop: 16 }}>
          <button className="btn" onClick={onAddMore}>
            <Plus size={16} /> Add more hobbies
          </button>
          <button className="btn ghost" onClick={onRegenerate} disabled={busy}>
            {busy ? "Regenerating…" : "Regenerate all"}
          </button>
        </div>
      </div>

      <Section title="Your hobby playlists"
               subtitle={`${hobbies.length} ${
                 hobbies.length === 1 ? "activity" : "activities"}`}>
        <div className="grid">
          {hobbies.map((hobby) => {
            const playlist = playlistFor(hobby.id);
            const minutes = minutesUntil(hobby, now);
            return (
              <Card
                key={hobby.id}
                title={playlist ? playlist.name : hobby.activity}
                subtitle={`${hobby.mood} · ${
                  hobby.start_time ? `${hobby.start_time} · ` : ""}${
                  formatGap(minutes)}`}
                icon={<Sparkles size={34} strokeWidth={1.8} />}
                cover={playlist?.cover_url}
                onOpen={() => playlist && onOpen(playlist.id, hobby)}
              />
            );
          })}
        </div>
      </Section>

      <Section title="Where these came from"
               subtitle="your own words, as TuneMate read them">
        <div style={{ display: "flex", flexDirection: "column", gap: 10 }}>
          {hobbies.map((hobby) => (
            <div key={hobby.id} className="notice"
                 style={{ background: "var(--card)",
                          border: "1px solid var(--line)" }}>
              <div className="chips" style={{ marginBottom: 8 }}>
                <span className="chip on">{hobby.activity}</span>
                <span className="chip">{hobby.mood}</span>
                {hobby.start_time && (
                  <span className="chip">
                    {hobby.start_time}
                    {hobby.end_time ? `–${hobby.end_time}` : ""}
                  </span>
                )}
                <span className="chip">
                  {(hobby.days || []).join(", ") || "DAILY"}
                </span>
              </div>
              {hobby.source_sentence && (
                <p style={{ color: "var(--dim)", fontSize: 13.5,
                            fontStyle: "italic" }}>
                  “{hobby.source_sentence}”
                </p>
              )}
            </div>
          ))}
        </div>
      </Section>
    </>
  );
}
