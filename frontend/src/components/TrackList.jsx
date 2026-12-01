import { FALLBACK_COVER } from "../cover.js";
import { useRef } from "react";
import { moved, useDragReorder } from "../useDragReorder.js";
import { formatDuration } from "../api.js";
import { usePlayer } from "../player/PlayerProvider.jsx";
import { GripVertical, ListPlus, Minus, Play, ThumbsDown } from "lucide-react";
import { Equalizer, LikeButton } from "./Motion.jsx";
import { DownloadButton } from "./DownloadButton.jsx";
import { useSavedIds } from "../offline/downloads.js";
import { ArrowDownToLine } from "lucide-react";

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

export default function TrackList({
  tracks, context = null, extraColumn = null,
  onAddTo = null, onRemove = null, onReorder = null,
  readOnly = false, startIndex = 0,
  removeTitle = "Remove from this playlist", removeAlways = false,
  noteFor = null, onNotForMe = null,
}) {
  const { track: current, playing, playTracks } = usePlayer();
  const savedIds = useSavedIds();
  const listRef = useRef(null);
  // {from, to} while a row is held: by its handle, or on a phone by a long
  // press anywhere on the row (useDragReorder.js).
  const { drag, handleProps, rowProps, wasDragged } = useDragReorder({
    listRef, rowSelector: ".trow",
    onDrop: (from, to) => onReorder?.(moved(tracks, from, to).map((t) => t.id)),
  });

  if (!tracks.length) return null;

  const shown = drag ? moved(tracks, drag.from, drag.to) : tracks;
  const reorderable = Boolean(onReorder);
  // One width for the whole list, from how many buttons a row carries,
  // so the duration never sits under them and every row lines up.
  const canDownload = !readOnly && tracks.some((t) => t.downloadable);
  const buttons = 1 + (readOnly ? 0 : 1) + (onAddTo && !readOnly ? 1 : 0)
    + (onRemove ? 1 : 0) + (canDownload ? 1 : 0) + (onNotForMe ? 1 : 0);
  const actionsWidth = buttons * 32 + (buttons - 1) * 6 + 8;

  const extraLabel = extraColumn === "liked_at" ? "Date added"
    : extraColumn === "added_at" ? "Added"
    : extraColumn === "played_at" ? "Last played" : "";

  // A tap anywhere on a row plays it, as in any music app. Taps on a
  // button inside the row (like, add, remove, the drag handle) are left
  // to that button.
  const playRow = (item, index) => (event) => {
    if (event.target.closest("button, a, input")) return;
    if (wasDragged()) return;            // the release of a drag, not a tap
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
            {...(reorderable ? rowProps(realIndex) : {})}
            role={playable ? "button" : undefined}
            tabIndex={playable ? 0 : undefined}
            aria-label={playable ? `Play ${item.title} by ${item.artist}` : undefined}
            style={{ "--i": Math.min(index, 14) }}
          >
            <span className="t-index">
              {reorderable ? (
                <>
                  <span className="t-num">
                    {isCurrent ? <Equalizer playing={playing} /> : startIndex + index + 1}
                  </span>
                  <button
                    className="grip"
                    aria-label={`Drag to move ${item.title}, or use the up and down arrow keys`}
                    title="Drag to reorder"
                    {...handleProps(realIndex)}
                    onKeyDown={nudge(realIndex)}
                  >
                    <GripVertical size={16} />
                  </button>
                </>
              ) : (isCurrent ? <Equalizer playing={playing} /> : startIndex + index + 1)}
            </span>

            <span className="t-main">
              <img className="t-art" src={item.cover_url || FALLBACK_COVER}
                   alt="" loading="lazy" draggable="false" />
              <span className="t-text">
                <span className="t-title" style={{ display: "block" }}>
                  {item.title}
                </span>
                <span className="t-artist" style={{ display: "block" }}>
                  {savedIds.has(item.id) && (
                    <span className="t-saved" title="Downloaded" aria-label="Downloaded">
                      <ArrowDownToLine size={11} strokeWidth={3} />
                    </span>
                  )}
                  {item.artist}
                </span>
                {noteFor && (() => {
                  // Why this song is here (Made Just For You): tap for the details.
                  const note = noteFor(item);
                  return note ? (
                    <button className="t-reason" onClick={note.onClick}
                            aria-label={`${note.text}. Why this song?`}>
                      {note.text}
                    </button>
                  ) : null;
                })()}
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
                  <Play size={15} fill="currentColor" />
                </button>
              )}
              {!readOnly && <LikeButton trackId={item.id} title={item.title} />}
              {canDownload && (
                <span className="only-wide dl-slot"><DownloadButton track={item} size={17} /></span>
              )}
              {onNotForMe && (
                <button className="mini" onClick={() => onNotForMe(item)}
                        aria-label={`Not for me: ${item.title}`} title="Not for me">
                  <ThumbsDown size={16} />
                </button>
              )}
              {onAddTo && !readOnly && (
                <button
                  className="mini only-wide"
                  onClick={() => onAddTo(item)}
                  aria-label={`Add ${item.title} to a playlist`}
                  title="Add to playlist"
                >
                  <ListPlus size={18} />
                </button>
              )}
              {onRemove && (
                <button
                  className={removeAlways ? "mini" : "mini only-wide"}
                  onClick={() => onRemove(item)}
                  aria-label={`${removeTitle}: ${item.title}`}
                  title={removeTitle}
                >
                  <Minus size={18} />
                </button>
              )}
            </span>
          </div>
        );
      })}
    </div>
  );
}
