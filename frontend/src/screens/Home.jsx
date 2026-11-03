import { formatGap, minutesUntil } from "../api.js";

// Screen 3. Hobby cards, plus the Up next banner for the nearest window.
export default function Home({ hobbies, playlists, onOpenPlaylist, onAddMore,
                               onSignOut, offline, pushState,
                               onEnableNotifications }) {
  const playlistFor = (hobbyId) => playlists.find((p) => p.hobby_id === hobbyId);

  const upcoming = hobbies
    .map((h) => ({ hobby: h, gap: minutesUntil(h) }))
    .filter((entry) => entry.gap !== null)
    .sort((a, b) => a.gap - b.gap)[0];

  return (
    <>
      <div className="topbar">
        <h1>TuneMate</h1>
        <div className="spacer" />
        <button className="back" onClick={onSignOut}>Sign out</button>
      </div>

      {offline && (
        <div className="notice offline">
          You are offline. Saved playlists still work; refresh is disabled.
        </div>
      )}

      {/* Without this the scheduler has nowhere to deliver to, so the
          whole temporal half of the project is invisible. */}
      {pushState === "default" && hobbies.length > 0 && (
        <div className="notice">
          <strong>Turn on reminders</strong>
          <div style={{ marginBottom: 10 }}>
            We will nudge you when a hobby's window opens, even with the
            browser closed.
          </div>
          <button className="btn small" onClick={onEnableNotifications}>
            Enable notifications
          </button>
        </div>
      )}
      {pushState === "denied" && (
        <div className="notice">
          Reminders are blocked for this site. Allow notifications in your
          browser settings to turn them back on.
        </div>
      )}

      {upcoming && (
        <div className="banner">
          <div className="label">Up next</div>
          <div className="row" style={{ marginTop: 6 }}>
            <div style={{ flex: 1 }}>
              <strong style={{ fontSize: 18 }}>{upcoming.hobby.activity}</strong>
              <div style={{ color: "var(--muted)", fontSize: 14 }}>
                {upcoming.hobby.start_time}–{upcoming.hobby.end_time}
                {" · "}{formatGap(upcoming.gap)}
              </div>
            </div>
            {playlistFor(upcoming.hobby.id) && (
              <button
                className="btn small"
                onClick={() => onOpenPlaylist(playlistFor(upcoming.hobby.id).id)}
              >
                Play
              </button>
            )}
          </div>
        </div>
      )}

      <div className="row" style={{ marginBottom: 14 }}>
        <h2 style={{ margin: 0, flex: 1, fontSize: 18 }}>Your hobbies</h2>
        <button className="btn secondary small" onClick={onAddMore}>Add more</button>
      </div>

      {hobbies.length === 0 && (
        <div className="center">
          <p>No hobbies yet.</p>
          <button className="btn" onClick={onAddMore}>Describe your routine</button>
        </div>
      )}

      {hobbies.map((hobby) => {
        const playlist = playlistFor(hobby.id);
        return (
          <div className="card" key={hobby.id}>
            <div className="row">
              <div style={{ flex: 1, minWidth: 0 }}>
                <h3>{hobby.activity}</h3>
                <div className="row tight" style={{ marginTop: 6 }}>
                  <span className="pill mood">{hobby.mood}</span>
                  <span className="pill">
                    {hobby.days.includes("DAILY") ? "Daily" : hobby.days.join(" ")}
                  </span>
                  {hobby.start_time && (
                    <span className="pill">{hobby.start_time}–{hobby.end_time}</span>
                  )}
                </div>
              </div>
              {playlist && (
                <button className="btn small" onClick={() => onOpenPlaylist(playlist.id)}>
                  {playlist.track_count} tracks
                </button>
              )}
            </div>
            {hobby.source_sentence && (
              <p className="source">from your text: “{hobby.source_sentence}”</p>
            )}
          </div>
        );
      })}
    </>
  );
}
