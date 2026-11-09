import { useEffect, useState } from "react";
import { api } from "../api.js";
import TrackList from "../components/TrackList.jsx";
import { Confirm, Empty, Loading, PlayBar } from "../components/Bits.jsx";

/* One hand-made playlist: rename, describe, reorder, remove, delete.
 *
 * Deleting asks first, as section 5 requires. Reordering sends the whole
 * order to the server, which rewrites positions, so a refresh or another
 * device shows the same order.
 */
export default function UserPlaylist({ playlistId, onBack, onChanged,
                                       onDeleted, onExplore, onAddTo }) {
  const [playlist, setPlaylist] = useState(null);
  const [problem, setProblem] = useState(null);
  const [editing, setEditing] = useState(false);
  const [name, setName] = useState("");
  const [description, setDescription] = useState("");
  const [confirming, setConfirming] = useState(false);
  const [busy, setBusy] = useState(false);

  const load = () => {
    api.myPlaylist(playlistId)
      .then((body) => {
        setPlaylist(body);
        setName(body.name);
        setDescription(body.description || "");
      })
      .catch((error) => setProblem(error.message));
  };

  useEffect(() => { setPlaylist(null); load(); }, [playlistId]);

  const save = async (event) => {
    event.preventDefault();
    setBusy(true);
    try {
      const body = await api.updatePlaylist(playlistId, {
        name: name.trim(), description: description.trim() || null,
      });
      setPlaylist(body);
      setEditing(false);
      onChanged?.();
    } catch (error) {
      setProblem(error.message);
    } finally {
      setBusy(false);
    }
  };

  const remove = async (track) => {
    setBusy(true);
    try {
      setPlaylist(await api.removeFromPlaylist(playlistId, track.id));
      onChanged?.();
    } catch (error) {
      setProblem(error.message);
    } finally {
      setBusy(false);
    }
  };

  const move = async (index, offset) => {
    const ids = playlist.tracks.map((t) => t.id);
    const target = index + offset;
    if (target < 0 || target >= ids.length) return;
    [ids[index], ids[target]] = [ids[target], ids[index]];
    setBusy(true);
    try {
      setPlaylist(await api.reorderPlaylist(playlistId, ids));
    } catch (error) {
      setProblem(error.message);
    } finally {
      setBusy(false);
    }
  };

  const destroy = async () => {
    setConfirming(false);
    try {
      await api.deletePlaylist(playlistId);
      onChanged?.();
      onDeleted?.();
    } catch (error) {
      setProblem(error.message);
    }
  };

  if (problem && !playlist) {
    return <div className="notice warn" style={{ marginTop: 20 }}>{problem}</div>;
  }
  if (!playlist) return <Loading label="Loading playlist" />;

  const context = { kind: "playlist", id: playlist.id, name: playlist.name };

  return (
    <>
      {confirming && (
        <Confirm
          title={`Delete "${playlist.name}"?`}
          body="The playlist goes for good. The songs stay in the catalogue
                and in any other playlist they are in."
          confirmLabel="Delete playlist"
          onConfirm={destroy}
          onCancel={() => setConfirming(false)}
        />
      )}

      <div className="row" style={{ paddingTop: 14 }}>
        <button className="btn ghost small" onClick={onBack}>
          &#8592; Your Library
        </button>
      </div>

      <div className="hero">
        {playlist.cover_url
          ? <img className="hero-art" src={playlist.cover_url} alt="" />
          : <span className="hero-art" aria-hidden="true">&#9835;</span>}
        <div className="hero-meta">
          <p className="eyebrow">Your playlist</p>
          {editing ? (
            <form onSubmit={save} style={{ maxWidth: 420 }}>
              <input className="field" value={name} autoFocus maxLength={120}
                     aria-label="Playlist name"
                     onChange={(e) => setName(e.target.value)} />
              <textarea className="field" rows={2} value={description}
                        maxLength={500} placeholder="Describe this playlist"
                        aria-label="Playlist description"
                        style={{ marginTop: 8, resize: "vertical" }}
                        onChange={(e) => setDescription(e.target.value)} />
              <div className="row" style={{ marginTop: 10 }}>
                <button className="btn small" disabled={busy || !name.trim()}>
                  Save
                </button>
                <button type="button" className="btn ghost small"
                        onClick={() => setEditing(false)}>
                  Cancel
                </button>
              </div>
            </form>
          ) : (
            <>
              <h1>{playlist.name}</h1>
              {playlist.description && (
                <p className="lede" style={{ marginTop: 6 }}>
                  {playlist.description}
                </p>
              )}
              <p className="hero-sub" style={{ marginTop: 8 }}>
                {playlist.track_count}
                {playlist.track_count === 1 ? " song" : " songs"}
              </p>
            </>
          )}
        </div>
      </div>

      {problem && <div className="notice warn">{problem}</div>}

      {!editing && (
        <PlayBar tracks={playlist.tracks} context={context}>
          <button className="btn ghost small" onClick={() => setEditing(true)}>
            Rename
          </button>
          <button className="btn ghost small" onClick={() => setConfirming(true)}>
            Delete
          </button>
        </PlayBar>
      )}

      {playlist.tracks.length === 0 ? (
        <Empty
          icon="&#43;"
          title="Nothing in here yet"
          action={<button className="btn" onClick={onExplore}>
            Find songs to add
          </button>}
        >
          Add songs from Explore Music using the plus on any row.
        </Empty>
      ) : (
        <>
          <TrackList
            tracks={playlist.tracks}
            context={context}
            extraColumn="added_at"
            onAddTo={onAddTo}
            onRemove={remove}
          />
          <div className="row" style={{ marginTop: 18, gap: 8 }}>
            <span style={{ color: "var(--dim)", fontSize: 13 }}>Reorder:</span>
            {playlist.tracks.map((track, index) => (
              <span key={track.id} className="chips" style={{ gap: 2 }}>
                <button className="mini" disabled={busy || index === 0}
                        onClick={() => move(index, -1)}
                        aria-label={`Move ${track.title} up`}>
                  &#9650;
                </button>
                <button className="mini"
                        disabled={busy || index === playlist.tracks.length - 1}
                        onClick={() => move(index, 1)}
                        aria-label={`Move ${track.title} down`}>
                  &#9660;
                </button>
              </span>
            ))}
          </div>
        </>
      )}
    </>
  );
}
