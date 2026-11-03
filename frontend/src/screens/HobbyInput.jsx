import { useState } from "react";

// Screen 1. The placeholder is doing real work: section 10 notes that a
// concrete example raises extraction accuracy more than most model
// tuning, because it shows the user the kind of sentence that parses well.
const PLACEHOLDER =
  "Tell us about your routine. For example: I go running early in the " +
  "morning, study at night, and paint on Sunday afternoons.";

export default function HobbyInput({ initialText, onAnalyze, busy, error, onSignOut }) {
  const [text, setText] = useState(initialText || "");

  return (
    <>
      <div className="topbar">
        <h1>TuneMate</h1>
        <div className="spacer" />
        <button className="back" onClick={onSignOut}>Sign out</button>
      </div>

      <h2 style={{ margin: "0 0 4px" }}>What does your day look like?</h2>
      <p className="lede">
        Write a few sentences. We will pick out your hobbies, work out when
        you do them, and build a playlist for each.
      </p>

      {/* The text is never cleared on failure - losing someone's paragraph
          because the server hiccuped is the worst thing this screen can do. */}
      {error && (
        <div className={`notice ${error.kind === "offline" ? "offline" : "error"}`}>
          <strong>{error.title}</strong>
          <div>{error.message}</div>
        </div>
      )}

      <textarea
        value={text}
        placeholder={PLACEHOLDER}
        onChange={(e) => setText(e.target.value)}
        maxLength={5000}
        aria-label="Your routine"
      />

      <div className="row" style={{ marginTop: 12 }}>
        <button
          className="btn"
          onClick={() => onAnalyze(text.trim())}
          disabled={busy || text.trim().length < 5}
        >
          {busy ? "Analysing…" : "Analyze"}
        </button>
        <span className="pill">{text.length}/5000</span>
      </div>
    </>
  );
}
