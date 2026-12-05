import { useCallback, useEffect, useRef, useState } from "react";
import {
  AudioLines, Check, ChevronRight, CircleAlert, Mic, MicOff, Pause, Play, RotateCcw, Square,
  Timer, Trash2, Upload,
} from "lucide-react";
import { api, formatDuration } from "../api.js";
import { Confirm } from "../components/Bits.jsx";
import { useDismiss } from "../navigation.js";
import { usePlayer } from "../player/PlayerProvider.jsx";
import { MicError, createRecorder, micSupported, openMic } from "../record/recorder.js";
import { ProcessError, processRecording } from "../record/process.js";
import { defaultTitle, drafts } from "../record/library.js";
import "../record/record.css";

/* Record: capture a song playing nearby, clean it, compare, save.
 *
 *   idle → (permission) → countdown? → recording ⇄ paused → processing
 *        → review (original vs cleaned) → saving → saved
 *
 * Nothing is uploaded until Save. Until then the recording is kept on this
 * device only (record/library.js drafts), so leaving the app or a failed
 * upload never loses it.
 */

const FALLBACK_LIMITS = { max_minutes: 10, max_file_bytes: 16 * 1024 * 1024,
                          quota_bytes: 100 * 1024 * 1024, used_bytes: 0 };
const COUNTDOWN_KEY = "tunemate.record.countdown";
const STEPS = ["Reducing background noise", "Balancing the tone", "Trimming silence",
               "Evening out the loudness", "Finishing"];

const MIC_HELP = {
  denied: {
    title: "Microphone access is off",
    body: "TuneMate needs the microphone to record. Allow it for TuneMate in your browser's site settings, "
      + "or on Android in Settings › Apps › TuneMate › Permissions, then try again.",
  },
  "no-mic": { title: "No microphone found", body: "Connect a microphone, or try on your phone." },
  busy: { title: "The microphone is busy", body: "Another app or a call is using it. Finish that, then try again." },
  unsupported: { title: "Recording isn't available here",
                 body: "This browser can't record audio. Try the TuneMate app or an up-to-date Chrome, Edge, Firefox or Safari." },
  failed: { title: "The microphone didn't start", body: "Try again in a moment." },
};

const clock = (ms) => {
  const s = Math.max(0, Math.floor(ms / 1000));
  return `${String(Math.floor(s / 60)).padStart(2, "0")}:${String(s % 60).padStart(2, "0")}`;
};
const mb = (bytes) => `${(bytes / (1024 * 1024)).toFixed(bytes < 10 * 1024 * 1024 ? 1 : 0)} MB`;

function BackGuard({ onBack }) {
  // While recording, Back stops (and keeps) the recording rather than
  // leaving the screen with the microphone on.
  useDismiss(onBack);
  return null;
}

/* ------------------------------------------------------------ live wave */
function LiveWave({ levels, active }) {
  const canvas = useRef(null);
  useEffect(() => {
    let raf = 0;
    const draw = () => {
      const el = canvas.current;
      let ctx = null;
      try { ctx = el?.getContext?.("2d"); } catch { ctx = null; }
      if (ctx) {
        const ratio = window.devicePixelRatio || 1;
        const w = el.clientWidth; const h = el.clientHeight;
        if (el.width !== Math.round(w * ratio)) { el.width = Math.round(w * ratio); el.height = Math.round(h * ratio); }
        ctx.setTransform(ratio, 0, 0, ratio, 0, 0);
        ctx.clearRect(0, 0, w, h);
        const bar = 3; const gap = 3;
        const count = Math.floor(w / (bar + gap));
        const values = levels.current.slice(-count);
        const grad = ctx.createLinearGradient(0, 0, w, 0);
        grad.addColorStop(0, "rgba(167,139,250,0.25)");
        grad.addColorStop(1, active ? "#f472b6" : "#a78bfa");
        ctx.fillStyle = grad;
        for (let i = 0; i < count; i += 1) {
          const v = values[i - (count - values.length)] ?? 0;
          const bh = Math.max(2, v * (h - 4));
          const x = i * (bar + gap);
          ctx.beginPath();
          if (ctx.roundRect) ctx.roundRect(x, (h - bh) / 2, bar, bh, 1.5); else ctx.rect(x, (h - bh) / 2, bar, bh);
          ctx.fill();
        }
      }
      raf = requestAnimationFrame(draw);
    };
    raf = requestAnimationFrame(draw);
    return () => cancelAnimationFrame(raf);
  }, [levels, active]);
  return <canvas ref={canvas} className="rec-live" aria-hidden="true" />;
}

/* --------------------------------------------------------- still waveform */
/** Fewer, wider bars on a narrow screen: each shows the loudest of its group. */
function fit(values, count) {
  if (values.length <= count) return values;
  return Array.from({ length: count }, (_, i) => {
    const from = Math.floor((i * values.length) / count);
    const to = Math.max(from + 1, Math.floor(((i + 1) * values.length) / count));
    return Math.max(...values.slice(from, to));
  });
}

export function Wave({ peaks, progress = 0, onSeek, label }) {
  const box = useRef(null);
  const [count, setCount] = useState(48);
  useEffect(() => {
    const el = box.current;
    if (!el || typeof ResizeObserver === "undefined") return undefined;
    const watch = new ResizeObserver(() => setCount(Math.max(24, Math.min(160, Math.floor(el.clientWidth / 5)))));
    watch.observe(el);
    return () => watch.disconnect();
  }, []);
  const bars = fit(peaks?.length ? peaks : new Array(80).fill(0.1), count);
  const seekFrom = (e) => {
    const box = e.currentTarget.getBoundingClientRect();
    if (!box.width) return;
    onSeek?.(Math.min(1, Math.max(0, (e.clientX - box.left) / box.width)));
  };
  return (
    <div ref={box} className="rec-wave" role="slider" aria-label={label} tabIndex={0}
         aria-valuemin={0} aria-valuemax={100} aria-valuenow={Math.round(progress * 100)}
         onClick={seekFrom}
         onKeyDown={(e) => {
           if (e.key === "ArrowRight") onSeek?.(Math.min(1, progress + 0.05));
           if (e.key === "ArrowLeft") onSeek?.(Math.max(0, progress - 0.05));
         }}>
      {bars.map((v, i) => (
        <span key={i} className={i / bars.length < progress ? "on" : ""}
              style={{ height: `${Math.max(6, v * 100)}%` }} />
      ))}
    </div>
  );
}

/* ------------------------------------------------- original vs cleaned */
function Compare({ draft, version, onVersion }) {
  const audio = useRef(null);
  const [urls, setUrls] = useState({});
  const [playing, setPlaying] = useState(false);
  const [time, setTime] = useState(0);
  const [length, setLength] = useState(0);
  const resume = useRef(null);
  const player = usePlayer();

  useEffect(() => {
    const made = {};
    for (const v of ["original", "cleaned"]) if (draft[v]) made[v] = URL.createObjectURL(draft[v].blob);
    setUrls(made);
    return () => Object.values(made).forEach((u) => URL.revokeObjectURL(u));
  }, [draft]);

  const trim = draft.report?.trimmed_start_s || 0;
  const durations = { original: draft.durationMs / 1000,
                      cleaned: (draft.cleanedDurationMs || draft.durationMs) / 1000 };
  const total = length && Number.isFinite(length) ? length : durations[version];

  const switchTo = (next) => {
    if (next === version || !draft[next]) return;
    const el = audio.current;
    const t = el ? el.currentTime : 0;
    // The cleaned copy starts where the music starts: keep the same moment.
    resume.current = { time: Math.max(0, next === "cleaned" ? t - trim : t + trim), play: Boolean(el && !el.paused) };
    setTime(resume.current.time);
    setLength(0);
    onVersion(next);
  };

  const toggle = () => {
    const el = audio.current;
    if (!el) return;
    if (el.paused) {
      if (player.playing) player.toggle();          // one thing playing at a time
      el.play().catch(() => {});
    } else el.pause();
  };

  return (
    <div className="rec-compare">
      <div className="rec-ab" role="radiogroup" aria-label="Version to hear">
        {["cleaned", "original"].map((v) => (
          <button key={v} role="radio" aria-checked={version === v} disabled={!draft[v]}
                  className={version === v ? "on" : ""} onClick={() => switchTo(v)}>
            {v === "cleaned" ? "Cleaned" : "Original"}
          </button>
        ))}
      </div>
      <audio ref={audio} src={urls[version]} preload="auto"
             onLoadedMetadata={(e) => {
               setLength(e.target.duration);
               if (resume.current) {
                 try { e.target.currentTime = resume.current.time; } catch { /* not seekable yet */ }
                 if (resume.current.play) e.target.play().catch(() => {});
                 resume.current = null;
               }
             }}
             onTimeUpdate={(e) => setTime(e.target.currentTime)}
             onPlay={() => setPlaying(true)} onPause={() => setPlaying(false)}
             onEnded={() => setPlaying(false)} />
      <div className="rec-player">
        <button className="rec-play" onClick={toggle} aria-label={playing ? "Pause" : `Play the ${version} version`}>
          {playing ? <Pause size={22} fill="currentColor" /> : <Play size={22} fill="currentColor" className="nudge" />}
        </button>
        <div className="rec-player-main">
          <Wave peaks={draft.peaks?.[version]} progress={total ? Math.min(1, time / total) : 0}
                label={`Position in the ${version} version`}
                onSeek={(f) => { if (audio.current && total) audio.current.currentTime = f * total; }} />
          <div className="rec-times"><span>{clock(time * 1000)}</span><span>{clock(total * 1000)}</span></div>
        </div>
      </div>
    </div>
  );
}

export function Summary({ report }) {
  if (!report) return null;
  const chips = [];
  if (report.noise_reduced_db > 0.5) chips.push(`Background noise −${report.noise_reduced_db} dB`);
  chips.push("Rumble below 50 Hz filtered");
  for (const m of report.eq || []) {
    const name = m.freq <= 400 ? "Low-mid" : m.freq <= 5000 ? "Presence" : "Air";
    chips.push(`${name} ${m.gain_db > 0 ? "+" : "−"}${Math.abs(m.gain_db)} dB`);
  }
  if (report.compression_db > 0.2) chips.push(`Gentle compression ${report.compression_db} dB`);
  if (report.loudness_after_lufs != null) chips.push(`Loudness ${report.loudness_after_lufs} LUFS`);
  const trimmed = (report.trimmed_start_s || 0) + (report.trimmed_end_s || 0);
  if (trimmed >= 0.3) chips.push(`${trimmed.toFixed(1)} s of silence trimmed`);
  return (
    <div className="rec-summary">
      <ul className="rec-chips" aria-label="What cleaning did">
        {chips.map((c) => <li key={c}>{c}</li>)}
      </ul>
      {report.clipped && (
        <p className="rec-warn"><CircleAlert size={15} aria-hidden="true" />
          Parts were louder than the microphone could take. Cleaning can't undo that distortion.</p>
      )}
      <p className="rec-fine">
        Cleaning lowers steady background sound like hiss, hum, fans and traffic, and evens out the tone and loudness.
        It can't separate the song from people talking or other changing sounds nearby.
      </p>
    </div>
  );
}

/* ================================================================ screen */
export default function Record({ user, onGo, toast = () => {} }) {
  const owner = user?.id ?? null;
  const player = usePlayer();
  const [phase, setPhase] = useState("loading");
  const [problem, setProblem] = useState(null);       // {code, title, body, retry}
  const [notice, setNotice] = useState(null);
  const [elapsed, setElapsed] = useState(0);
  const [count, setCount] = useState(0);
  const [progress, setProgress] = useState({ stage: "Preparing", progress: 0 });
  const [draft, setDraft] = useState(null);
  const [version, setVersion] = useState("cleaned");
  const [title, setTitle] = useState("");
  const [saving, setSaving] = useState(null);         // {progress}
  const [saveError, setSaveError] = useState(null);
  const [saved, setSaved] = useState(null);
  const [confirm, setConfirm] = useState(null);       // "discard" | "delete" | "rerecord"
  const [limits, setLimits] = useState(FALLBACK_LIMITS);
  const [savedCount, setSavedCount] = useState(null);
  const [countdownOn, setCountdownOn] = useState(() => {
    try { return localStorage.getItem(COUNTDOWN_KEY) === "1"; } catch { return false; }
  });

  const rec = useRef(null);
  const stream = useRef(null);
  const levels = useRef([]);
  const alive = useRef(true);
  const phaseRef = useRef(phase);
  phaseRef.current = phase;
  const recordedAt = useRef(null);
  const limitsRef = useRef(limits);
  limitsRef.current = limits;

  const refreshLimits = useCallback(() => api.recordings()
    .then((body) => {
      if (alive.current) {
        setLimits({ ...FALLBACK_LIMITS, ...body });
        setSavedCount(body.items.length);
      }
      return body;
    })
    .catch(() => null), []);

  /* ------------------------------------------------------ processing */
  const process = useCallback(async (raw) => {
    setPhase("processing");
    setProgress({ stage: "Preparing", progress: 0 });
    try {
      const result = await processRecording(raw.raw.blob, {
        maxBytes: limitsRef.current.max_file_bytes,
        onProgress: (p) => { if (alive.current) setProgress(p); },
      });
      const ready = {
        owner: raw.owner, id: raw.id, recordedAt: raw.recordedAt,
        title: raw.title || defaultTitle(new Date(raw.recordedAt)),
        original: result.original, cleaned: result.cleaned, report: result.report,
        peaks: result.peaks, durationMs: result.durationMs, cleanedDurationMs: result.cleanedDurationMs,
        preferred: result.cleaned ? "cleaned" : "original",
      };
      await drafts.put(ready);
      if (!alive.current) return;
      setDraft(ready);
      setTitle(ready.title);
      setVersion(ready.preferred);
      setPhase("review");
    } catch (error) {
      if (!alive.current) return;
      if (error.code === "silent") {
        await drafts.clear();
        setProblem({ code: "silent", title: "We couldn't hear anything",
                     body: "The recording was silent. Hold the phone closer to the music and try again." });
      } else {
        setProblem({ code: error instanceof ProcessError ? error.code : "process", title: "Cleaning didn't work",
                     body: error.message || "Something went wrong while cleaning the recording.", retry: true });
      }
      setPhase("error");
    }
  }, []);

  /* ------------------------------------------------------------ start */
  useEffect(() => {
    alive.current = true;
    refreshLimits();
    drafts.get(owner).then((found) => {
      if (!alive.current) return;
      if (found?.original) {
        setDraft(found); setTitle(found.title); setVersion(found.preferred || "cleaned");
        setNotice("Your last recording wasn't saved yet. Here it is.");
        setPhase("review");
      } else if (found?.raw) {
        setNotice("Finishing the recording you made earlier.");
        process(found);
      } else setPhase("idle");
    });
    return () => {
      alive.current = false;
      // Leaving mid-recording: stop, and keep what was recorded for later.
      const live = rec.current;
      rec.current = null;
      if (live && (live.state === "recording" || live.state === "paused")) {
        const id = recordedAt.current;
        live.stop().then((r) => {
          if (r.blob.size > 0 && r.durationMs >= 1000) {
            drafts.put({ owner, id, recordedAt: id, raw: { blob: r.blob, mime: r.mime }, durationMs: r.durationMs });
          }
        });
      } else live?.discard?.();
      stream.current?.getTracks().forEach((t) => t.stop());
    };
  }, []);   // eslint-disable-line react-hooks/exhaustive-deps

  // The live timer, and the page title while the microphone is on.
  useEffect(() => {
    if (phase !== "recording" && phase !== "paused") return undefined;
    const before = document.title;
    document.title = phase === "recording" ? "● Recording · TuneMate" : "Paused · TuneMate";
    const every = setInterval(() => setElapsed(rec.current?.elapsed() || 0), 200);
    return () => { clearInterval(every); document.title = before; };
  }, [phase]);

  const finish = useCallback(async (why = null) => {
    const live = rec.current;
    if (!live) return;
    rec.current = null;
    setNotice(why);
    setPhase("processing");
    setProgress({ stage: "Preparing", progress: 0 });
    const result = await live.stop();
    if (result.blob.size === 0 || result.durationMs < 1000) {
      if (!alive.current) return;
      setProblem({ code: "short", title: "That was too short", body: "Record at least a second of music." });
      setPhase("error");
      return;
    }
    const raw = { owner, id: recordedAt.current, recordedAt: recordedAt.current,
                  raw: { blob: result.blob, mime: result.mime }, durationMs: result.durationMs };
    await drafts.put(raw);
    if (alive.current) process(raw);
  }, [owner, process]);

  const begin = (mic) => {
    levels.current = [];
    recordedAt.current = new Date().toISOString();
    const minutes = limitsRef.current.max_minutes;
    rec.current = createRecorder(mic, {
      maxMs: minutes * 60 * 1000,
      onLevel: (v) => {
        levels.current.push(v);
        if (levels.current.length > 600) levels.current.splice(0, 200);
      },
      onLimit: () => finish(`Recordings can be up to ${minutes} minutes, so it stopped there.`),
      onInterrupt: (reason) => {
        if (reason === "hidden" || reason === "muted") {
          rec.current?.pause();
          setPhase("paused");
          setNotice(reason === "hidden"
            ? "Paused because TuneMate went to the background. Resume when you're ready."
            : "Paused because a call or another app took the microphone.");
        } else {
          finish("The microphone stopped, so the recording ended. What was recorded is kept.");
        }
      },
    });
    rec.current.start();
    setElapsed(0);
    setPhase("recording");
  };

  const start = async () => {
    setProblem(null); setNotice(null); setSaved(null); setSaveError(null);
    if (!micSupported()) { setProblem({ code: "unsupported", ...MIC_HELP.unsupported }); setPhase("error"); return; }
    if (player.playing) player.toggle();         // don't record TuneMate itself
    setPhase("starting");
    let mic;
    try {
      mic = await openMic();
    } catch (error) {
      const code = error instanceof MicError ? error.code : "failed";
      setProblem({ code, ...(MIC_HELP[code] || MIC_HELP.failed) });
      setPhase("error");
      return;
    }
    if (!alive.current) { mic.getTracks().forEach((t) => t.stop()); return; }
    stream.current = mic;
    if (!countdownOn) { begin(mic); return; }
    setPhase("countdown");
    phaseRef.current = "countdown";
    for (let n = 3; n > 0; n -= 1) {
      setCount(n);
      await new Promise((r) => setTimeout(r, 1000));
      if (!alive.current || phaseRef.current !== "countdown") { mic.getTracks().forEach((t) => t.stop()); return; }
    }
    begin(mic);
  };

  const cancelCountdown = () => {
    stream.current?.getTracks().forEach((t) => t.stop());
    setPhase("idle");
  };

  const pauseOrResume = () => {
    if (!rec.current) return;
    if (rec.current.state === "recording") { rec.current.pause(); setPhase("paused"); }
    else { setNotice(null); rec.current.resume(); setPhase("recording"); }
  };

  const discardRecording = async () => {
    setConfirm(null);
    rec.current?.discard();
    rec.current = null;
    await drafts.clear();
    setDraft(null); setNotice(null); setSaveError(null);
    setPhase("idle");
  };

  /* ------------------------------------------------------------- save */
  const save = async () => {
    if (!draft) return;
    const name = title.trim() || draft.title;
    setSaveError(null);
    setPhase("saving");
    setSaving({ progress: 0 });
    const usage = (await refreshLimits()) || limitsRef.current;
    const room = (usage.quota_bytes ?? limitsRef.current.quota_bytes) - (usage.used_bytes ?? 0);
    let versions = ["original", "cleaned"].filter((v) => draft[v]);
    let note = null;
    const size = (list) => list.reduce((a, v) => a + draft[v].blob.size, 0);
    const preferred = draft[version] ? version : draft.preferred;
    if (size(versions) > room) {
      if (draft[preferred].blob.size <= room) {
        versions = [preferred];
        note = `Only the ${preferred} version fit in your storage, so the other wasn't saved.`;
      } else {
        setSaveError("Your recordings storage is full. Delete a recording in Recorded Songs to make room.");
        setPhase("review");
        return;
      }
    }
    let created = null;
    try {
      created = await api.createRecording({
        title: name,
        duration_ms: preferred === "cleaned" ? draft.cleanedDurationMs : draft.durationMs,
        recorded_at: draft.recordedAt,
        preferred,
        processing: { ...draft.report, original_duration_ms: draft.durationMs },
        peaks: draft.peaks?.[preferred] || [],
      });
      const total = size(versions);
      let done = 0;
      let last = created;
      for (const v of versions) {
        const bytes = draft[v].blob.size;
        last = await api.uploadRecording(created.id, v, draft[v].blob, (p) => {
          if (alive.current) setSaving({ progress: (done + p * bytes) / total });
        });
        done += bytes;
      }
      await drafts.clear();
      if (!alive.current) return;
      setSaved({ ...last, note });
      setDraft(null);
      setPhase("saved");
      toast("Saved to Recorded Songs", "ok");
      refreshLimits();
    } catch (error) {
      // No half-saved recording left behind.
      if (created) Promise.resolve().then(() => api.deleteRecording(created.id)).catch(() => {});
      if (!alive.current) return;
      setSaveError(`${error.message || "Saving failed."} Your recording is still here, so you can try again.`);
      setPhase("review");
    }
  };

  const recording = phase === "recording" || phase === "paused";
  const maxMs = limits.max_minutes * 60 * 1000;

  /* ------------------------------------------------------------ views */
  return (
    <div className={`rec ${recording ? "is-live" : ""} ${phase === "recording" ? "is-recording" : ""}`}>
      {(recording || phase === "countdown" || phase === "starting") && (
        <BackGuard onBack={() => (recording ? finish() : cancelCountdown())} />
      )}

      <div className="page-head rec-head">
        <p className="eyebrow">Record</p>
        <h1>{phase === "review" || phase === "saving" ? "Your recording" : "Record a song"}</h1>
        {(phase === "idle" || phase === "error") && (
          <p className="rec-sub">Capture music playing around you. TuneMate cleans it up, and you choose what to keep.</p>
        )}
      </div>

      {notice && phase !== "idle" && <div className="notice rec-notice" role="status">{notice}</div>}

      {phase === "loading" && <div className="rec-stage" aria-busy="true"><div className="spinner" /></div>}

      {(phase === "idle" || phase === "starting" || phase === "error") && (
        <div className="rec-stage">
          {phase === "error" && problem && (
            <div className="rec-problem" role="alert">
              {problem.code === "denied" ? <MicOff size={22} aria-hidden="true" /> : <CircleAlert size={22} aria-hidden="true" />}
              <div>
                <strong>{problem.title}</strong>
                <p>{problem.body}</p>
              </div>
            </div>
          )}
          <button className="rec-orb" onClick={start} disabled={phase === "starting"}
                  aria-label={phase === "starting" ? "Waiting for the microphone" : "Start recording"}>
            <span className="rec-orb-ring" aria-hidden="true" />
            <span className="rec-orb-core"><Mic size={44} strokeWidth={2.2} /></span>
          </button>
          <p className="rec-hint">{phase === "starting" ? "Waiting for the microphone…" : "Tap to record"}</p>
          {problem?.retry && (
            <button className="btn ghost small" onClick={async () => {
              const again = await drafts.get(owner);
              if (again?.raw) process(again); else setPhase("idle");
            }}><RotateCcw size={15} /> Try cleaning again</button>
          )}
          <button className={`rec-toggle ${countdownOn ? "on" : ""}`} role="switch" aria-checked={countdownOn}
                  onClick={() => {
                    const next = !countdownOn;
                    setCountdownOn(next);
                    try { localStorage.setItem(COUNTDOWN_KEY, next ? "1" : "0"); } catch { /* fine */ }
                  }}>
            <Timer size={15} aria-hidden="true" /> 3-second countdown
          </button>
          <button className="rec-link" onClick={() => onGo("recordings")}>
            <AudioLines size={16} aria-hidden="true" />
            <span>Recorded Songs{savedCount ? ` · ${savedCount}` : ""}</span>
            <ChevronRight size={16} aria-hidden="true" />
          </button>
          <p className="rec-fine rec-legal">
            Recordings stay on this device until you save them, and saved ones are private to your account.
            Music you record may be protected by copyright, so keep recordings for personal listening.
          </p>
        </div>
      )}

      {phase === "countdown" && (
        <div className="rec-stage">
          <div className="rec-count" aria-live="assertive" key={count}>{count}</div>
          <p className="rec-hint">Get ready…</p>
          <button className="btn ghost small" onClick={cancelCountdown}>Cancel</button>
        </div>
      )}

      {recording && (
        <div className="rec-stage rec-live-stage">
          <div className="rec-readout">
            <div className={`rec-status ${phase}`} role="status" aria-live="polite">
              <span className="dot" aria-hidden="true" />
              {phase === "recording" ? "Recording" : "Paused"}
            </div>
            <div className="rec-timer" aria-label={`Recorded ${clock(elapsed)}`}>{clock(elapsed)}</div>
            <p className="rec-limit">up to {clock(maxMs)}</p>
            <LiveWave levels={levels} active={phase === "recording"} />
          </div>
          <div className="rec-deck">
          <div className="rec-controls">
            <button className="rec-side" onClick={() => setConfirm("discard")} aria-label="Discard recording">
              <Trash2 size={22} />
            </button>
            <button className="rec-stop" onClick={() => finish()} aria-label="Stop recording">
              <span className="rec-orb-ring" aria-hidden="true" />
              <Square size={28} fill="currentColor" />
            </button>
            <button className="rec-side" onClick={pauseOrResume}
                    aria-label={phase === "recording" ? "Pause recording" : "Resume recording"}>
              {phase === "recording" ? <Pause size={22} fill="currentColor" /> : <Mic size={22} />}
            </button>
          </div>
          <p className="rec-hint">{phase === "recording" ? "Stop when the song ends" : "Paused: nothing is being recorded"}</p>
          </div>
        </div>
      )}

      {phase === "processing" && (
        <div className="rec-stage">
          <div className="rec-progress" role="progressbar" aria-label="Cleaning the recording"
               aria-valuemin={0} aria-valuemax={100} aria-valuenow={Math.round(progress.progress * 100)}>
            <svg viewBox="0 0 120 120" aria-hidden="true">
              <circle cx="60" cy="60" r="52" className="track" />
              <circle cx="60" cy="60" r="52" className="fill"
                      strokeDasharray={2 * Math.PI * 52}
                      strokeDashoffset={2 * Math.PI * 52 * (1 - progress.progress)} />
            </svg>
            <span>{Math.round(progress.progress * 100)}%</span>
          </div>
          <p className="rec-hint">{progress.stage}…</p>
          <ol className="rec-steps">
            {STEPS.map((s, i) => {
              const at = STEPS.indexOf(progress.stage);
              const state = progress.stage === "Ready" || (at >= 0 && i < at) ? "done" : i === at ? "now" : "";
              return <li key={s} className={state}>{state === "done" ? <Check size={14} /> : <span className="pip" />}{s}</li>;
            })}
          </ol>
        </div>
      )}

      {(phase === "review" || phase === "saving") && draft && (
        <div className="rec-review">
          <label className="rec-title-field">
            <span>Title</span>
            <input className="field" value={title} maxLength={120} onChange={(e) => setTitle(e.target.value)}
                   disabled={phase === "saving"} aria-label="Recording title" />
          </label>
          <p className="rec-meta">
            {new Date(draft.recordedAt).toLocaleString(undefined, { dateStyle: "medium", timeStyle: "short" })}
            {" · "}{formatDuration(draft.durationMs)}
            {draft.cleaned && draft.cleanedDurationMs !== draft.durationMs
              && ` (cleaned ${formatDuration(draft.cleanedDurationMs)})`}
          </p>
          <Compare draft={draft} version={version} onVersion={setVersion} />
          {!draft.cleaned && (
            <p className="rec-fine">The cleaned version was too large to keep, so only the original can be saved.</p>
          )}
          <Summary report={draft.report} />

          {saveError && <div className="notice warn" role="alert">{saveError}</div>}
          {phase === "saving" && saving && (
            <div className="rec-upload" role="progressbar" aria-label="Saving"
                 aria-valuemin={0} aria-valuemax={100} aria-valuenow={Math.round(saving.progress * 100)}>
              <div className="bar"><span style={{ width: `${Math.round(saving.progress * 100)}%` }} /></div>
              <small>Saving to your account… {Math.round(saving.progress * 100)}%</small>
            </div>
          )}

          <div className="rec-actions">
            <button className="btn" onClick={save} disabled={phase === "saving"}>
              <Upload size={16} /> {phase === "saving" ? "Saving…" : "Save"}
            </button>
            <button className="btn ghost" onClick={() => setConfirm("rerecord")} disabled={phase === "saving"}>
              <RotateCcw size={16} /> Re-record
            </button>
            <button className="btn ghost rec-danger" onClick={() => setConfirm("delete")} disabled={phase === "saving"}>
              <Trash2 size={16} /> Delete
            </button>
          </div>
          <p className="rec-fine">
            Saving uploads {draft.cleaned ? "both versions" : "this recording"}
            {" "}({mb((draft.original?.blob.size || 0) + (draft.cleaned?.blob.size || 0))}) to your TuneMate
            account, where only you can play it. The {version} version plays by default.
          </p>
        </div>
      )}

      {phase === "saved" && saved && (
        <div className="rec-stage">
          <div className="rec-done" aria-hidden="true"><Check size={44} strokeWidth={2.6} /></div>
          <h2 className="rec-saved-title">{saved.title}</h2>
          <p className="rec-hint">Saved to Recorded Songs</p>
          {saved.note && <p className="rec-fine">{saved.note}</p>}
          <div className="rec-actions center">
            <button className="btn" onClick={() => onGo("recordings")}><AudioLines size={16} /> Open Recorded Songs</button>
            <button className="btn ghost" onClick={() => { setSaved(null); setNotice(null); setPhase("idle"); }}>
              <Mic size={16} /> Record another
            </button>
          </div>
        </div>
      )}

      {confirm === "discard" && (
        <Confirm title="Discard this recording?" body="What you've recorded so far will be thrown away."
                 confirmLabel="Discard" onConfirm={discardRecording} onCancel={() => setConfirm(null)} />
      )}
      {confirm === "delete" && (
        <Confirm title="Delete this recording?" body="It hasn't been saved, so it can't be brought back."
                 confirmLabel="Delete" onConfirm={discardRecording} onCancel={() => setConfirm(null)} />
      )}
      {confirm === "rerecord" && (
        <Confirm title="Record again?" body="This recording hasn't been saved and will be thrown away."
                 confirmLabel="Record again" danger={false}
                 onConfirm={async () => { await discardRecording(); start(); }}
                 onCancel={() => setConfirm(null)} />
      )}
    </div>
  );
}
