import { useEntryState } from "../navigation.js";
import { useEffect, useState } from "react";
import { BarChart3, CalendarDays, ChevronLeft, ChevronRight, Clock, Music, Sparkles } from "lucide-react";
import { api } from "../api.js";
import { Empty, Loading } from "../components/Bits.jsx";
import { usePlayer } from "../player/PlayerProvider.jsx";
import { withCover } from "../regionalArt.js";
import "./insights.css";

/* Listening insights (Phase 5): counted from the plays TuneMate recorded,
 * so it starts on the day recording started and says so. Charts are plain
 * SVG with a text summary for screen readers. A month's recap exists only
 * when that month has real listening.
 */

const PERIODS = [["7d", "7 days"], ["30d", "30 days"], ["365d", "Year"], ["all", "All time"]];
const DAYS = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];

export function listenTime(seconds) {
  const s = Math.round(seconds || 0);
  if (s < 60) return `${s} s`;
  const minutes = Math.round(s / 60);
  if (minutes < 60) return `${minutes} min`;
  const h = Math.floor(minutes / 60);
  const m = minutes % 60;
  return m ? `${h} h ${m} min` : `${h} h`;
}

const hourLabel = (h) => (h === 0 ? "12 am" : h < 12 ? `${h} am` : h === 12 ? "12 pm" : `${h - 12} pm`);

function since(text) {
  if (!text) return null;
  const date = new Date(text.replace(" ", "T") + "Z");
  return Number.isNaN(date.getTime()) ? null
    : date.toLocaleDateString(undefined, { day: "numeric", month: "short", year: "numeric" });
}

/* Vertical bars, one per value. */
export function Bars({ values, labels, title, every = 1, format = listenTime }) {
  const max = Math.max(...values, 0);
  const peak = values.indexOf(max);
  const w = 100 / values.length;
  const summary = max
    ? `${title}: most at ${labels[peak]}, ${format(max)}.`
    : `${title}: nothing yet.`;
  return (
    <figure className="ins-chart">
      <svg viewBox="0 0 100 44" preserveAspectRatio="none" role="img" aria-label={summary}>
        {values.map((v, i) => {
          const h = max ? (v / max) * 40 : 0;
          return <rect key={i} x={i * w + w * 0.15} width={w * 0.7} y={42 - h} height={Math.max(h, v ? 0.8 : 0)}
                       rx="0.8" className={i === peak && max ? "peak" : ""} />;
        })}
        <line x1="0" x2="100" y1="42.2" y2="42.2" className="base" />
      </svg>
      <div className="ins-axis" aria-hidden="true">
        {labels.map((l, i) => <span key={i} style={{ width: `${w}%` }}>{i % every === 0 ? l : ""}</span>)}
      </div>
    </figure>
  );
}

/* Horizontal shares: genres, languages, states, artists. */
function Shares({ rows, note }) {
  if (!rows.length) return <p className="ins-muted">{note || "Nothing yet."}</p>;
  const max = Math.max(...rows.map((r) => r.seconds));
  return (
    <>
      <ul className="ins-shares">
        {rows.map((r) => (
          <li key={r.key || r.name}>
            <span className="ins-share-label">{r.label || r.name}</span>
            <span className="ins-share-bar" aria-hidden="true">
              <span style={{ width: `${Math.max(3, (r.seconds / max) * 100)}%` }} />
            </span>
            <span className="ins-share-value">
              {r.share != null ? `${Math.round(r.share * 100)}%` : `${r.plays} plays`}
            </span>
          </li>
        ))}
      </ul>
      {note && <p className="ins-muted">{note}</p>}
    </>
  );
}

function TopSongs({ items, name }) {
  const { playTracks } = usePlayer();
  const tracks = items.map((i) => withCover(i.track));
  if (!items.length) return <p className="ins-muted">Nothing yet.</p>;
  return (
    <ol className="ins-songs">
      {items.map((item, i) => (
        <li key={item.track.id}>
          <button onClick={() => playTracks(tracks, i, { kind: "insights", name })}
                  disabled={!item.track.playable} aria-label={`Play ${item.track.title}`}>
            <span className="ins-rank">{i + 1}</span>
            {tracks[i].cover_url
              ? <img src={tracks[i].cover_url} alt="" loading="lazy" />
              : <span className="ins-ph"><Music size={16} /></span>}
            <span className="ins-song-text">
              <strong>{item.track.title}</strong>
              <small>{item.track.artist}</small>
            </span>
            <span className="ins-plays">{item.plays} {item.plays === 1 ? "play" : "plays"}</span>
          </button>
        </li>
      ))}
    </ol>
  );
}

function Stat({ icon, label, value }) {
  return (
    <div className="ins-stat">
      <span className="ins-stat-icon" aria-hidden="true">{icon}</span>
      <strong>{value}</strong>
      <small>{label}</small>
    </div>
  );
}

function untaggedNote(untagged, total, what) {
  if (!untagged) return null;
  return `${listenTime(untagged)} of ${listenTime(total)} was music with no ${what} recorded, so it isn't counted here.`;
}

export default function Insights({ month = null, onGo }) {
  return month
    ? <Recap month={month} onBack={() => onGo("insights")} />
    : <Overview onOpenRecap={(m) => onGo("insights", m)} />;
}

function Overview({ onOpenRecap }) {
  const [period, setPeriod] = useEntryState("period", "all");
  const [data, setData] = useState(null);
  const [problem, setProblem] = useState(null);
  const [prefs, setPrefs] = useState(null);

  useEffect(() => { api.preferences().then(setPrefs).catch(() => {}); }, []);
  useEffect(() => {
    let live = true;
    setProblem(null);
    api.insights(period)
      .then((body) => { if (live) setData(body); })
      .catch((error) => { if (live) setProblem(error.message); });
    return () => { live = false; };
  }, [period]);

  const off = prefs && !prefs.personalisation_effective;
  return (
    <>
      <div className="page-head">
        <p className="eyebrow">Insights</p>
        <h1>Your listening</h1>
        {data?.since && (
          <p className="hero-sub">Counted from {since(data.since)} · times in {data.timezone.replace("_", " ")}</p>
        )}
      </div>

      <div className="ins-periods" role="tablist" aria-label="Period">
        {PERIODS.map(([key, label]) => (
          <button key={key} role="tab" aria-selected={period === key}
                  className={`chip ${period === key ? "on" : ""}`} onClick={() => setPeriod(key)}>
            {label}
          </button>
        ))}
      </div>

      {off && (
        <div className="notice" style={{ marginBottom: 18 }}>
          {prefs.personalisation_locked === "minor"
            ? "Listening isn't recorded for under-18 accounts, so there is nothing to count."
            : "Personalisation is off, so new plays aren't recorded. Turn it on in Profile to count them."}
        </div>
      )}
      {problem && <div className="notice warn">{problem}</div>}
      {!data && !problem && <Loading label="Counting your listening" />}

      {data && data.totals.plays === 0 && (
        <Empty icon={<BarChart3 size={34} strokeWidth={1.8} />}
               title={period === "all" ? "Nothing counted yet" : "Nothing in this period"}>
          {period === "all"
            ? "Play some music. Every song you play is counted here, from now on."
            : "Try a longer period."}
        </Empty>
      )}

      {data && data.recap_months.length > 0 && period === "all" && (
        <section className="section">
          <div className="ins-recaps">
            {data.recap_months.slice(0, 6).map((m) => {
              const [y, mm] = m.split("-").map(Number);
              const name = new Date(y, mm - 1, 1).toLocaleDateString(undefined, { month: "long" });
              return (
                <button key={m} className="ins-recap-card" onClick={() => onOpenRecap(m)}>
                  <Sparkles size={18} aria-hidden="true" />
                  <span>
                    <strong>Your {name} in Music</strong>
                    <small>{name} {y} recap</small>
                  </span>
                  <ChevronRight size={18} aria-hidden="true" />
                </button>
              );
            })}
          </div>
        </section>
      )}

      {data && data.totals.plays > 0 && (
        <>
          <div className="ins-stats">
            <Stat icon={<Clock size={18} />} label="listened" value={listenTime(data.totals.seconds)} />
            <Stat icon={<Music size={18} />} label="plays" value={data.totals.plays} />
            <Stat icon={<Sparkles size={18} />} label="different songs" value={data.totals.tracks} />
            <Stat icon={<CalendarDays size={18} />} label="days you listened" value={data.totals.days_active} />
          </div>

          <div className="ins-grid">
            <section className="ins-card">
              <h2>Top songs</h2>
              <TopSongs items={data.top_tracks} name="Your top songs" />
            </section>
            <section className="ins-card">
              <h2>Top artists</h2>
              <Shares rows={data.top_artists} />
            </section>
            <section className="ins-card wide">
              <h2>When you listen</h2>
              <Bars values={data.hours} labels={data.hours.map((_, h) => hourLabel(h))}
                    title="Listening by hour of the day" every={6} />
            </section>
            <section className="ins-card">
              <h2>Days of the week</h2>
              <Bars values={data.weekdays} labels={DAYS} title="Listening by day of the week" />
            </section>
            {data.months.length > 1 && (
              <section className="ins-card">
                <h2>Month by month</h2>
                <Bars values={data.months.map((m) => m.seconds)}
                      labels={data.months.map((m) => new Date(`${m.month}-01T00:00:00`)
                        .toLocaleDateString(undefined, { month: "short" }))}
                      title="Listening by month" />
              </section>
            )}
            <section className="ins-card">
              <h2>Genres</h2>
              <Shares rows={data.genres} />
            </section>
            <section className="ins-card">
              <h2>Languages</h2>
              <Shares rows={data.languages}
                      note={untaggedNote(data.untagged_language_seconds, data.totals.seconds, "language")} />
            </section>
            <section className="ins-card">
              <h2>States</h2>
              <Shares rows={data.regions}
                      note={untaggedNote(data.untagged_region_seconds, data.totals.seconds, "state")} />
            </section>
          </div>
        </>
      )}
    </>
  );
}

function Recap({ month, onBack }) {
  const [data, setData] = useState(null);
  const [problem, setProblem] = useState(null);
  useEffect(() => {
    api.recap(month).then(setData).catch((error) => setProblem(error));
  }, [month]);

  if (problem) {
    return (
      <Empty icon={<CalendarDays size={34} strokeWidth={1.8} />} title="No recap for that month"
             action={<button className="btn" onClick={onBack}>Back to insights</button>}>
        {problem.status === 404 ? "There isn't enough listening that month for a recap." : problem.message}
      </Empty>
    );
  }
  if (!data) return <Loading label="Putting your month together" />;

  const facts = [
    ["You listened for", listenTime(data.totals.seconds)],
    ["Your top song", data.top_track_title],
    ["Your top artist", data.top_artist],
    ["Your top genre", data.top_genre],
    ["Your top language", data.top_language],
    ["Artists new to you", data.new_artist_count ? String(data.new_artist_count) : null],
    ["Your busiest day", data.busiest_weekday],
    ["You listened most at", data.peak_hour != null ? hourLabel(data.peak_hour) : null],
  ].filter(([, v]) => v);

  return (
    <>
      <button className="btn ghost small" onClick={onBack} style={{ marginBottom: 18 }}>
        <ChevronLeft size={16} /> All insights
      </button>
      <div className="ins-recap-hero">
        <p className="eyebrow">{data.label}</p>
        <h1>{data.title}</h1>
        <p className="hero-sub">
          {data.totals.plays} plays · {data.totals.tracks} songs · {data.totals.days_active} days
        </p>
      </div>
      <div className="ins-facts">
        {facts.map(([label, value]) => (
          <div key={label} className="ins-fact">
            <small>{label}</small>
            <strong>{value}</strong>
          </div>
        ))}
      </div>
      {data.new_artists.length > 0 && (
        <p className="ins-muted" style={{ marginBottom: 20 }}>
          New to you: {data.new_artists.join(", ")}{data.new_artist_count > data.new_artists.length ? "…" : ""}
        </p>
      )}
      <div className="ins-grid">
        <section className="ins-card">
          <h2>Top songs</h2>
          <TopSongs items={data.top_tracks} name={data.title} />
        </section>
        <section className="ins-card">
          <h2>When you listened</h2>
          <Bars values={data.hours} labels={data.hours.map((_, h) => hourLabel(h))}
                title="Listening by hour of the day" every={6} />
        </section>
      </div>
    </>
  );
}
