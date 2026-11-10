import { useRef, useState } from "react";
import { formatDuration } from "../api.js";
import { usePlayer } from "../player/PlayerProvider.jsx";

/* A list of tracks, used by every screen that shows songs.
 *
 * A row whose track has no audio is dimmed, labelled, and has no play
 * control: 63% of the catalogue carries audio features but no audio, and
 * such a row must never look playable.
 *
 * With onReorder, rows can be dragged by their handle. That uses pointer
 * events rather than the HTML drag-and-drop API, because the latter does
 * nothing on a phone, and the list is previewed in its new order while
 * the row is held, so the listener sees where it will land.
 *
 * With readOnly (a shared playlist seen by someone else), the like and
 * add buttons are left out: there may be no account to save them to.
 */

function shortDate(value) {
  if (!value) return "";
  const date = new Date(value.replace(" ", "T") + "Z");
  if (Number.isNaN(date.getTime())) return "";
  return date.toLocaleDateString(undefined,
    { day: "numeric", month: "short", year: "numeric" });
}

function moved(list, from, to) {
  const next = [...list];
  const [item] = next.splice(from, 1);
  next.splice(to, 0, item);
  return next;
}

export default function TrackList({
  tracks, context = null, extraColumn = null,
  onAddTo = null, onRemove = null, onReorder = null,
  readOnly = false, startIndex = 0,
}) {
  const { track: current, playing, playTracks, isLiked, toggleLike } =
    usePlayer();
  const listRef = useRef(null);
  // {from, to}: the row being held, and the slot it would drop into.
  const [drag, setDrag] = useState(null);

  if (!tracks.length) return null;

  const shown = drag ? moved(tracks, drag.from, drag.to) : tracks;
  const reorderable = Boolean(onReorder);
  // One width for the whole list, from how many buttons a row carries,
  // so the duration never sits under them and every row lines up.
  const buttons = 1 + (readOnly ? 0 : 1) + (onAddTo && !readOnly ? 1 : 0)
    + (onRemove ? 1 : 0);
  const actionsWidth = buttons * 32 + (buttons - 1) * 6 + 8;

  const extraLabel = extraColumn === "liked_at" ? "Date added"
    : extraColumn === "added_at" ? "Added"
    : extraColumn === "played_at" ? "Last played" : "";

  /* -------------------------------------------------------- dragging */
  // The drop slot is the number of other rows whose middle is above the
  // pointer. Measured against the rows as currently previewed, this is
  // stable: the held row never flickers between two slots.
  const slotFor = (clientY) => {
    const rows = [...listRef.current.querySelectorAll(".trow")]
      .filter((row) => !row.classList.contains("dragging"));
    return rows.filter((row) => {
      const box = row.getBoundingClientRect();
      return box.top + box.height / 2 < clientY;
    }).length;
  };

  // The move and release are heard on the window, not on the handle.
  // Previewing the new order moves the held row within the page, and
  // moving an element drops its pointer capture, so a handle-only
  // listener lost the release and the drop never happened.
  const startDrag = (index) => (event) => {
    event.preventDefault();
    let state = { from: index, to: index };
    setDrag(state);
    document.body.classList.add("is-dragging");

    const onMove = (e) => {
      const to = slotFor(e.clientY);
      if (to !== state.to) {
        state = { ...state, to };
        setDrag(state);
      }
    };
    const finish = (commit) => {
      window.removeEventListener("pointermove", onMove);
      window.removeEventListener("pointerup", onUp);
      window.removeEventListener("pointercancel", onCancel);
      document.body.classList.remove("is-dragging");
      setDrag(null);
      if (commit && state.from !== state.to) {
        onReorder(moved(tracks, state.from, state.to).map((t) => t.id));
      }
    };
    const onUp = () => finish(true);
    const onCancel = () => finish(false);

    window.addEventListener("pointermove", onMove);
    window.addEventListener("pointerup", onUp);
    window.addEventListener("pointercancel", onCancel);
  };

  // A tap anywhere on a row plays it, as in any music app. Taps on a
  // button inside the row (like, add, remove, the drag handle) are left
  // to that button.
  const playRow = (item, index) => (event) => {
    if (event.target.closest("button, a, input")) return;
    if (!(item.playable ?? Boolean(item.audio_url))) return;
    playTracks(tracks, index, context);
  };

  const rowKey = (item, index) => (event) => {
    if (event.target !== event.currentTarget) return;
    if (event.key === "Enter" || event.key === " ") {
      event.preventDefault();
      playRow(item, index)(event);
    }
  };

  const nudge = (index) => (event) => {
    // Keyboard reordering, so the feature is not mouse-only.
    if (event.key !== "ArrowUp" && event.key !== "ArrowDown") return;
    event.preventDefault();
    const to = event.key === "ArrowUp" ? index - 1 : index + 1;
    if (to < 0 || to >= tracks.length) return;
    onReorder(moved(tracks, index, to).map((t) => t.id));
  };

  return (
    <div className={`tracks ${reorderable ? "reorderable" : ""}`} ref={listRef}
         style={{ "--acts": `${actionsWidth}px` }}>
      <div className="tracks-head" aria-hidden="true">
        <span style={{ textAlign: "right" }}>#</span>
        <span>Title</span>
        <span>Genre</span>
        <span>{extraLabel}</span>
        <span style={{ textAlign: "right" }}>Time</span>
        <span />
      </div>

      {shown.map((item, index) => {
        const isCurrent = current && current.id === item.id;
        const liked = isLiked(item.id);
        const playable = item.playable ?? Boolean(item.audio_url);
        const held = drag && item.id === tracks[drag.from].id;
        // Play from the real list, not the drag preview.
        const realIndex = tracks.findIndex((t) => t.id === item.id);

        return (
          <div
            key={item.id}
            className={`trow ${isCurrent ? "current" : ""} ${playable ? "playable" : "silent"} ${held ? "dragging" : ""}`}
            onClick={playRow(item, realIndex)}
            onKeyDown={rowKey(item, realIndex)}
            role={playable ? "button" : undefined}
            tabIndex={playable ? 0 : undefined}
            aria-label={playable ? `Play ${item.title} by ${item.artist}` : undefined}
          >
            <span className="t-index">
              {reorderable ? (
                <>
                  <span className="t-num">
                    {isCurrent && playing ? "▶" : startIndex + index + 1}
                  </span>
                  <button
                    className="grip"
                    aria-label={`Drag to move ${item.title}, or use the up and down arrow keys`}
                    title="Drag to reorder"
                    onPointerDown={startDrag(realIndex)}
                    onKeyDown={nudge(realIndex)}
                  >
                    &#10303;
                  </button>
                </>
              ) : (isCurrent && playing ? "▶" : startIndex + index + 1)}
            </span>

            <span className="t-main">
              {item.cover_url
                ? <img className="t-art" src={item.cover_url} alt="" loading="lazy" draggable="false" />
                : <span className="t-art" aria-hidden="true" />}
              <span className="t-text">
                <span className="t-title" style={{ display: "block" }}>
                  {item.title}
                </span>
                <span className="t-artist" style={{ display: "block" }}>
                  {item.artist}
                </span>
              </span>
            </span>

            <span className="t-genre">{item.genre || "—"}</span>
            <span className="t-extra">
              {extraColumn ? shortDate(item[extraColumn]) : ""}
            </span>
            <span className="t-dur">{formatDuration(item.duration_ms)}</span>

            <span className="t-acts">
              {!playable && (
                <span className="unavailable only-wide">No audio</span>
              )}
              {playable && (
                <button
                  className="mini row-play"
                  onClick={() => playTracks(tracks, realIndex, context)}
                  aria-label={`Play ${item.title}`}
                  title="Play"
                >
                  &#9654;
                </button>
              )}
              {!readOnly && (
                <button
                  className={`mini ${liked ? "on" : ""}`}
                  onClick={() => toggleLike(item.id)}
                  aria-pressed={liked}
                  aria-label={liked ? `Unlike ${item.title}` : `Like ${item.title}`}
                  title={liked ? "Remove from Liked Songs" : "Add to Liked Songs"}
                >
                  {liked ? "♥" : "♡"}
                </button>
              )}
              {onAddTo && !readOnly && (
                <button
                  className="mini only-wide"
                  onClick={() => onAddTo(item)}
                  aria-label={`Add ${item.title} to a playlist`}
                  title="Add to playlist"
                >
                  &#43;
                </button>
              )}
              {onRemove && (
                <button
                  className="mini only-wide"
                  onClick={() => onRemove(item)}
                  aria-label={`Remove ${item.title}`}
                  title="Remove from this playlist"
                >
                  &#8722;
                </button>
              )}
            </span>
          </div>
        );
      })}
    </div>
  );
}
