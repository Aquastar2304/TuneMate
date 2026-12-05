import { useState } from "react";
import { Heart } from "lucide-react";
import { usePlayer } from "../player/PlayerProvider.jsx";

/* Small animated pieces shared by every list and player.
 *
 * LikeButton  a heart that fills and pops when liked, as streaming apps do.
 * Equalizer   three bouncing bars shown beside the song that is playing,
 *             frozen when the music is paused.
 */

export function LikeButton({ trackId, title = "this song", size = 18,
                             className = "mini" }) {
  const { isLiked, toggleLike } = usePlayer();
  const liked = isLiked(trackId);
  // A fresh key replays the pop on every like, not just the first.
  const [burst, setBurst] = useState(0);
  // Only catalogue songs can be liked; a recording ("rec:12") is already the
  // listener's own, in Recorded Songs.
  if (typeof trackId !== "number") return null;

  const onClick = (event) => {
    event.stopPropagation();          // never also play the row
    if (!liked) setBurst((n) => n + 1);
    toggleLike(trackId);
  };

  return (
    <button
      className={`${className} like ${liked ? "on" : ""}`}
      onClick={onClick}
      aria-pressed={liked}
      aria-label={liked ? `Remove ${title} from Liked Songs` : `Add ${title} to Liked Songs`}
      title={liked ? "Remove from Liked Songs" : "Add to Liked Songs"}
    >
      <Heart
        key={burst}
        size={size}
        className={burst && liked ? "pop" : ""}
        fill={liked ? "currentColor" : "none"}
        strokeWidth={2}
      />
    </button>
  );
}

export function Equalizer({ playing }) {
  return (
    <span className={`eq ${playing ? "" : "paused"}`} aria-hidden="true">
      <i /><i /><i />
    </span>
  );
}
