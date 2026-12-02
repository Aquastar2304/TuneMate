import { useDismiss } from "../navigation.js";
import { useEffect, useState } from "react";
import { createPortal } from "react-dom";
import { usePlayer } from "../player/PlayerProvider.jsx";
import { Play, Shuffle } from "lucide-react";
import { DownloadAllButton } from "./DownloadButton.jsx";

/* Small shared pieces: section headings, cards, tiles, empty states and
 * the confirm dialog. Kept together because none is big enough to earn
 * a file, and they are used by every screen.
 */

export function Section({ title, subtitle, onMore, moreLabel = "Show all",
                          children }) {
  return (
    <section className="section">
      <div className="section-head">
        <h2>{title}</h2>
        {subtitle && (
          <span style={{ color: "var(--dim)", fontSize: 13 }}>{subtitle}</span>
        )}
        {onMore && (
          <button className="more" onClick={onMore}>{moreLabel}</button>
        )}
      </div>
      {children}
    </section>
  );
}

export function Art({ url, alt = "", icon = "\u266B", className = "art" }) {
  if (url) {
    return <img className={className} src={url} alt={alt} loading="lazy" />;
  }
  return <span className={className} aria-hidden="true">{icon}</span>;
}

/* A square card: used for playlists, hobbies and categories. */
export function Card({ title, subtitle, cover, icon, onOpen, onPlay,
                       playLabel = "Play" }) {
  return (
    <div className="card">
      <button
        onClick={onOpen}
        style={{ all: "unset", cursor: "pointer", display: "contents" }}
        aria-label={`Open ${title}`}
      >
        <Art url={cover} icon={icon} alt="" />
        <span style={{ minWidth: 0 }}>
          <span className="ct" style={{ display: "block" }}>{title}</span>
          {subtitle && (
            <span className="cs" style={{ display: "block" }}>{subtitle}</span>
          )}
        </span>
      </button>
      {onPlay && (
        <button className="pop" onClick={onPlay} aria-label={playLabel}
                title={playLabel}>
          <Play size={20} fill="currentColor" />
        </button>
      )}
    </div>
  );
}

/* A wide, short tile for the "jump back in" row at the top of Home. */
export function Tile({ title, cover, icon, onClick }) {
  return (
    <button className="tile" onClick={onClick}>
      <Art url={cover} icon={icon} className={cover ? "" : "ph"} alt="" />
      <span className="tt">{title}</span>
    </button>
  );
}

export function Empty({ icon = "\u266B", title, children, action }) {
  return (
    <div className="empty">
      <div className="big" aria-hidden={icon?.type === "button" ? undefined : "true"}>{icon}</div>
      <h3 style={{ marginBottom: 8 }}>{title}</h3>
      {children && <p style={{ color: "var(--dim)" }}>{children}</p>}
      {action && <div style={{ marginTop: 18 }}>{action}</div>}
    </div>
  );
}

export function Loading({ label = "Loading" }) {
  return (
    <div style={{ padding: 40, textAlign: "center", color: "var(--muted)" }}>
      <div className="spinner" />
      <p style={{ marginTop: 12 }}>{label}</p>
    </div>
  );
}

export function Confirm({ title, body, confirmLabel = "Delete",
                          danger = true, onConfirm, onCancel }) {
  return (
    <Overlay onDismiss={onCancel}>
    <div className="scrim" role="dialog" aria-modal="true"
         onClick={(e) => { if (e.target === e.currentTarget) onCancel(); }}>
      <div className="modal">
        <h3>{title}</h3>
        <p style={{ color: "var(--muted)", marginTop: 8 }}>{body}</p>
        <div className="mfoot" style={{ marginTop: 22 }}>
          <button className="btn ghost small" onClick={onCancel}>Cancel</button>
          <button className={`btn small ${danger ? "danger" : ""}`}
                  onClick={onConfirm}>
            {confirmLabel}
          </button>
        </div>
      </div>
    </div>
    </Overlay>
  );
}

/* Every popup is drawn at the top of the page (a portal), not inside the
 * screen that opened it, so no scrolling or animated parent can clip or
 * shift it; and the page behind stays still while it is open. */
export function Overlay({ children, onDismiss = null }) {
  useEffect(() => {
    document.body.classList.add("modal-open");
    return () => document.body.classList.remove("modal-open");
  }, []);
  // Back (Android, the edge swipe, the browser) closes it with onDismiss;
  // without one, Back is used up here instead of leaving the screen.
  useDismiss(onDismiss);
  return createPortal(children, document.body);
}

/* Ask for a name: a new playlist, or renaming one. Same look as every
 * other dialog; an empty name is refused with a short note. */
export function NameDialog({ title, initial = "", placeholder = "My playlist",
                            confirmLabel = "Create", busy = false, error = null,
                            onSubmit, onCancel }) {
  const [value, setValue] = useState(initial);
  const [tried, setTried] = useState(false);
  const empty = !value.trim();
  const submit = (event) => {
    event.preventDefault();
    setTried(true);
    if (!empty) onSubmit(value.trim());
  };
  return (
    <Overlay onDismiss={onCancel}>
    <div className="scrim" role="dialog" aria-modal="true" aria-label={title}
         onClick={(e) => { if (e.target === e.currentTarget) onCancel(); }}>
      <form className="modal" onSubmit={submit} noValidate>
        <h3>{title}</h3>
        <div className="mbody">
          <input className={`field ${tried && empty ? "invalid" : ""}`} value={value}
                 maxLength={120} autoFocus placeholder={placeholder} aria-label="Name"
                 onChange={(e) => setValue(e.target.value)} />
          {tried && empty && <small className="field-error">Give it a name</small>}
          {error && <div className="notice warn">{error}</div>}
        </div>
        <div className="mfoot">
          <button type="button" className="btn ghost small" onClick={onCancel}>Cancel</button>
          <button className="btn small" disabled={busy}>{busy ? "Saving…" : confirmLabel}</button>
        </div>
      </form>
    </div>
    </Overlay>
  );
}

/* Play all / Shuffle, the pair that heads every collection. */
export function PlayBar({ tracks, context, children, download = true }) {
  const { playTracks, toggleShuffle, shuffle } = usePlayer();
  const playable = tracks.filter((t) => t.playable ?? t.audio_url);

  return (
    <div className="row" style={{ marginBottom: 22 }}>
      <button
        className="btn"
        disabled={!playable.length}
        onClick={() => playTracks(playable, 0, context)}
      >
        <Play size={16} fill="currentColor" /> Play all
      </button>
      <button
        className="btn ghost"
        disabled={!playable.length}
        onClick={() => {
          if (!shuffle) toggleShuffle();
          const order = [...playable];
          for (let i = order.length - 1; i > 0; i -= 1) {
            const j = Math.floor(Math.random() * (i + 1));
            [order[i], order[j]] = [order[j], order[i]];
          }
          playTracks(order, 0, context);
        }}
      >
        <Shuffle size={16} /> Shuffle
      </button>
      {download && <DownloadAllButton tracks={tracks} />}
      {children}
      {playable.length < tracks.length && (
        <span style={{ color: "var(--dim)", fontSize: 13 }}>
          {tracks.length - playable.length} of {tracks.length} have no audio yet
        </span>
      )}
    </div>
  );
}
