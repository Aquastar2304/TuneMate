import { useEffect, useState } from "react";
import { ArrowLeft, Link, Music, Plus } from "lucide-react";
import { api } from "../api.js";
import TrackList from "../components/TrackList.jsx";
import { Confirm, Empty, Loading, PlayBar } from "../components/Bits.jsx";

/* One hand-made playlist: rename, describe, reorder, remove, delete.
 *
 * Deleting asks first, as section 5 requires. Reordering sends the whole
 * order to the server, which rewrites positions, so a refresh or another
 * device shows the same order.
 */
function shareUrl(token) {
  return `${window.location.origin}${window.location.pathname}#/shared/${token}`;
}

/* Make, copy or turn off the public link for one playlist. */
function ShareDialog({ playlist, onClose, onChange }) {
  const [token, setToken] = useState(playlist.share_token || null);
  const [busy, setBusy] = useState(false);
  const [copied, setCopied] = useState(false);
  const [problem, setProblem] = useState(null);

  const create = async () => {
    setBusy(true); setProblem(null);
    try {
      const result = await api.sharePlaylist(playlist.id);
      setToken(result.token);
      onChange(result.token);
    } catch (error) {
      setProblem(error.message);
    } finally {
      setBusy(false);
    }
  };

  const stop = async () => {
    setBusy(true); setProblem(null);
    try {
      await api.unsharePlaylist(playlist.id);
      setToken(null);
      onChange(null);
    } catch (error) {
      setProblem(error.message);
    } finally {
      setBusy(false);
    }
  };

  const copy = async () => {
    const link = shareUrl(token);
    try {
      await navigator.clipboard.writeText(link);
    } catch {
      // Clipboard access can be refused; select the text instead.
      document.getElementById("share-link")?.select();
    }
    setCopied(true);
    setTimeout(() => setCopied(false), 1800);
  };

  return (
    <div className="scrim" role="dialog" aria-modal="true" aria-label="Share playlist"
         onClick={(e) => { if (e.target === e.currentTarget) onClose(); }}>
      <div className="modal">
        <h3>Share &ldquo;{playlist.name}&rdquo;</h3>
        <p style={{ color: "var(--muted)", fontSize: 13.5, marginTop: 6 }}>
          Anyone with the link can see and play this playlist, without an
          account. They cannot change it, and they never see your email.
        </p>

        {problem && (
          <div className="notice warn" style={{ marginTop: 14 }}>{problem}</div>
        )}

        <div className="mbody">
          {token ? (
            <div className="share-row">
              <input id="share-link" className="field" readOnly
                     value={shareUrl(token)}
                     onFocus={(e) => e.target.select()}
                     aria-label="Share link" />
              <button className="btn small" onClick={copy}>
                {copied ? "Copied" : "Copy"}
              </button>
            </div>
          ) : (
            <p style={{ color: "var(--dim)", fontSize: 13.5 }}>
              This playlist is private. Make a link to share it.
            </p>
          )}
        </div>

        <div className="mfoot">
          {token && (
            <button className="btn ghost small" disabled={busy} onClick={stop}
                    style={{ marginRight: "auto" }}>
              Stop sharing
            </button>
          )}
          <button className="btn ghost small" onClick={onClose}>Close</button>
          {!token && (
            <button className="btn small" disabled={busy} onClick={create}>
              {busy ? "Making link…" : "Make a link"}
            </button>
          )}
        </div>
      </div>
    </div>
  );
}

export default function UserPlaylist({ playlistId, onBack, onChanged,
                                       onDeleted, onExplore, onAddTo }) {
  const [playlist, setPlaylist] = useState(null);
  const [problem, setProblem] = useState(null);
  const [editing, setEditing] = useState(false);
  const [name, setName] = useState("");
  const [description, setDescription] = useState("");
  const [confirming, setConfirming] = useState(false);
  const [busy, setBusy] = useState(false);
  const [sharing, setSharing] = useState(false);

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

  // Optimistic: the list moves the instant the row is dropped, then the
  // server confirms. If it refuses, the old order comes back.
  const reorder = async (ids) => {
    const before = playlist;
    const byId = new Map(playlist.tracks.map((t) => [t.id, t]));
    setPlaylist({ ...playlist, tracks: ids.map((id) => byId.get(id)) });
    try {
      setPlaylist(await api.reorderPlaylist(playlistId, ids));
    } catch (error) {
      setPlaylist(before);
      setProblem(error.message);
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
      {sharing && (
        <ShareDialog
          playlist={playlist}
          onClose={() => setSharing(false)}
          onChange={(token) => setPlaylist({ ...playlist, share_token: token })}
        />
      )}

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
          <ArrowLeft size={16} /> Your Library
        </button>
      </div>

      <div className="hero">
        {playlist.cover_url
          ? <img className="hero-art" src={playlist.cover_url} alt="" />
          : <span className="hero-art" aria-hidden="true"><Music size={64} strokeWidth={1.6} /></span>}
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
          <button className="btn ghost small" onClick={() => setSharing(true)}>
            {playlist.share_token ? <><Link size={16} /> Shared</> : "Share"}
          </button>
          <button className="btn ghost small" onClick={() => setConfirming(true)}>
            Delete
          </button>
        </PlayBar>
      )}

      {playlist.tracks.length === 0 ? (
        <Empty
          icon={<Plus size={34} strokeWidth={1.8} />}
          title="Nothing in here yet"
          action={<button className="btn" onClick={onExplore}>
            Find songs to add
          </button>}
        >
          Add songs from Explore Music using the plus on any row.
        </Empty>
      ) : (
        <TrackList
          tracks={playlist.tracks}
          context={context}
          extraColumn="added_at"
          onAddTo={onAddTo}
          onRemove={remove}
          onReorder={reorder}
        />
      )}
    </>
  );
}
