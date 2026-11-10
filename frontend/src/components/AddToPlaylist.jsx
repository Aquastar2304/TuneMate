import { useEffect, useState } from "react";
import { Plus } from "lucide-react";
import { api } from "../api.js";

/* Add one track to a playlist, or start a new playlist around it.
 *
 * The same track may sit in any number of playlists, which section 5
 * asks for, so this never removes it from anywhere.
 */
export default function AddToPlaylist({ track, onClose, onChanged }) {
  const [playlists, setPlaylists] = useState(null);
  const [creating, setCreating] = useState(false);
  const [name, setName] = useState("");
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState(null);

  useEffect(() => {
    api.myPlaylists()
      .then(setPlaylists)
      .catch((error) => { setPlaylists([]); setProblem(error.message); });
  }, []);

  const addTo = async (playlistId) => {
    setBusy(true);
    setProblem(null);
    try {
      await api.addToPlaylist(playlistId, [track.id]);
      onChanged?.();
      onClose();
    } catch (error) {
      setProblem(error.message);
    } finally {
      setBusy(false);
    }
  };

  const createAndAdd = async (event) => {
    event.preventDefault();
    if (!name.trim()) return;
    setBusy(true);
    setProblem(null);
    try {
      await api.createPlaylist({ name: name.trim(), track_ids: [track.id] });
      onChanged?.();
      onClose();
    } catch (error) {
      setProblem(error.message);
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="scrim" role="dialog" aria-modal="true"
         aria-label="Add to playlist"
         onClick={(e) => { if (e.target === e.currentTarget) onClose(); }}>
      <div className="modal">
        <h3>Add to playlist</h3>
        <p style={{ color: "var(--muted)", fontSize: 13.5, marginTop: 6 }}>
          {track.title} &middot; {track.artist}
        </p>

        {problem && (
          <div className="notice warn" style={{ marginTop: 14 }}>{problem}</div>
        )}

        <div className="mbody">
          {playlists === null && (
            <p style={{ color: "var(--dim)" }}>Loading your playlists…</p>
          )}

          {playlists !== null && !creating && (
            <>
              <div className="pick-list">
                {playlists.map((playlist) => (
                  <button
                    key={playlist.id}
                    className="pick"
                    disabled={busy}
                    onClick={() => addTo(playlist.id)}
                  >
                    <span style={{ flex: 1, minWidth: 0 }}>
                      <span style={{ display: "block", fontWeight: 600 }}>
                        {playlist.name}
                      </span>
                      <span style={{ display: "block", color: "var(--dim)",
                                     fontSize: 12.5 }}>
                        {playlist.track_count}{playlist.track_count === 1 ? " track" : " tracks"}
                      </span>
                    </span>
                    <span aria-hidden="true" style={{ color: "var(--accent)" }}>
                      <Plus size={16} />
                    </span>
                  </button>
                ))}
                {playlists.length === 0 && (
                  <p style={{ color: "var(--dim)", fontSize: 13.5 }}>
                    You have no playlists yet.
                  </p>
                )}
              </div>
              <button className="btn ghost small"
                      onClick={() => setCreating(true)}>
                <Plus size={16} /> New playlist
              </button>
            </>
          )}

          {creating && (
            <form onSubmit={createAndAdd}>
              <label className="lbl" htmlFor="newname">Playlist name</label>
              <input
                id="newname"
                className="field"
                value={name}
                autoFocus
                maxLength={120}
                placeholder="Late night coding"
                onChange={(e) => setName(e.target.value)}
              />
            </form>
          )}
        </div>

        <div className="mfoot">
          <button className="btn ghost small"
                  onClick={creating ? () => setCreating(false) : onClose}>
            {creating ? "Back" : "Close"}
          </button>
          {creating && (
            <button className="btn small" disabled={busy || !name.trim()}
                    onClick={createAndAdd}>
              Create and add
            </button>
          )}
        </div>
      </div>
    </div>
  );
}
