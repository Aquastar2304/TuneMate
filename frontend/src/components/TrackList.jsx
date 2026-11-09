import { formatDuration } from "../api.js";
import { usePlayer } from "../player/PlayerProvider.jsx";

/* A list of tracks, used by every screen that shows songs.
 *
 * A row whose track has no audio is dimmed, labelled, and has no play
 * control: 63% of the catalogue carries audio features but no audio, and
 * section 3 is explicit that such a row must never look playable.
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
  onAddTo = null, onRemove = null, startIndex = 0,
}) {
  const { track: current, playing, playTracks, isLiked, toggleLike } =
    usePlayer();

  if (!tracks.length) return null;

  const extraLabel = extraColumn === "liked_at" ? "Date added"
    : extraColumn === "added_at" ? "Added"
    : extraColumn === "played_at" ? "Last played" : "";

  return (
    <div className="tracks">
      <div className="tracks-head" aria-hidden="true">
        <span style={{ textAlign: "right" }}>#</span>
        <span>Title</span>
        <span>Genre</span>
        <span>{extraLabel}</span>
        <span style={{ textAlign: "right" }}>Time</span>
        <span />
      </div>

      {tracks.map((item, index) => {
        const isCurrent = current && current.id === item.id;
        const liked = isLiked(item.id);
        const playable = item.playable ?? Boolean(item.audio_url);

        return (
          <div
            key={`${item.id}-${index}`}
            className={`trow ${isCurrent ? "current" : ""} ${playable ? "" : "silent"}`}
          >
            <span className="t-index">
              {isCurrent && playing ? "\u25B6" : startIndex + index + 1}
            </span>

            <span className="t-main">
              {item.cover_url
                ? <img className="t-art" src={item.cover_url} alt="" loading="lazy" />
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

            <span className="t-genre">{item.genre || "\u2014"}</span>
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
                  className="mini"
                  onClick={() => playTracks(tracks, index, context)}
                  aria-label={`Play ${item.title}`}
                  title="Play"
                >
                  &#9654;
                </button>
              )}
              <button
                className={`mini ${liked ? "on" : ""}`}
                onClick={() => toggleLike(item.id)}
                aria-pressed={liked}
                aria-label={liked ? `Unlike ${item.title}` : `Like ${item.title}`}
                title={liked ? "Remove from Liked Songs" : "Add to Liked Songs"}
              >
                {liked ? "\u2665" : "\u2661"}
              </button>
              {onAddTo && (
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
