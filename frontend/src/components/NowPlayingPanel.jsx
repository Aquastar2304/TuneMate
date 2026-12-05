import { formatDuration } from "../api.js";
import { Music, X } from "lucide-react";
import { usePlayer } from "../player/PlayerProvider.jsx";
import { LikeButton } from "./Motion.jsx";
import { DownloadButton } from "./DownloadButton.jsx";
import { useSavedIds } from "../offline/downloads.js";

/* The optional right-hand column on wide screens.
 *
 * Everything shown here comes from the track row itself. There is no
 * artist biography, because the catalogue has no artist table and
 * writing one would mean inventing it.
 */
export default function NowPlayingPanel({ onClose }) {
  const { track, context, isLiked, toggleLike, queue, order, cursor } =
    usePlayer();
  const savedIds = useSavedIds();

  if (!track) return null;
  const liked = isLiked(track.id);
  const upNext = order.slice(cursor + 1, cursor + 4)
    .map((index) => queue[index]).filter(Boolean);

  return (
    <aside className="aside" aria-label="Now playing">
      <div className="ah">
        <h3 style={{ flex: 1 }}>Now playing</h3>
        <button className="mini" onClick={onClose}
                aria-label="Hide the now playing panel" title="Hide panel">
          <X size={16} />
        </button>
      </div>

      {track.cover_url
        ? <img className="big-art" src={track.cover_url}
               alt={`${track.title} cover art`} />
        : <span className="big-art" aria-hidden="true"><Music size={16} /></span>}

      <h2 style={{ fontSize: 19, marginBottom: 4 }}>{track.title}</h2>
      <p style={{ color: "var(--muted)", marginBottom: 14 }}>{track.artist}</p>

      {track.kind === "recording" ? (
        <p style={{ color: "var(--muted)", fontSize: 13, marginBottom: 18 }}>
          Your recording · {track.version === "original" ? "Original" : "Cleaned"} version
        </p>
      ) : (
        <div className="row" style={{ marginBottom: 18 }}>
          <LikeButton trackId={track.id} title={track.title} size={22} className="mini big" />
          <span style={{ color: "var(--muted)", fontSize: 13 }}>{liked ? "In Liked Songs" : "Add to Liked Songs"}</span>
        </div>
      )}
      {track.downloadable && (
        <div className="row" style={{ marginTop: -8, marginBottom: 18 }}>
          <DownloadButton track={track} size={20} className="mini big" />
          <span style={{ color: "var(--muted)", fontSize: 13 }}>
            {savedIds.has(track.id) ? "Downloaded" : "Download for offline"}
          </span>
        </div>
      )}

      <div className="fact">
        <span>Artist</span><span>{track.artist}</span>
      </div>
      {track.kind !== "recording" && (
        <div className="fact">
          <span>Genre</span><span>{track.genre || "Not tagged"}</span>
        </div>
      )}
      <div className="fact">
        <span>Length</span><span>{formatDuration(track.duration_ms)}</span>
      </div>
      {/* The credit the song's Creative Commons licence asks to be shown. */}
      {track.credit && (
        <div className="fact">
          <span>Credit</span>
          <span className="np-credit">{track.credit}</span>
        </div>
      )}
      {context?.name && (
        <div className="fact">
          <span>Playing from</span><span>{context.name}</span>
        </div>
      )}

      {upNext.length > 0 && (
        <>
          <h3 style={{ margin: "22px 0 10px", fontSize: 14 }}>Next up</h3>
          {upNext.map((item) => (
            <div key={item.id} className="qitem" style={{ cursor: "default" }}>
              {item.cover_url
                ? <img src={item.cover_url} alt="" loading="lazy" />
                : <span className="ph" aria-hidden="true" />}
              <span style={{ minWidth: 0 }}>
                <span className="qt" style={{ display: "block" }}>
                  {item.title}
                </span>
                <span className="qa" style={{ display: "block" }}>
                  {item.artist}
                </span>
              </span>
            </div>
          ))}
        </>
      )}
    </aside>
  );
}
