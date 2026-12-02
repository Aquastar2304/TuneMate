import { useEffect, useMemo, useState } from "react";
import {
  BookOpen, Check, ChevronLeft, Dumbbell, Leaf, MapPin, Moon, Plane, Search,
  ShieldCheck, Sun, Sunrise, Sunset, X,
} from "lucide-react";
import { api } from "../api.js";
import { Overlay } from "../components/Bits.jsx";
import Logo from "../components/Logo.jsx";
import "./onboarding.css";

/* First-run onboarding (TuneMate 2.0, phase 1), and the same screens for
 * editing preferences later from Profile.
 *
 *   1 About you        name, age group, state, city
 *   2 Your music       languages, genres, regional styles, artists
 *   3 When you listen  times of day, activities
 *   then a short "all set" screen.
 *
 * Every step is saved when the listener moves on, so closing the app half
 * way and coming back resumes at the same step with the same answers.
 * Everything can be skipped; "Skip for now" finishes onboarding with
 * whatever was answered, and it never shows again (Profile can edit it).
 */

export const STEPS = ["About you", "Your music", "When you listen"];

const TIME_ICONS = { morning: Sunrise, afternoon: Sun, evening: Sunset, late_night: Moon };
const TIME_HINTS = {
  morning: "6 am – noon", afternoon: "noon – 5 pm",
  evening: "5 pm – 10 pm", late_night: "after 10 pm",
};
const CONTEXT_ICONS = { study: BookOpen, workout: Dumbbell, relax: Leaf, travel: Plane };

const STEP_FIELDS = [
  ["age_group", "region_code", "city"],
  ["languages", "genres", "regional_styles", "artists"],
  ["listening_times", "listening_contexts"],
];

const EMPTY = {
  age_group: null, region_code: null, city: "", languages: [], genres: [],
  regional_styles: [], artists: [], listening_times: [], listening_contexts: [],
};

function toggle(list, key) {
  return list.includes(key) ? list.filter((k) => k !== key) : [...list, key];
}

/* A searchable list: one choice (state) or many (languages). */
export function SearchPick({ label, options, value, multiple = false, onChange,
                             placeholder = "Search", render }) {
  const [term, setTerm] = useState("");
  const chosen = multiple ? value : (value ? [value] : []);
  const shown = useMemo(() => {
    const q = term.trim().toLowerCase();
    if (!q) return options;
    return options.filter((o) => `${o.label} ${o.native || ""} ${o.key}`
      .toLowerCase().includes(q));
  }, [options, term]);
  const pick = (key) => {
    if (multiple) onChange(toggle(value, key));
    else onChange(value === key ? null : key);
  };
  return (
    <div className="ob-pick no-swipe">
      <label className="ob-search">
        <Search size={16} aria-hidden="true" />
        <input className="field" value={term} placeholder={placeholder}
               aria-label={`Search ${label}`} onChange={(e) => setTerm(e.target.value)} />
        {term && (
          <button type="button" className="ob-clear" aria-label="Clear search"
                  onClick={() => setTerm("")}><X size={14} /></button>
        )}
      </label>
      <div className="ob-list" role="listbox" aria-label={label}
           aria-multiselectable={multiple || undefined}>
        {shown.map((o) => {
          const on = chosen.includes(o.key);
          return (
            <button type="button" key={o.key} role="option" aria-selected={on}
                    className={`ob-option ${on ? "on" : ""}`} onClick={() => pick(o.key)}>
              <span className="ob-option-text">{render ? render(o) : o.label}</span>
              <span className={`ob-tick ${on ? "on" : ""}`} aria-hidden="true">
                {on && <Check size={13} strokeWidth={3} />}
              </span>
            </button>
          );
        })}
        {!shown.length && <p className="ob-empty">Nothing matches “{term}”</p>}
      </div>
    </div>
  );
}

/* Cards for a small fixed set: age groups, times, activities. */
function Cards({ label, options, value, multiple = false, onChange, icons, hints,
                 columns }) {
  const chosen = multiple ? value : (value ? [value] : []);
  return (
    <div className="ob-cards" role="group" aria-label={label}
         style={columns ? { "--cols": columns } : undefined}>
      {options.map((o) => {
        const on = chosen.includes(o.key);
        const Icon = icons?.[o.key];
        return (
          <button type="button" key={o.key} aria-pressed={on}
                  className={`ob-card ${on ? "on" : ""}`}
                  onClick={() => onChange(multiple ? toggle(value, o.key)
                                                   : (value === o.key ? null : o.key))}>
            {Icon && <Icon size={22} aria-hidden="true" />}
            <strong>{o.label}</strong>
            {hints?.[o.key] && <small>{hints[o.key]}</small>}
            {on && <span className="ob-card-tick" aria-hidden="true"><Check size={12} strokeWidth={3} /></span>}
          </button>
        );
      })}
    </div>
  );
}

function Chips({ label, options, value, onChange }) {
  return (
    <div className="chips ob-chips no-swipe" role="group" aria-label={label}>
      {options.map((o) => {
        const on = value.includes(o.key);
        return (
          <button type="button" key={o.key} aria-pressed={on}
                  className={`chip ${on ? "on" : ""}`}
                  onClick={() => onChange(toggle(value, o.key))}>
            {on && <Check size={13} strokeWidth={3} />} {o.label}
          </button>
        );
      })}
    </div>
  );
}

function ArtistInput({ value, onChange, max = 20 }) {
  const [draft, setDraft] = useState("");
  const add = () => {
    const name = draft.trim().replace(/\s+/g, " ");
    if (!name || value.length >= max) return;
    if (!value.some((v) => v.toLowerCase() === name.toLowerCase())) onChange([...value, name]);
    setDraft("");
  };
  return (
    <div className="ob-artists">
      <div className="ob-artist-row">
        <input className="field" value={draft} maxLength={80}
               placeholder="Type a name, press Enter" aria-label="Favourite artist"
               onChange={(e) => setDraft(e.target.value)}
               onKeyDown={(e) => { if (e.key === "Enter") { e.preventDefault(); add(); } }} />
        <button type="button" className="btn ghost small" onClick={add}
                disabled={!draft.trim() || value.length >= max}>Add</button>
      </div>
      {value.length > 0 && (
        <div className="chips">
          {value.map((name) => (
            <span key={name} className="chip on ob-artist">
              {name}
              <button type="button" aria-label={`Remove ${name}`}
                      onClick={() => onChange(value.filter((v) => v !== name))}>
                <X size={12} />
              </button>
            </span>
          ))}
        </div>
      )}
    </div>
  );
}

export default function Onboarding({ user, mode = "first", startStep = 0,
                                    onDone, onClose, onUserChange }) {
  const editing = mode === "edit";
  const [ref, setRef] = useState(null);
  const [answers, setAnswers] = useState(EMPTY);
  const [name, setName] = useState(user?.display_name || "");
  const [step, setStep] = useState(startStep);
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState(null);
  const [finished, setFinished] = useState(null);

  useEffect(() => {
    let live = true;
    Promise.all([api.reference(), api.preferences()])
      .then(([reference, prefs]) => {
        if (!live) return;
        setRef(reference);
        setAnswers({ ...EMPTY, ...prefs, city: prefs.city || "" });
        if (!editing) {
          setStep(Math.min(prefs.onboarding_step || 0, STEPS.length - 1));
        }
      })
      .catch((error) => live && setProblem(error.message));
    return () => { live = false; };
  }, [editing]);

  const set = (field) => (value) => setAnswers((a) => ({ ...a, [field]: value }));
  const keyed = (rows) => (rows || []).map((r) => ({ ...r, key: r.key ?? r.code }));
  const languages = useMemo(() => keyed(ref?.languages), [ref]);
  const stateOptions = useMemo(() => keyed(ref?.regions?.IN), [ref]);
  const minor = answers.age_group === "under_18";

  const save = async (body) => {
    setBusy(true);
    setProblem(null);
    try {
      return await api.savePreferences(body);
    } catch (error) {
      setProblem(error.message);
      return null;
    } finally {
      setBusy(false);
    }
  };

  const fieldsOf = (index) => {
    const body = {};
    for (const field of STEP_FIELDS[index]) {
      body[field] = field === "city" ? (answers.city.trim() || null) : answers[field];
    }
    return body;
  };

  const saveName = async () => {
    const wanted = name.trim();
    if (!wanted || wanted === user?.display_name) return true;
    try {
      // Saved first: `onUserChange?.(await ...)` would skip the request
      // entirely whenever no onUserChange was passed.
      const updated = await api.updateMe({ display_name: wanted });
      onUserChange?.(updated);
      return true;
    } catch (error) {
      setProblem(error.message);
      return false;
    }
  };

  // Next: save this step's answers, then move on (or finish).
  const next = async () => {
    if (step === 0 && !(await saveName())) return;
    const last = step === STEPS.length - 1;
    const body = { ...fieldsOf(step) };
    if (!editing) body.onboarding_step = Math.min(step + 1, STEPS.length);
    if (last && !editing) body.complete = true;
    const saved = await save(body);
    if (!saved) return;
    if (editing) { onDone?.(saved); return; }
    if (last) setFinished(saved); else setStep(step + 1);
  };

  // Skip this step: nothing from it is saved, but the place is.
  const skipStep = async () => {
    const last = step === STEPS.length - 1;
    const saved = await save({
      onboarding_step: Math.min(step + 1, STEPS.length), ...(last ? { complete: true } : {}),
    });
    if (!saved) return;
    if (last) setFinished(saved); else setStep(step + 1);
  };

  // Skip the rest: finish now with whatever was answered.
  const skipAll = async () => {
    const saved = await save({ complete: true });
    if (saved) onDone?.(saved);
  };

  const content = () => {
    if (!ref) {
      return problem
        ? <div className="ob-body"><p className="notice warn">{problem}</p></div>
        : <div className="ob-body ob-loading" role="status">Loading…</div>;
    }
    if (step === 0) {
      return (
        <div className="ob-body">
          <section className="ob-q">
            <h3>What should we call you?</h3>
            <input className="field" value={name} maxLength={80} aria-label="Your name"
                   onChange={(e) => setName(e.target.value)} />
          </section>
          <section className="ob-q">
            <h3>Your age group</h3>
            <p className="ob-help">Only the group, never your birthday.</p>
            <Cards label="Age group" options={ref.age_groups} value={answers.age_group}
                   onChange={set("age_group")} columns={3} />
            {minor && (
              <p className="ob-note" role="note">
                <ShieldCheck size={16} aria-hidden="true" />
                Because you are under 18, TuneMate won’t record what you listen to.
                Suggestions will use only the answers you give here.
              </p>
            )}
          </section>
          <section className="ob-q">
            <h3><MapPin size={17} aria-hidden="true" /> Where are you from?</h3>
            <p className="ob-help">Your state helps us find music from home. Optional.</p>
            <SearchPick label="State or union territory" options={stateOptions}
                        value={answers.region_code} onChange={set("region_code")}
                        placeholder="Search states" />
            <input className="field ob-city" value={answers.city} maxLength={80}
                   placeholder="City (optional)" aria-label="City"
                   onChange={(e) => set("city")(e.target.value)} />
          </section>
        </div>
      );
    }
    if (step === 1) {
      return (
        <div className="ob-body">
          <section className="ob-q">
            <h3>Languages you listen in</h3>
            <p className="ob-help">Pick as many as you like. The first one counts most.</p>
            <SearchPick label="Languages" options={languages} value={answers.languages}
                        multiple onChange={set("languages")} placeholder="Search languages"
                        render={(o) => (
                          <>{o.label}{o.native && o.native !== o.label
                            ? <span className="ob-native">{o.native}</span> : null}</>
                        )} />
          </section>
          <section className="ob-q">
            <h3>Genres you love</h3>
            <Chips label="Genres" options={ref.genres} value={answers.genres}
                   onChange={set("genres")} />
          </section>
          <section className="ob-q">
            <h3>Regional and traditional music</h3>
            <Chips label="Regional styles" options={ref.regional_styles}
                   value={answers.regional_styles} onChange={set("regional_styles")} />
          </section>
          <section className="ob-q">
            <h3>Favourite artists <span className="ob-optional">optional</span></h3>
            <ArtistInput value={answers.artists} onChange={set("artists")} />
          </section>
        </div>
      );
    }
    return (
      <div className="ob-body">
        <section className="ob-q">
          <h3>When do you usually listen?</h3>
          <Cards label="Times of day" options={ref.listening_times} multiple
                 value={answers.listening_times} onChange={set("listening_times")}
                 icons={TIME_ICONS} hints={TIME_HINTS} columns={2} />
        </section>
        <section className="ob-q">
          <h3>What do you play music for?</h3>
          <Cards label="Activities" options={ref.listening_contexts} multiple
                 value={answers.listening_contexts} onChange={set("listening_contexts")}
                 icons={CONTEXT_ICONS} columns={2} />
        </section>
      </div>
    );
  };

  if (finished) {
    const lang = languages.filter((l) => finished.languages.includes(l.key)).map((l) => l.label);
    const place = stateOptions.find((s) => s.key === finished.region_code)?.label;
    const summary = [lang.length ? `${lang.slice(0, 3).join(", ")} music` : null,
                     place ? `from ${place}` : null].filter(Boolean).join(" ");
    return (
      <Overlay onDismiss={() => onDone?.(finished)}>
        <div className="ob-screen" role="dialog" aria-modal="true" aria-label="All set">
          <div className="ob-panel ob-done pop-in">
            <Logo size={64} live className="ob-done-logo" />
            <h2>You’re all set{name.trim() ? `, ${name.trim().split(" ")[0]}` : ""}</h2>
            <p>{summary ? `${summary}. ` : ""}We’ll keep learning as you listen.</p>
            {finished.personalisation_locked === "minor" && (
              <p className="ob-note"><ShieldCheck size={16} aria-hidden="true" />
                Listening history is off for under-18 accounts.</p>
            )}
            <p className="ob-help">You can change any of this in Profile → Music preferences.</p>
            <button className="btn" autoFocus onClick={() => onDone?.(finished)}>Start listening</button>
          </div>
        </div>
      </Overlay>
    );
  }

  const progress = ((step + 1) / STEPS.length) * 100;
  return (
    <Overlay onDismiss={editing ? onClose
                       : step > 0 && !busy ? () => setStep(step - 1) : null}>
      <div className="ob-screen" role="dialog" aria-modal="true"
           aria-label={editing ? "Music preferences" : "Set up TuneMate"}>
        <div className="ob-panel">
          <header className="ob-head">
            {step > 0 && !editing ? (
              <button className="icon-btn" onClick={() => setStep(step - 1)} disabled={busy}
                      aria-label="Back"><ChevronLeft size={20} /></button>
            ) : <span className="ob-head-gap" />}
            <div className="ob-progress-wrap">
              <span className="ob-step-label">
                {editing ? STEPS[step] : `Step ${step + 1} of ${STEPS.length} · ${STEPS[step]}`}
              </span>
              {!editing && (
                <div className="ob-progress" role="progressbar" aria-label="Setup progress"
                     aria-valuemin={0} aria-valuemax={STEPS.length} aria-valuenow={step + 1}>
                  <span style={{ width: `${progress}%` }} />
                </div>
              )}
            </div>
            {editing ? (
              <button className="icon-btn" onClick={onClose} aria-label="Close"><X size={20} /></button>
            ) : (
              <button className="ob-skip-all" onClick={skipAll} disabled={busy}>Skip for now</button>
            )}
          </header>

          {!editing && step === 0 && ref && (
            <div className="ob-intro">
              <h2>Make TuneMate yours</h2>
              <p>A few quick questions so the music fits your world. Skip anything you like.</p>
            </div>
          )}

          {content()}

          {problem && ref && <p className="notice warn ob-problem" role="alert">{problem}</p>}

          <footer className="ob-foot">
            {!editing && (
              <button className="btn ghost" onClick={skipStep} disabled={busy || !ref}>Skip</button>
            )}
            <button className="btn" onClick={next} disabled={busy || !ref}>
              {busy ? "Saving…" : editing ? "Save" : step === STEPS.length - 1 ? "Finish" : "Next"}
            </button>
          </footer>
        </div>
      </div>
    </Overlay>
  );
}
