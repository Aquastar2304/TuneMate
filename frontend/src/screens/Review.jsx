import { useState } from "react";
import { DAY_CODES, MOODS } from "../api.js";

// Screen 2. The screen that distinguishes this app from a generic player:
// it shows exactly what the model understood and lets the user fix it.
//
// Every correction is also a labelled example. The before-and-after pairs
// are kept on each card and sent on, so the error analysis in the report
// has real data rather than anecdotes.

function changedFields(original, current) {
  return ["activity", "mood", "start_time", "end_time"].filter(
    (key) => (original[key] || "") !== (current[key] || "")
  ).concat(
    JSON.stringify(original.days) !== JSON.stringify(current.days) ? ["days"] : []
  );
}

function HobbyCard({ hobby, original, onChange, onRemove }) {
  const edited = changedFields(original, hobby);

  const setDay = (code) => {
    let days = hobby.days.includes("DAILY") ? [...DAY_CODES] : [...hobby.days];
    days = days.includes(code) ? days.filter((d) => d !== code) : [...days, code];
    if (days.length === 7) days = ["DAILY"];
    onChange({ ...hobby, days: days.length ? days : ["DAILY"] });
  };

  const active = (code) => hobby.days.includes("DAILY") || hobby.days.includes(code);

  return (
    <div className="card">
      <div className="row">
        <input
          value={hobby.activity}
          aria-label="Activity"
          onChange={(e) => onChange({ ...hobby, activity: e.target.value })}
          style={{ flex: 1, fontWeight: 600 }}
        />
        <button className="btn ghost small" onClick={onRemove}>
          Remove
        </button>
      </div>

      <div className="grid2" style={{ marginTop: 10 }}>
        <div>
          <label htmlFor={`mood-${hobby.key}`}>Mood</label>
          <select
            id={`mood-${hobby.key}`}
            value={hobby.mood}
            onChange={(e) => onChange({ ...hobby, mood: e.target.value })}
          >
            {MOODS.map((m) => (
              <option key={m} value={m}>{m}</option>
            ))}
          </select>
        </div>
        <div>
          <label>Time</label>
          <div className="row tight">
            <input
              type="time"
              aria-label="Start time"
              value={hobby.start_time || ""}
              onChange={(e) => onChange({ ...hobby, start_time: e.target.value || null })}
              style={{ flex: 1 }}
            />
            <input
              type="time"
              aria-label="End time"
              value={hobby.end_time || ""}
              onChange={(e) => onChange({ ...hobby, end_time: e.target.value || null })}
              style={{ flex: 1 }}
            />
          </div>
        </div>
      </div>

      <label>Days</label>
      <div className="row tight">
        {DAY_CODES.map((code) => (
          <button
            key={code}
            className={`day ${active(code) ? "on" : ""}`}
            onClick={() => setDay(code)}
            aria-pressed={active(code)}
          >
            {code[0] + code.slice(1).toLowerCase()}
          </button>
        ))}
      </div>

      {edited.length > 0 && (
        <div className="row tight" style={{ marginTop: 10 }}>
          <span className="pill edited">corrected: {edited.join(", ")}</span>
        </div>
      )}

      {hobby.source_sentence && (
        <p className="source">from your text: “{hobby.source_sentence}”</p>
      )}
    </div>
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
      <div className="topbar">
        <button className="back" onClick={onBack}>&larr; Edit text</button>
        <div className="spacer" />
        <span className="pill">{hobbies.length} found</span>
      </div>

      <h2 style={{ margin: "0 0 4px" }}>Did we get this right?</h2>
      <p className="lede">
        This is what the model understood. Fix anything that is wrong — your
        corrections are kept and used to improve the extraction.
        {analysis.processing_ms != null && ` Analysed in ${analysis.processing_ms} ms.`}
      </p>

      {error && <div className="notice error">{error}</div>}

      {analysis.unresolved?.length > 0 && (
        <div className="notice">
          No hobby found in {analysis.unresolved.length === 1 ? "this sentence" : "these sentences"}:
          <ul style={{ margin: "8px 0 0", paddingLeft: 18 }}>
            {analysis.unresolved.map((s, i) => (
              <li key={i} style={{ fontStyle: "italic" }}>{s}</li>
            ))}
          </ul>
        </div>
      )}

      {hobbies.map((hobby, index) => (
        <HobbyCard
          key={hobby.key}
          hobby={hobby}
          original={originals[index] || hobby}
          onChange={(next) => update(index, next)}
          onRemove={() => setHobbies(hobbies.filter((_, i) => i !== index))}
        />
      ))}

      {corrections > 0 && (
        <p className="lede" style={{ fontSize: 14 }}>
          {corrections} correction{corrections === 1 ? "" : "s"} made.
        </p>
      )}

      <button
        className="btn block"
        onClick={submit}
        disabled={busy || hobbies.length === 0}
      >
        {busy ? "Building your playlists…" : "Looks right — build my playlists"}
      </button>
    </>
  );
}
