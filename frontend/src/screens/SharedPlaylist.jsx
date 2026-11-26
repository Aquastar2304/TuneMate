import { useEffect, useState } from "react";
import { Link, Music } from "lucide-react";
import Logo from "../components/Logo.jsx";
import { api } from "../api.js";
import Player from "../components/Player.jsx";
import TrackList from "../components/TrackList.jsx";
import { Loading, PlayBar } from "../components/Bits.jsx";

/* What a share link opens.
 *
 * Reachable with no account: the person following the link may never
 * have heard of TuneMate. It is read-only, so there are no hearts, no
 * "add to playlist" and no reordering - there may be no library to save
 * them to. A signed-in visitor gets one extra button, Save a copy, which
 * makes an ordinary playlist of their own from these tracks.
 */
export default function SharedPlaylist({ token, signedIn }) {
  const [playlist, setPlaylist] = useState(null);
  const [problem, setProblem] = useState(null);
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    setPlaylist(null);
    setProblem(null);
    api.sharedPlaylist(token)
      .then(setPlaylist)
      .catch((error) => setProblem(
        error.status === 404
          ? "This playlist is no longer shared. The link may have been turned off."
          : error.message));
  }, [token]);

  const saveCopy = async () => {
    setSaving(true);
    try {
      const copy = await api.createPlaylist({
        name: playlist.name,
        description: playlist.owner_name
          ? `Saved from ${playlist.owner_name}`
          : playlist.description,
        track_ids: playlist.tracks.map((t) => t.id),
      });
      window.location.hash = `#/playlist/${copy.id}`;
    } catch (error) {
      setProblem(error.message);
      setSaving(false);
    }
  };

  const context = playlist
    ? { kind: "shared", name: playlist.name }
    : null;

  return (
    <div className="public-shell">
      <main className="main">
        <div className="wash" aria-hidden="true" />
        <div className="topbar">
          <a className="brand" href="#/" style={{ padding: 0 }}>
            <span className="mark" aria-hidden="true"><Logo size={22} /></span>
            <span>TuneMate</span>
          </a>
          <div className="spacer" />
          <a className="btn ghost small" href="#/">
            {signedIn ? "Open my library" : "Sign in or create an account"}
          </a>
        </div>

        <div className="main-inner">
          {problem && (
            <div className="empty" style={{ marginTop: 40 }}>
              <div className="big" aria-hidden="true"><Link size={44} strokeWidth={1.6} /></div>
              <h3 style={{ marginBottom: 8 }}>Link not available</h3>
              <p style={{ color: "var(--dim)" }}>{problem}</p>
            </div>
          )}

          {!problem && !playlist && <Loading label="Opening the playlist" />}

          {playlist && (
            <>
              <div className="hero">
                {playlist.cover_url
                  ? <img className="hero-art" src={playlist.cover_url} alt="" />
                  : <span className="hero-art" aria-hidden="true"><Music size={64} strokeWidth={1.6} /></span>}
                <div className="hero-meta">
                  <p className="eyebrow">Shared playlist</p>
                  <h1>{playlist.name}</h1>
                  {playlist.description && (
                    <p className="lede" style={{ marginTop: 6 }}>
                      {playlist.description}
                    </p>
                  )}
                  <p className="hero-sub" style={{ marginTop: 8 }}>
                    {playlist.owner_name ? `By ${playlist.owner_name} · ` : ""}
                    {playlist.track_count}
                    {playlist.track_count === 1 ? " song" : " songs"}
                  </p>
                </div>
              </div>

              <PlayBar tracks={playlist.tracks} context={context}>
                {signedIn && (
                  <button className="btn ghost small" onClick={saveCopy}
                          disabled={saving || !playlist.tracks.length}>
                    {saving ? "Saving…" : "+ Save a copy"}
                  </button>
                )}
              </PlayBar>

              {playlist.tracks.length === 0 ? (
                <div className="empty">
                  <h3>This playlist is empty</h3>
                </div>
              ) : (
                <TrackList tracks={playlist.tracks} context={context} readOnly />
              )}

              {!signedIn && (
                <div className="notice" style={{ marginTop: 28 }}>
                  <strong>Make playlists like this from your own week.</strong>
                  <p style={{ color: "var(--muted)", margin: "4px 0 12px" }}>
                    Describe your routine in plain words and TuneMate builds a
                    playlist for each activity.
                  </p>
                  <a className="btn small" href="#/">Try TuneMate</a>
                </div>
              )}
            </>
          )}
        </div>
      </main>
      <Player />
    </div>
  );
}
