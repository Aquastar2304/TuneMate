import { useState } from "react";
import { Check, Clock, PenLine } from "lucide-react";

/* Describe your routine.
 *
 * The placeholder and the example chips do real work: a concrete example
 * of a sentence that parses well raises extraction accuracy more than most
 * model tuning does, because it shows the kind of sentence to write.
 *
 * The page header and Sign out live in the shell around this screen, so it
 * draws neither itself.
 */
const PLACEHOLDER =
  "For example: I go running early in the morning, study for two hours " +
  "after dinner, and paint on Sunday afternoons.";

const EXAMPLES = [
  "I go running every morning around 6.",
  "I study for about two hours after dinner.",
  "On Sunday evenings I like to sketch.",
  "I practise guitar on Saturday afternoons.",
  "I meditate for 20 minutes before bed.",
  "I go to the gym on weekday evenings.",
];

const LIMIT = 5000;

export default function HobbyInput({ initialText, onAnalyze, busy, error }) {
  const [text, setText] = useState(initialText || "");
  const ready = text.trim().length >= 5;

  const addExample = (sentence) => {
    setText((current) => {
      const base = current.trim();
      return (base ? base + " " : "") + sentence;
    });
  };

  return (
    <>
      <div className="page-head">
        <p className="eyebrow">For your hobbies</p>
        <h1>What does your week look like?</h1>
        <p className="lede">
          Write a few sentences about what you do and when. TuneMate picks
          out each activity, works out its time and mood, and builds a
          playlist for it. You check everything before anything is saved.
        </p>
      </div>

      {/* The text is never cleared on failure: losing a paragraph because
          the server hiccuped is the worst thing this screen could do. */}
      {error && (
        <div className="notice warn" style={{ marginBottom: 18 }}>
          <strong>{error.title}</strong>
          <p style={{ color: "var(--muted)", marginTop: 4 }}>{error.message}</p>
        </div>
      )}

      <div className="compose">
        <textarea
          className="field routine"
          value={text}
          placeholder={PLACEHOLDER}
          onChange={(e) => setText(e.target.value.slice(0, LIMIT))}
          maxLength={LIMIT}
          rows={7}
          aria-label="Your routine"
          autoFocus
        />
        <div className="compose-foot">
          <span className="counter">
            {text.length.toLocaleString()} / {LIMIT.toLocaleString()}
          </span>
          <button
            className="btn"
            onClick={() => onAnalyze(text.trim())}
            disabled={busy || !ready}
          >
            {busy ? "Analysing…" : "✦ Analyze my routine"}
          </button>
        </div>
      </div>

      <div className="section" style={{ marginTop: 26 }}>
        <p className="nav-label" style={{ padding: "0 0 10px" }}>
          Need a start? Tap to add
        </p>
        <div className="chips">
          {EXAMPLES.map((sentence) => (
            <button key={sentence} className="chip"
                    onClick={() => addExample(sentence)}>
              + {sentence}
            </button>
          ))}
        </div>
      </div>

      <div className="tips">
        <div className="tip">
          <span className="tip-ico" aria-hidden="true"><Clock size={16} /></span>
          <span>
            <strong>Say when.</strong> &ldquo;after dinner&rdquo;,
            &ldquo;around 6&rdquo; or &ldquo;on Sunday evenings&rdquo; all work.
          </span>
        </div>
        <div className="tip">
          <span className="tip-ico" aria-hidden="true"><PenLine size={16} /></span>
          <span>
            <strong>One activity per sentence</strong> gives the cleanest
            results.
          </span>
        </div>
        <div className="tip">
          <span className="tip-ico" aria-hidden="true"><Check size={16} /></span>
          <span>
            <strong>Nothing is saved yet.</strong> You review and fix every
            hobby on the next screen.
          </span>
        </div>
      </div>
    </>
  );
}
