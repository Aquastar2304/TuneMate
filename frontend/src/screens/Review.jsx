import { useState } from "react";
import { ArrowLeft } from "lucide-react";
import { DAY_CODES, MOODS } from "../api.js";

/* Did we get this right?
 *
 * The screen that sets TuneMate apart from a generic player: it shows
 * exactly what the language model understood and lets the listener fix it
 * before anything is saved. Every correction is also a labelled example,
 * kept for the error analysis in the report.
 */

const MOOD_HUE = {
  energetic: 8, uplifting: 42, calm: 190, focus: 262,
  "calm-creative": 288, melancholic: 222, neutral: 150,
};

const DAY_LABEL = {
  MON: "Mon", TUE: "Tue", WED: "Wed", THU: "Thu",
  FRI: "Fri", SAT: "Sat", SUN: "Sun",
};

function changedFields(original, current) {
  return ["activity", "mood", "start_time", "end_time"].filter(
    (key) => (original[key] || "") !== (current[key] || "")
  ).concat(
    JSON.stringify(original.days) !== JSON.stringify(current.days) ? ["days"] : []
  );
}

function HobbyCard({ hobby, original, index, onChange, onRemove }) {
  const edited = changedFields(original, hobby);
  const hue = MOOD_HUE[hobby.mood] ?? 262;
  const everyDay = hobby.days.includes("DAILY");

  const setDay = (code) => {
    let days = everyDay ? [...DAY_CODES] : [...hobby.days];
    days = days.includes(code) ? days.filter((d) => d !== code) : [...days, code];
    if (days.length === 7) days = ["DAILY"];
    onChange({ ...hobby, days: days.length ? days : ["DAILY"] });
  };

  const active = (code) => everyDay || hobby.days.includes(code);

  return (
    <article className="review-card">
      <div
        className="review-art"
        style={{
          background: `linear-gradient(145deg, hsl(${hue} 62% 50%), hsl(${hue + 26} 58% 24%))`,
        }}
        aria-hidden="true"
      >
        <span>{index + 1}</span>
      </div>

      <div className="review-body">
        <div className="review-top">
          <input
            className="field review-title"
            value={hobby.activity}
            aria-label="Activity"
            onChange={(e) => onChange({ ...hobby, activity: e.target.value })}
          />
          <button className="btn ghost small" onClick={onRemove}>
            Remove
          </button>
        </div>

        <div className="review-grid">
          <div>
            <label className="lbl" htmlFor={`mood-${hobby.key}`}>Mood</label>
            <select
              id={`mood-${hobby.key}`}
              className="sel"
              style={{ width: "100%" }}
              value={hobby.mood}
              onChange={(e) => onChange({ ...hobby, mood: e.target.value })}
            >
              {MOODS.map((m) => (
                <option key={m} value={m}>{m}</option>
              ))}
            </select>
          </div>
          <div>
            <label className="lbl" htmlFor={`start-${hobby.key}`}>Starts</label>
            <TimeSelect
              id={`start-${hobby.key}`}
              value={hobby.start_time}
              onChange={(value) => onChange({ ...hobby, start_time: value })}
            />
          </div>
          <div>
            <label className="lbl" htmlFor={`end-${hobby.key}`}>Ends</label>
            <TimeSelect
              id={`end-${hobby.key}`}
              value={hobby.end_time}
              onChange={(value) => onChange({ ...hobby, end_time: value })}
            />
          </div>
        </div>

        <div>
          <span className="lbl">
            Days {everyDay && <span style={{ color: "var(--accent)" }}>· every day</span>}
          </span>
          <div className="chips">
            {DAY_CODES.map((code) => (
              <button
                key={code}
                className={`chip ${active(code) ? "on" : ""}`}
                onClick={() => setDay(code)}
                aria-pressed={active(code)}
              >
                {DAY_LABEL[code] || code}
              </button>
            ))}
          </div>
        </div>

        {hobby.source_sentence && (
          <p className="review-source">
            From your text: &ldquo;{hobby.source_sentence}&rdquo;
          </p>
        )}

        {edited.length > 0 && (
          <span className="edited-tag">Edited: {edited.join(", ")}</span>
        )}
      </div>
    </article>
  );
}

export default function Review({ analysis, rawText, onBack, onConfirm, busy, error }) {
  const [hobbies, setHobbies] = useState(
    analysis.hobbies.map((h, i) => ({ ...h, key: `h${i}` }))
  );
  const originals = analysis.hobbies;

  const update = (index, next) =>
    setHobbies(hobbies.map((h, i) => (i === index ? next : h)));

  const corrections = hobbies.reduce(
    (total, h, i) => total + (originals[i] ? changedFields(originals[i], h).length : 0),
    0
  );

  const submit = () =>
    onConfirm(
      hobbies.map(({ key, ...rest }) => ({
        ...rest,
        start_time: rest.start_time || null,
        end_time: rest.end_time || null,
      })),
      rawText
    );

  return (
    <>
      <div className="row" style={{ paddingTop: 14 }}>
        <button className="btn ghost small" onClick={onBack}>
          <ArrowLeft size={16} /> Edit text
        </button>
      </div>

      <div className="page-head">
        <p className="eyebrow">
          Step 2 of 2 · {hobbies.length} {hobbies.length === 1 ? "hobby" : "hobbies"} found
        </p>
        <h1>Did we get this right?</h1>
        <p className="lede">
          This is what the model understood from your words. Fix anything
          that is wrong; nothing is saved until you confirm.
          {analysis.processing_ms != null
            && ` Read in ${(analysis.processing_ms / 1000).toFixed(1)} s.`}
        </p>
      </div>

      {error && <div className="notice warn" style={{ marginBottom: 18 }}>{error}</div>}

      {analysis.unresolved?.length > 0 && (
        <div className="notice" style={{ marginBottom: 18 }}>
          No hobby found in{" "}
          {analysis.unresolved.length === 1 ? "this sentence" : "these sentences"}:
          <ul style={{ margin: "8px 0 0", paddingLeft: 18, color: "var(--muted)" }}>
            {analysis.unresolved.map((s, i) => (
              <li key={i} style={{ fontStyle: "italic" }}>{s}</li>
            ))}
          </ul>
        </div>
      )}

      <div className="review-list">
        {hobbies.map((hobby, index) => (
          <HobbyCard
            key={hobby.key}
            index={index}
            hobby={hobby}
            original={originals[index] || hobby}
            onChange={(next) => update(index, next)}
            onRemove={() => setHobbies(hobbies.filter((_, i) => i !== index))}
          />
        ))}
      </div>

      {hobbies.length === 0 && (
        <div className="empty">
          <h3>Every hobby was removed</h3>
          <p style={{ color: "var(--dim)", marginTop: 6 }}>
            Go back and edit your text to try again.
          </p>
        </div>
      )}

      <div className="confirm-bar">
        <span style={{ color: "var(--muted)", fontSize: 14 }}>
          {corrections > 0
            ? `${corrections} correction${corrections === 1 ? "" : "s"} made`
            : "No corrections yet"}
        </span>
        <button
          className="btn"
          onClick={submit}
          disabled={busy || hobbies.length === 0}
        >
          {busy ? "Building your playlists…" : "✦ Looks right, build my playlists"}
        </button>
      </div>
    </>
  );
}

/* A time to the minute: hour, minute (00 to 59, every one) and AM/PM.
 * Stores "HH:MM" in 24-hour form, or null when cleared. Selects rather
 * than a clock dial, whose minute ring reads as 5-minute steps. */
function TimeSelect({ id, value, onChange }) {
  const [h24, m] = value ? value.split(":").map(Number) : [null, null];
  const hour12 = h24 === null ? "" : ((h24 + 11) % 12) + 1;
  const half = h24 === null ? "AM" : h24 < 12 ? "AM" : "PM";

  const set = (hour, minute, meridiem) => {
    if (hour === "" || hour === null) { onChange(null); return; }
    const h = (Number(hour) % 12) + (meridiem === "PM" ? 12 : 0);
    const mm = minute === "" || minute === null ? 0 : Number(minute);
    onChange(`${String(h).padStart(2, "0")}:${String(mm).padStart(2, "0")}`);
  };

  return (
    <span className="time-select" id={id}>
      <select className="field" aria-label="Hour" value={hour12}
              onChange={(e) => set(e.target.value, m ?? 0, half)}>
        <option value="">--</option>
        {Array.from({ length: 12 }, (_, i) => i + 1).map((h) => (
          <option key={h} value={h}>{h}</option>
        ))}
      </select>
      <span className="time-colon">:</span>
      <select className="field" aria-label="Minute" value={m ?? ""}
              disabled={h24 === null}
              onChange={(e) => set(hour12, e.target.value, half)}>
        {Array.from({ length: 60 }, (_, i) => i).map((mm) => (
          <option key={mm} value={mm}>{String(mm).padStart(2, "0")}</option>
        ))}
      </select>
      <select className="field" aria-label="AM or PM" value={half}
              disabled={h24 === null}
              onChange={(e) => set(hour12, m ?? 0, e.target.value)}>
        <option value="AM">AM</option>
        <option value="PM">PM</option>
      </select>
    </span>
  );
}
