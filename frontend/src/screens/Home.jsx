import { useEffect, useState } from "react";
import { ChevronRight, Heart, MapPin, Music, Sparkles, X } from "lucide-react";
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

function greeting() {
  const hour = new Date().getHours();
  if (hour < 12) return "Good morning";
  if (hour < 18) return "Good afternoon";
  return "Good evening";
}

export default function Home({ user, hobbies, hobbyPlaylists, myPlaylists,
                               onOpenHobbyPlaylist, onOpenPlaylist, onLiked,
                               onExplore, onBrowse, onOpenMood, onAddMore,
                               onRegional = () => {},
                               pushState, onEnableNotifications, onDeleteHobby }) {
  const { playTracks, likedCount } = usePlayer();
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
    api.recent().then(setRecent).catch(() => setRecent([]));
    // A "most popular" row would need play counts across every listener,
    // which this project does not collect, so inventing one would be a
    // fiction. This is the newest playable additions instead.
    api.browse({ playableOnly: true, sort: "recent", limit: 12 })
      .then((page) => setFresh(page.tracks))
      .catch(() => setFresh([]));
  }, []);

  // Ticks on its own, so "in 4 min" counts down without leaving the page.
  const now = useNow();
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
        <h1>{greeting() + name}</h1>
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

      {recent === null && <Loading label="Loading your recent plays" />}

      {recent && recent.length > 0 && (
        <Section title="Jump back in" subtitle="recently played">
          <div className="tiles">
            {recent.slice(0, 8).map((track) => (
              <Tile
                key={track.id}
                title={track.title}
                cover={track.cover_url}
                onClick={() => playTracks(recent.slice(0, 8),
                  recent.slice(0, 8).findIndex((t) => t.id === track.id),
                  { kind: "recent", name: "Recently played" })}
              />
            ))}
          </div>
        </Section>
      )}

      {hobbies.length > 0 && (
        <Section
          title="Made for you"
          subtitle="from your routine"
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
        <Section title="Made for you">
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

      {regional.map((section) => (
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
            <small>Folk, classical and devotional music from every state</small>
          </span>
          <ChevronRight size={20} aria-hidden="true" />
        </button>
      </section>

      {fresh && fresh.length > 0 && (
        <Section title="Fresh in the catalogue" onMore={onExplore}>
          <div className="grid">
            {fresh.slice(0, 6).map((track) => (
              <Card
                key={track.id}
                title={track.title}
                subtitle={track.artist}
                cover={track.cover_url}
                onOpen={() => playTracks(
                  fresh,
                  fresh.findIndex((t) => t.id === track.id),
                  { kind: "catalogue", name: "Fresh in the catalogue" })}
                onPlay={() => playTracks(
                  fresh,
                  fresh.findIndex((t) => t.id === track.id),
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
