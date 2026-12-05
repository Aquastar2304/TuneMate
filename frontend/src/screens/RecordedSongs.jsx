import { useCallback, useEffect, useMemo, useState } from "react";
import {
  ArrowLeft, AudioLines, Info, Mic, MoreHorizontal, Pencil, Play, Repeat2, Trash2,
} from "lucide-react";
import { api, formatDuration } from "../api.js";
import { Confirm, Empty, Loading, NameDialog, Overlay, PlayBar } from "../components/Bits.jsx";
import { Equalizer } from "../components/Motion.jsx";
import { formatBytes } from "../offline/downloads.js";
import { usePlayer } from "../player/PlayerProvider.jsx";
import { recordingArt, toTrack, whenText } from "../record/library.js";
import { Summary } from "./Record.jsx";
import "../record/record.css";

/* Recorded Songs: everything the listener recorded and saved, as a
 * playlist. Play all, shuffle, skip, pause: the normal player does it, since
 * each recording is handed to it as a track. Recordings stay private, so
 * they can't be added to playlists (which can be shared). */

const CONTEXT = { kind: "recordings", id: "recordings", name: "Recorded Songs" };
const label = (v) => (v === "cleaned" ? "Cleaned" : "Original");

function Menu({ rec, onClose, onPlay, onRename, onSwitch, onDetails, onDelete }) {
  const other = rec.preferred === "cleaned" ? "original" : "cleaned";
  const act = (fn) => () => { onClose(); fn(); };
  return (
    <Overlay onDismiss={onClose}>
      <div className="scrim sheet-scrim" role="dialog" aria-modal="true" aria-label={`${rec.title} options`}
           onClick={(e) => { if (e.target === e.currentTarget) onClose(); }}>
        <div className="modal rs-menu">
          <div className="rs-menu-head">
            <img src={recordingArt(rec)} alt="" />
            <div><strong className="clamp-1">{rec.title}</strong><small>{whenText(rec.recorded_at)}</small></div>
          </div>
          <button onClick={act(onPlay)}><Play size={18} /> Play</button>
          <button onClick={act(onRename)}><Pencil size={18} /> Rename</button>
          {rec.versions[other] && (
            <button onClick={act(onSwitch)}><Repeat2 size={18} /> Play the {other} version</button>
          )}
          <button onClick={act(onDetails)}><Info size={18} /> Details</button>
          <button className="danger" onClick={act(onDelete)}><Trash2 size={18} /> Delete</button>
          <button className="rs-cancel" onClick={onClose}>Close</button>
        </div>
      </div>
    </Overlay>
  );
}

function Details({ rec, onClose }) {
  const p = rec.processing || {};
  return (
    <Overlay onDismiss={onClose}>
      <div className="scrim" role="dialog" aria-modal="true" aria-label="Recording details"
           onClick={(e) => { if (e.target === e.currentTarget) onClose(); }}>
        <div className="modal rs-details">
          <h3 className="clamp-1">{rec.title}</h3>
          <dl>
            <dt>Recorded</dt><dd>{whenText(rec.recorded_at)}</dd>
            <dt>Length</dt><dd>{formatDuration(rec.duration_ms)}</dd>
            <dt>Plays</dt><dd>{label(rec.preferred)} version</dd>
            {Object.entries(rec.versions).map(([v, f]) => [
              <dt key={`${v}t`}>{label(v)} file</dt>,
              <dd key={`${v}d`}>{formatBytes(f.size)} · {f.mime.replace("audio/", "").toUpperCase()}</dd>,
            ])}
          </dl>
          {p.version && <Summary report={p} />}
          <div className="mfoot"><button className="btn small" onClick={onClose}>Done</button></div>
        </div>
      </div>
    </Overlay>
  );
}

export default function RecordedSongs({ onGo, onBack, toast = () => {} }) {
  const { track: current, playing, playTracks } = usePlayer();
  const [state, setState] = useState({ loading: true, items: [], error: null });
  const [menu, setMenu] = useState(null);
  const [renaming, setRenaming] = useState(null);      // {rec, busy, error}
  const [deleting, setDeleting] = useState(null);
  const [details, setDetails] = useState(null);

  const load = useCallback(() => api.recordings()
    .then((body) => setState({ loading: false, error: null, items: body.items,
                               used: body.used_bytes, quota: body.quota_bytes }))
    .catch((error) => setState((s) => ({ ...s, loading: false, error: error.message }))), []);
  useEffect(() => { load(); }, [load]);

  const tracks = useMemo(() => state.items.map(toTrack), [state.items]);
  const total = state.items.reduce((a, r) => a + r.duration_ms, 0);
  const replace = (rec) => setState((s) => ({ ...s, items: s.items.map((r) => (r.id === rec.id ? rec : r)) }));

  const rename = async (name) => {
    setRenaming((r) => ({ ...r, busy: true, error: null }));
    try {
      replace(await api.editRecording(renaming.rec.id, { title: name }));
      setRenaming(null);
      toast("Renamed", "ok");
    } catch (error) {
      setRenaming((r) => ({ ...r, busy: false, error: error.message }));
    }
  };

  const switchVersion = async (rec) => {
    const next = rec.preferred === "cleaned" ? "original" : "cleaned";
    try {
      replace(await api.editRecording(rec.id, { preferred: next }));
      toast(`Now plays the ${next} version`, "ok");
    } catch (error) { toast(error.message, "warn"); }
  };

  const remove = async () => {
    const rec = deleting;
    setDeleting(null);
    try {
      await api.deleteRecording(rec.id);
      const freed = Object.values(rec.versions).reduce((a, f) => a + f.size, 0);
      setState((s) => ({ ...s, items: s.items.filter((r) => r.id !== rec.id),
                         used: Math.max(0, (s.used || 0) - freed) }));
      toast(`Deleted ${rec.title}`, "ok");
    } catch (error) { toast(error.message, "warn"); }
  };

  const play = (index) => playTracks(tracks, index, CONTEXT);

  return (
    <>
      <div className="row" style={{ paddingTop: 14 }}>
        <button className="btn ghost small" onClick={onBack}><ArrowLeft size={16} /> Back</button>
      </div>

      <div className="hero">
        <div className="hero-art rs-cover" aria-hidden="true"><AudioLines size={64} strokeWidth={1.6} /></div>
        <div className="hero-meta">
          <p className="eyebrow">Playlist</p>
          <h1>Recorded Songs</h1>
          <p className="hero-sub" style={{ marginTop: 8 }}>
            {state.items.length} {state.items.length === 1 ? "recording" : "recordings"}
            {total > 0 && ` · ${formatDuration(total)}`}
            {state.quota ? ` · ${formatBytes(state.used || 0)} of ${formatBytes(state.quota)} used` : ""}
          </p>
        </div>
      </div>

      {state.error && (
        <div className="notice warn">
          {state.error} <button className="btn ghost small" onClick={load}>Try again</button>
        </div>
      )}
      {state.loading && <Loading label="Loading your recordings" />}

      {!state.loading && !state.error && state.items.length === 0 && (
        <Empty icon={<Mic size={34} strokeWidth={1.8} />} title="No recordings yet"
               action={<button className="btn" onClick={() => onGo("record")}><Mic size={16} /> Record a song</button>}>
          Songs you record and save show up here.
        </Empty>
      )}

      {state.items.length > 0 && (
        <>
          <PlayBar tracks={tracks} context={CONTEXT} download={false}>
            <button className="btn ghost small" onClick={() => onGo("record")}><Mic size={16} /> Record</button>
          </PlayBar>
          <div className="tracks rs-list" style={{ "--acts": "44px" }}>
            {state.items.map((rec, index) => {
              const isCurrent = current?.id === `rec:${rec.id}`;
              return (
                <div key={rec.id} className={`trow playable ${isCurrent ? "current" : ""}`}
                     role="button" tabIndex={0} aria-label={`Play ${rec.title}`}
                     style={{ "--i": Math.min(index, 14) }}
                     onClick={(e) => { if (!e.target.closest("button")) play(index); }}
                     onKeyDown={(e) => {
                       if (e.target === e.currentTarget && (e.key === "Enter" || e.key === " ")) {
                         e.preventDefault(); play(index);
                       }
                     }}>
                  <span className="t-index">{isCurrent ? <Equalizer playing={playing} /> : index + 1}</span>
                  <span className="t-main">
                    <img className="t-art" src={recordingArt(rec)} alt="" />
                    <span className="t-text">
                      <span className="t-title" style={{ display: "block" }}>{rec.title}</span>
                      <span className="t-artist" style={{ display: "block" }}>
                        <span className={`rs-badge ${rec.preferred}`}>{label(rec.preferred)}</span>
                        {whenText(rec.recorded_at)}
                      </span>
                    </span>
                  </span>
                  <span className="t-genre">{label(rec.preferred)}</span>
                  <span className="t-extra" />
                  <span className="t-dur">{formatDuration(rec.duration_ms)}</span>
                  <span className="t-acts">
                    <button className="mini" onClick={() => setMenu(rec)} aria-label={`More options for ${rec.title}`}
                            title="More">
                      <MoreHorizontal size={18} />
                    </button>
                  </span>
                </div>
              );
            })}
          </div>
          <p className="rec-fine" style={{ marginTop: 18 }}>
            Recordings are private to your account. They can't be added to playlists, because playlists can be shared.
          </p>
        </>
      )}

      {menu && (
        <Menu rec={menu} onClose={() => setMenu(null)}
              onPlay={() => play(state.items.findIndex((r) => r.id === menu.id))}
              onRename={() => setRenaming({ rec: menu, busy: false, error: null })}
              onSwitch={() => switchVersion(menu)}
              onDetails={() => setDetails(menu)}
              onDelete={() => setDeleting(menu)} />
      )}
      {renaming && (
        <NameDialog title="Rename recording" initial={renaming.rec.title} placeholder="Recording name"
                    confirmLabel="Save" busy={renaming.busy} error={renaming.error}
                    onSubmit={rename} onCancel={() => setRenaming(null)} />
      )}
      {deleting && (
        <Confirm title={`Delete “${deleting.title}”?`}
                 body="The recording and every saved version of it will be removed from your account. This can't be undone."
                 confirmLabel="Delete" onConfirm={remove} onCancel={() => setDeleting(null)} />
      )}
      {details && <Details rec={details} onClose={() => setDetails(null)} />}
    </>
  );
}
