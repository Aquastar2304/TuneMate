import { useEffect, useMemo, useState } from "react";
import {
  CalendarClock, Eraser, Globe2, Headphones, History, Languages, MapPin, Music2,
  RotateCcw, ShieldCheck, Sparkles, UserRound,
} from "lucide-react";
import { api } from "../api.js";
import { Confirm } from "../components/Bits.jsx";
import { forgetMixes } from "../mixes.js";
import Onboarding from "./Onboarding.jsx";

/* Profile → Music preferences and Privacy (TuneMate 2.0, phase 1).
 * The answers from onboarding, each editable with the same screens, plus
 * what TuneMate records and the switches to stop or delete it. */

export function formatListening(seconds) {
  const s = Math.max(0, Math.round(seconds || 0));
  if (s < 60) return s ? "under a minute" : "nothing yet";
  const minutes = Math.round(s / 60);
  if (minutes < 60) return `${minutes} min`;
  const hours = Math.floor(minutes / 60);
  const rest = minutes % 60;
  return rest ? `${hours} h ${rest} min` : `${hours} h`;
}

function sinceDate(value) {
  if (!value) return null;
  const date = new Date(value.replace(" ", "T") + "Z");
  return Number.isNaN(date.getTime()) ? null
    : date.toLocaleDateString(undefined, { day: "numeric", month: "short", year: "numeric" });
}

const labelsOf = (rows, keys, field = "key") => {
  const names = new Map((rows || []).map((r) => [r[field], r.label]));
  return (keys || []).map((k) => names.get(k) || k);
};
const list = (items, empty = "Not set") => (items.length ? items.join(", ") : empty);

const CLEARED = {
  age_group: null, country: null, region_code: null, city: null, languages: [],
  genres: [], artists: [], regional_styles: [], listening_times: [], listening_contexts: [],
};

export default function ProfilePreferences({ user, onUserChange, toast, listening }) {
  const [ref, setRef] = useState(null);
  const [prefs, setPrefs] = useState(null);
  const [editStep, setEditStep] = useState(null);
  const [asking, setAsking] = useState(null);            // "history" | "details"
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    let live = true;
    Promise.all([api.reference(), api.preferences()])
      .then(([r, p]) => { if (live) { setRef(r); setPrefs(p); } })
      .catch(() => {});
    return () => { live = false; };
  }, []);

  const rows = useMemo(() => {
    if (!ref || !prefs) return [];
    const state = (ref.regions?.IN || []).find((s) => s.code === prefs.region_code)?.label;
    const where = [prefs.city, state].filter(Boolean).join(", ");
    return [
      { Icon: UserRound, label: "Age group", step: 0,
        value: labelsOf(ref.age_groups, [prefs.age_group].filter(Boolean))[0] || "Not set" },
      { Icon: MapPin, label: "Location", step: 0, value: where || "Not set" },
      { Icon: Languages, label: "Languages", step: 1,
        value: list(labelsOf(ref.languages, prefs.languages, "code")) },
      { Icon: Music2, label: "Genres", step: 1, value: list(labelsOf(ref.genres, prefs.genres)) },
      { Icon: Globe2, label: "Regional music", step: 1,
        value: list(labelsOf(ref.regional_styles, prefs.regional_styles)) },
      { Icon: Sparkles, label: "Favourite artists", step: 1, value: list(prefs.artists) },
      { Icon: CalendarClock, label: "When you listen", step: 2,
        value: list([...labelsOf(ref.listening_times, prefs.listening_times),
                     ...labelsOf(ref.listening_contexts, prefs.listening_contexts)]) },
    ];
  }, [ref, prefs]);

  const apply = (saved) => {
    setPrefs(saved);
    if (saved.personalisation_effective) listening?.resume(); else listening?.pause();
  };

  const patch = async (body, message) => {
    setBusy(true);
    try {
      apply(await api.savePreferences(body));
      if (message) toast(message, "ok");
    } catch (error) {
      toast(error.message, "warn");
    } finally {
      setBusy(false);
    }
  };

  const clearHistory = async () => {
    setAsking(null);
    setBusy(true);
    try {
      await api.clearListening();
      forgetMixes();
      setPrefs(await api.preferences());
      toast("Listening history cleared", "ok");
    } catch (error) {
      toast(error.message, "warn");
    } finally {
      setBusy(false);
    }
  };

  const resetRecommendations = async () => {
    setAsking(null);
    setBusy(true);
    try {
      await api.resetRecommendations();
      forgetMixes();
      toast("Recommendations reset", "ok");
    } catch (error) {
      toast(error.message, "warn");
    } finally {
      setBusy(false);
    }
  };

  if (!prefs) return null;
  const locked = prefs.personalisation_locked === "minor";
  const on = prefs.personalisation_effective;

  return (
    <>
      {editStep !== null && (
        <Onboarding user={user} mode="edit" startStep={editStep} onUserChange={onUserChange}
                    onClose={() => setEditStep(null)}
                    onDone={(saved) => { apply(saved); setEditStep(null); toast("Preferences saved", "ok"); }} />
      )}
      {asking === "history" && (
        <Confirm title="Clear listening history?"
                 body="This deletes every play TuneMate has recorded for you, your recently played list and your track feedback. Likes, playlists, hobbies and preferences stay. This cannot be undone."
                 confirmLabel="Clear history" onConfirm={clearHistory}
                 onCancel={() => setAsking(null)} />
      )}
      {asking === "reset" && (
        <Confirm title="Reset recommendations?"
                 body={'Your mixes and daily playlists will be made again from scratch, and every "Not for me" and "More like this" is forgotten. Your preferences, likes and listening history stay.'}
                 confirmLabel="Reset" danger={false} onConfirm={resetRecommendations}
                 onCancel={() => setAsking(null)} />
      )}
      {asking === "details" && (
        <Confirm title="Remove your profile details?"
                 body="Your age group, location, languages, genres, artists and listening habits will be removed. Your account, playlists and likes stay."
                 confirmLabel="Remove details"
                 onConfirm={() => { setAsking(null); patch(CLEARED, "Profile details removed"); }}
                 onCancel={() => setAsking(null)} />
      )}

      <h2 style={{ margin: "30px 0 12px" }}>Music preferences</h2>
      <div className="settings">
        {rows.map(({ Icon, label, value, step }) => (
          <div className="setting" key={label}>
            <span className="set-ico"><Icon size={18} /></span>
            <span className="set-text">
              <strong>{label}</strong>
              <small>{value}</small>
            </span>
            <button className="btn ghost small" onClick={() => setEditStep(step)}
                    aria-label={`Edit ${label.toLowerCase()}`}>Edit</button>
          </div>
        ))}
        <div className="setting">
          <span className="set-ico"><Headphones size={18} /></span>
          <span className="set-text">
            <strong>Listening time</strong>
            <small>
              {formatListening(prefs.listening.seconds)}
              {prefs.listening.plays
                ? ` · ${prefs.listening.plays} ${prefs.listening.plays === 1 ? "play" : "plays"}` : ""}
              {sinceDate(prefs.listening.since) ? ` since ${sinceDate(prefs.listening.since)}` : ""}
            </small>
          </span>
        </div>
      </div>

      <h2 style={{ margin: "30px 0 12px" }}>Privacy</h2>
      <div className="settings">
        <div className="setting">
          <span className="set-ico"><ShieldCheck size={18} /></span>
          <span className="set-text">
            <strong>Personalisation</strong>
            <small>
              {locked
                ? "Off for under-18 accounts. Nothing you play is recorded and mixes aren't made for you."
                : on
                  ? "On. TuneMate learns from what you play, finish and skip."
                  : "Off. Nothing you play is recorded and mixes aren't made for you."}
            </small>
          </span>
          <button role="switch" aria-checked={on} aria-label="Personalisation"
                  className={`tm-switch ${on ? "on" : ""}`} disabled={busy || locked}
                  onClick={() => patch({ personalisation_on: !on },
                                       on ? "Personalisation off" : "Personalisation on")}>
            <span />
          </button>
        </div>
        <div className="setting">
          <span className="set-ico"><History size={18} /></span>
          <span className="set-text">
            <strong>Listening history</strong>
            <small>Delete what TuneMate has recorded about your listening.</small>
          </span>
          <button className="btn ghost small" disabled={busy} onClick={() => setAsking("history")}>
            Clear
          </button>
        </div>
        <div className="setting">
          <span className="set-ico"><RotateCcw size={18} /></span>
          <span className="set-text">
            <strong>Recommendations</strong>
            <small>Start your mixes again and forget "Not for me" choices.</small>
          </span>
          <button className="btn ghost small" disabled={busy} onClick={() => setAsking("reset")}>
            Reset
          </button>
        </div>
        <div className="setting">
          <span className="set-ico"><Eraser size={18} /></span>
          <span className="set-text">
            <strong>Profile details</strong>
            <small>Remove your age group, location and music answers.</small>
          </span>
          <button className="btn ghost small" disabled={busy} onClick={() => setAsking("details")}>
            Remove
          </button>
        </div>
      </div>
    </>
  );
}
