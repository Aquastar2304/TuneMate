import { useEffect, useMemo, useState } from "react";
import { ArrowDownToLine, BarChart3, ChevronRight, Heart, ListMusic, MapPin, Music, Sparkles, X } from "lucide-react";
import { MixCard } from "../components/MixParts.jsx";
import { mixLeads, useMixes } from "../mixes.js";
import { orderForDisplay, windowIndex } from "../displayOrder.js";
import { greeting, messageFor } from "../messages.js";
import "./insights.css";
import { withCover } from "../regionalArt.js";
import { api, formatGap, minutesUntil } from "../api.js";
import useNow from "../useNow.js";
import { useDragToBin } from "../components/DragToBin.jsx";
import { Card, Empty, Loading, Section, Tile } from "../components/Bits.jsx";
import { usePlayer } from "../player/PlayerProvider.jsx";
import { ACTIVITIES } from "./Browse.jsx";

/* Home. A welcome, then rows that only appear when they have something
 * real in them: no empty shelves, no placeholder artwork.
 */


/* The picture for a recent playlist or mix that has no cover of its own. */
function RecentIcon({ kind }) {
  const Icon = { liked: Heart, mix: Sparkles, regional: MapPin, downloads: ArrowDownToLine, mood: Music }[kind]
    || ListMusic;
  return <Icon size={22} />;
}

export default function Home({ user, hobbies, hobbyPlaylists, myPlaylists,
                               onOpenHobbyPlaylist, onOpenPlaylist, onLiked,
                               onExplore, onBrowse, onOpenMood, onAddMore,
                               onRegional = () => {},
                               onMix = () => {}, onInsights = () => {}, onPreferences = () => {},
                               pushState, onEnableNotifications, onDeleteHobby }) {
  const { playTracks, likedCount } = usePlayer();
  // Made Just For You and the daily playlists (made once per day).
  const mixes = useMixes();
  const collections = mixes.reco?.collections || [];
  const dailyLists = mixes.daily?.playlists || [];
  // The latest month with a recap, if there is one.
  const [recapMonth, setRecapMonth] = useState(null);
  useEffect(() => {
    api.insights("7d").then((body) => setRecapMonth(body.recap_months[0] || null)).catch(() => {});
  }, []);
  const [recent, setRecent] = useState(null);
  const [fresh, setFresh] = useState(null);
  // Regional music picked from the listener's own answers (state,
  // languages, styles). Nothing is shown when there is nothing real.
  const [regional, setRegional] = useState([]);
  useEffect(() => {
    api.regionalForYou()
      .then((sections) => setRegional(sections.map((s) => ({
        ...s, tracks: s.tracks.map(withCover) }))))
      .catch(() => setRegional([]));
  }, []);
  // The reminders card can be closed, and stays closed.
  const [hideReminders, setHideReminders] = useState(() => {
    try { return localStorage.getItem("tunemate.hideReminders") === "1"; }
    catch { return false; }
  });
  const closeReminders = () => {
    setHideReminders(true);
    try { localStorage.setItem("tunemate.hideReminders", "1"); } catch {}
  };

  useEffect(() => {
    // Recent songs and recent playlists/mixes together, newest first (like
    // Spotify's Jump back in); just the songs if that answer fails.
    api.recentItems().then(setRecent).catch(() =>
      api.recent().then((tracks) => setRecent(tracks.map((track) => ({ type: "track", track }))))
        .catch(() => setRecent([])));
    // A "most popular" row would need play counts across every listener,
    // which this project does not collect, so inventing one would be a
    // fiction. This is the newest playable additions instead.
    api.browse({ playableOnly: true, sort: "recent", limit: 12 })
      .then((page) => setFresh(page.tracks))
      .catch(() => setFresh([]));
  }, []);

  // Ticks on its own, so "in 4 min" counts down without leaving the page.
  const now = useNow();

  // Discovery rows are shown in a new order every 4.5 hours (displayOrder.js).
  const slot = windowIndex(now.getTime());
  const shown = useMemo(() => {
    const used = new Set(mixLeads);
    return {
      regional: regional.map((section) => ({
        ...section, tracks: orderForDisplay(section.tracks, `home:${section.key}`, { usedLeads: used }),
      })),
      fresh: fresh ? orderForDisplay(fresh, "home:fresh", { usedLeads: used }) : fresh,
    };
  }, [regional, fresh, slot, mixes.reco]);   // eslint-disable-line react-hooks/exhaustive-deps
  const nextHobby = hobbies
    .map((hobby) => ({ hobby, minutes: minutesUntil(hobby, now) }))
    .filter((entry) => entry.minutes !== null)
    .sort((a, b) => a.minutes - b.minutes)[0];

  const playlistFor = (hobbyId) =>
    hobbyPlaylists.find((p) => p.hobby_id === hobbyId);
  // Long-press a hobby playlist and drag it to the bin to delete it.
  const bin = useDragToBin({ onDrop: (hobby) => onDeleteHobby?.(hobby), ghost: (hobby) => {
      const pl = playlistFor(hobby.id);
      return (
        <div className="ghost-card">
          {pl?.cover_url ? <img src={pl.cover_url} alt="" /> : <span className="ghost-art" />}
          <span>{pl ? pl.name : hobby.activity}</span>
        </div>
      );
    } });

  const name = user && user.display_name ? ", " + user.display_name : "";

  return (
    <>
      <div className="page-head">
        <h1>{greeting(now) + name}</h1>
      </div>

      {pushState === "default" && !hideReminders && (
        <div className="notice reminder-card" style={{ marginBottom: 22 }}>
          <button className="mini card-close" onClick={closeReminders}
                  aria-label="Close" title="Close"><X size={16} /></button>
          <strong>Turn on reminders</strong>
          <p style={{ color: "var(--muted)", margin: "4px 0 10px" }}>
            TuneMate can nudge you when a hobby window opens.
          </p>
          <button className="btn small" onClick={onEnableNotifications}>
            Enable notifications
          </button>
        </div>
      )}

      {nextHobby && (
        <Section title="Up next">
          <div
            className="notice"
            style={{ display: "flex", alignItems: "center", gap: 14 }}
          >
            <span style={{ flex: 1 }}>
              <strong style={{ textTransform: "capitalize" }}>
                {nextHobby.hobby.activity}
              </strong>
              <span style={{ color: "var(--muted)" }}>
                {" · " + (nextHobby.hobby.start_time || "")}
                {nextHobby.hobby.end_time
                  ? "–" + nextHobby.hobby.end_time : ""}
                {" · " + formatGap(nextHobby.minutes)}
              </span>
            </span>
            {playlistFor(nextHobby.hobby.id) && (
              <button
                className="btn small"
                onClick={() => onOpenHobbyPlaylist(
                  playlistFor(nextHobby.hobby.id).id, nextHobby.hobby)}
              >
                Open playlist
              </button>
            )}
          </div>
        </Section>
      )}

      {collections.length > 0 && (
        <Section title="Made just for you"
                 subtitle={mixes.reco.personalised ? messageFor("madeForYou", now) : "personalisation is off"}>
          <div className="mix-row">
            {collections.map((mix) => (
              <MixCard key={mix.key} mix={mix} onOpen={() => onMix(`reco:${mix.key}`)} />
            ))}
          </div>
        </Section>
      )}
      {mixes.reco?.needs && (
        <Section title="Made just for you">
          <div className="notice" style={{ display: "flex", alignItems: "center", gap: 14, flexWrap: "wrap" }}>
            <span style={{ flex: 1, minWidth: 200 }}>{mixes.reco.needs}</span>
            <button className="btn small" onClick={onPreferences}>Tell us what you like</button>
          </div>
        </Section>
      )}

      {recent === null && <Loading label="Loading your recent plays" />}

      {recent && recent.length > 0 && (() => {
        const songs = recent.filter((i) => i.type === "track").map((i) => i.track);
        return (
          <Section title="Jump back in">
            <div className="tiles">
              {recent.slice(0, 8).map((item) => (item.type === "track" ? (
                <Tile key={`t${item.track.id}`} title={item.track.title} cover={item.track.cover_url}
                      onClick={() => playTracks(songs, songs.findIndex((t) => t.id === item.track.id),
                                                { kind: "recent", name: "Recently played" })} />
              ) : (
                <Tile key={item.key} title={item.title} cover={item.cover_url}
                      icon={<RecentIcon kind={item.icon} />}
                      onClick={() => { window.location.hash = item.link; }} />
              )))}
            </div>
          </Section>
        );
      })()}

      {dailyLists.length > 0 && (
        <Section title="Daily mixes" subtitle={messageFor("daily", now)}>
          <div className="mix-row">
            {dailyLists.map((mix) => (
              <MixCard key={mix.key} mix={mix} onOpen={() => onMix(`daily:${mix.key}`)} />
            ))}
          </div>
        </Section>
      )}

      {recapMonth && (
        <section className="section">
          <button className="home-recap" onClick={() => onInsights(recapMonth)}>
            <BarChart3 size={22} aria-hidden="true" />
            <span>
              <strong>Your {new Date(`${recapMonth}-01T00:00:00`).toLocaleDateString(undefined, { month: "long" })} in Music</strong>
              <small>Your month, in songs and minutes</small>
            </span>
            <ChevronRight size={20} aria-hidden="true" />
          </button>
        </section>
      )}

      {hobbies.length > 0 && (
        <Section
          title="Based on your hobbies"
          subtitle={messageFor("hobbies", now)}
          onMore={onAddMore}
          moreLabel="Add hobbies"
        >
          <div className="grid">
            {hobbies.map((hobby) => {
              const playlist = playlistFor(hobby.id);
              return (
                <div key={hobby.id} {...bin.bind(hobby)}
                     className={`bin-item ${bin.lifted(hobby) ? "lifting" : ""}`}>
                  <Card
                    title={playlist ? playlist.name : hobby.activity}
                    subtitle={hobby.mood
                      + (hobby.start_time ? " · " + hobby.start_time : "")}
                    icon={<Sparkles size={34} strokeWidth={1.8} />}
                    cover={playlist?.cover_url}
                    onOpen={() => playlist
                      && onOpenHobbyPlaylist(playlist.id, hobby)}
                  />
                </div>
              );
            })}
          </div>
        </Section>
      )}

      {hobbies.length === 0 && (
        <Section title="Based on your hobbies">
          <Empty
            icon={<Sparkles size={34} strokeWidth={1.8} />}
            title="No hobby playlists yet"
            action={
              <button className="btn" onClick={onAddMore}>
                Describe my routine
              </button>
            }
          >
            Describe your week to get playlists.
          </Empty>
        </Section>
      )}

      {shown.regional.map((section) => (
        <Section key={section.key} title={section.title} subtitle={section.reason}
                 onMore={() => {
                   const [kind, value] = section.key.split(":");
                   onRegional(kind === "region" ? value : undefined);
                 }}>
          <div className="tiles">
            {section.tracks.slice(0, 8).map((track, i) => (
              <Tile key={track.id} title={track.title} cover={track.cover_url}
                    onClick={() => playTracks(section.tracks, i,
                      { kind: "regional", id: section.key.replace(/[^A-Za-z0-9_-]/g, "-"),
                        name: section.title })} />
            ))}
          </div>
        </Section>
      ))}

      <section className="section">
        <button className="rg-explore" onClick={() => onRegional()}>
          <span className="rg-explore-icon"><MapPin size={26} /></span>
          <span style={{ flex: 1, minWidth: 0 }}>
            <strong>Explore India</strong>
            <small>{messageFor("regional", now)}</small>
          </span>
          <ChevronRight size={20} aria-hidden="true" />
        </button>
      </section>

      {shown.fresh && shown.fresh.length > 0 && (
        <Section title="Fresh in the catalogue" subtitle={messageFor("fresh", now)} onMore={onExplore}>
          <div className="grid">
            {shown.fresh.slice(0, 6).map((track) => (
              <Card
                key={track.id}
                title={track.title}
                subtitle={track.artist}
                cover={track.cover_url}
                onOpen={() => playTracks(
                  shown.fresh,
                  shown.fresh.findIndex((t) => t.id === track.id),
                  { kind: "catalogue", name: "Fresh in the catalogue" })}
                onPlay={() => playTracks(
                  shown.fresh,
                  shown.fresh.findIndex((t) => t.id === track.id),
                  { kind: "catalogue", name: "Fresh in the catalogue" })}
                playLabel={"Play " + track.title}
              />
            ))}
          </div>
        </Section>
      )}

      <Section
        title="Browse by activity"
        onMore={onBrowse}
        moreLabel="All categories"
      >
        <div className="cats">
          {ACTIVITIES.slice(0, 6).map((activity) => (
            <button
              key={activity.id}
              className="cat"
              style={{
                background: "linear-gradient(145deg, hsl("
                  + activity.hue + " 62% 46%), hsl("
                  + (activity.hue + 24) + " 58% 26%))",
              }}
              onClick={() => onOpenMood(activity.mood, activity.label)}
            >
              {activity.label}
              <span className="cat-n">{activity.mood}</span>
            </button>
          ))}
        </div>
      </Section>

      {(myPlaylists.length > 0 || likedCount > 0) && (
        <Section title="Your library" onMore={onExplore} moreLabel="Add more">
          <div className="grid">
            {likedCount > 0 && (
              <Card
                title="Liked Songs"
                subtitle={likedCount + (likedCount === 1 ? " song" : " songs")}
                icon={<Heart size={34} strokeWidth={1.8} />}
                onOpen={onLiked}
              />
            )}
            {myPlaylists.slice(0, 5).map((playlist) => (
              <Card
                key={playlist.id}
                title={playlist.name}
                subtitle={playlist.track_count
                  + (playlist.track_count === 1 ? " song" : " songs")}
                cover={playlist.cover_url}
                icon={<Music size={34} strokeWidth={1.8} />}
                onOpen={() => onOpenPlaylist(playlist.id)}
              />
            ))}
          </div>
        </Section>
      )}
      {bin.layer}
    </>
  );
}
