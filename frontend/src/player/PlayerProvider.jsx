import {
  createContext, useCallback, useContext, useEffect, useMemo, useRef, useState,
} from "react";
import { api } from "../api.js";

/* The playback engine.
 *
 * One <audio> element lives here, at the app root, and is never
 * unmounted. That is what lets sound continue while the listener moves
 * between pages: the routed screens come and go around it.
 *
 * Audio comes from track.audio_url, the track's own CDN address. It must
 * never point at /tracks/{id}/stream, which needs an Authorization
 * header that an <audio> element cannot send, and which answered 401 to
 * the browser while the interface pretended to play.
 *
 * Shuffle is a permutation of indices rather than a reshuffled list, so
 * turning it off restores the original order instead of inventing one.
 */

const PlayerContext = createContext(null);

export const REPEAT = { OFF: "off", ALL: "all", ONE: "one" };

function shuffled(count, firstIndex) {
  const rest = [];
  for (let i = 0; i < count; i += 1) if (i !== firstIndex) rest.push(i);
  for (let i = rest.length - 1; i > 0; i -= 1) {
    const j = Math.floor(Math.random() * (i + 1));
    [rest[i], rest[j]] = [rest[j], rest[i]];
  }
  // Whatever is playing stays first; the rest is scrambled behind it.
  return firstIndex >= 0 ? [firstIndex, ...rest] : rest;
}

export function PlayerProvider({ children, onAuthError }) {
  const audioRef = useRef(null);

  const [queue, setQueue] = useState([]);       // tracks, in the given order
  const [order, setOrder] = useState([]);       // indices into queue
  const [cursor, setCursor] = useState(-1);     // position within order
  const [context, setContext] = useState(null); // {kind, id, name, hobbyId}

  const [playing, setPlaying] = useState(false);
  const [position, setPosition] = useState(0);
  const [duration, setDuration] = useState(0);
  const [volume, setVolumeState] = useState(() => {
    const saved = Number(localStorage.getItem("tunemate.volume"));
    return Number.isFinite(saved) && saved > 0 ? Math.min(saved, 1) : 0.9;
  });
  const [muted, setMuted] = useState(false);
  const [shuffle, setShuffle] = useState(false);
  const [repeat, setRepeat] = useState(REPEAT.OFF);
  const [problem, setProblem] = useState(null);
  const [likedIds, setLikedIds] = useState(() => new Set());

  const track = cursor >= 0 && order[cursor] !== undefined
    ? queue[order[cursor]] || null
    : null;
  const source = track?.audio_url || null;

  /* ------------------------------------------------------ likes */
  const refreshLikes = useCallback(async () => {
    try {
      const rows = await api.likes();
      setLikedIds(new Set(rows.map((t) => t.id)));
    } catch (error) {
      if (error.status === 401) onAuthError?.();
    }
  }, [onAuthError]);

  const toggleLike = useCallback(async (trackId) => {
    // Optimistic: the heart must answer the tap at once, then reconcile.
    const wasLiked = likedIds.has(trackId);
    setLikedIds((previous) => {
      const next = new Set(previous);
      if (wasLiked) next.delete(trackId); else next.add(trackId);
      return next;
    });
    try {
      await (wasLiked ? api.unlike(trackId) : api.like(trackId));
    } catch (error) {
      setLikedIds((previous) => {               // put it back
        const next = new Set(previous);
        if (wasLiked) next.add(trackId); else next.delete(trackId);
        return next;
      });
      if (error.status === 401) onAuthError?.();
    }
  }, [likedIds, onAuthError]);

  const isLiked = useCallback((id) => likedIds.has(id), [likedIds]);

  /* ----------------------------------------------------- queueing */
  const playTracks = useCallback((tracks, startIndex = 0, meta = null) => {
    // An unplayable track must never enter the queue (section 8).
    const list = (tracks || []).filter((t) => t.audio_url);
    if (list.length === 0) {
      setProblem("Nothing here can be played yet");
      return;
    }
    const wanted = tracks?.[startIndex];
    const at = Math.max(
      0, wanted ? list.findIndex((t) => t.id === wanted.id) : 0);

    setQueue(list);
    setContext(meta);
    setOrder(shuffle ? shuffled(list.length, at) : list.map((_, i) => i));
    setCursor(shuffle ? 0 : at);
    setProblem(null);
  }, [shuffle]);

  const playNow = useCallback((oneTrack, meta = null) => {
    playTracks([oneTrack], 0, meta);
  }, [playTracks]);

  const addToQueue = useCallback((tracks) => {
    const list = (tracks || []).filter((t) => t.audio_url);
    if (!list.length) return;
    setQueue((previous) => {
      const existing = new Set(previous.map((t) => t.id));
      const fresh = list.filter((t) => !existing.has(t.id));
      if (!fresh.length) return previous;
      setOrder((o) => [...o, ...fresh.map((_, i) => previous.length + i)]);
      return [...previous, ...fresh];
    });
  }, []);

  /* ----------------------------------------------------- transport */
  const step = useCallback((offset) => {
    setCursor((current) => {
      const next = current + offset;
      if (next >= order.length) return repeat === REPEAT.ALL ? 0 : current;
      if (next < 0) return 0;
      return next;
    });
  }, [order.length, repeat]);

  const next = useCallback(() => step(1), [step]);

  const previous = useCallback(() => {
    const audio = audioRef.current;
    // Standard behaviour: restart the track unless we are near its start.
    if (audio && audio.currentTime > 3) {
      audio.currentTime = 0;
      setPosition(0);
      return;
    }
    step(-1);
  }, [step]);

  const toggle = useCallback(() => {
    const audio = audioRef.current;
    if (!audio || !source) return;
    if (audio.paused) {
      audio.play()
        .then(() => { setPlaying(true); setProblem(null); })
        .catch((error) => {
          setPlaying(false);
          if (!error || error.name !== "AbortError") {
            setProblem("Playback unavailable");
          }
        });
    } else {
      audio.pause();
      setPlaying(false);
    }
  }, [source]);

  const seek = useCallback((seconds) => {
    const audio = audioRef.current;
    if (!audio || !source) return;
    audio.currentTime = seconds;          // Jamendo sends Accept-Ranges
    setPosition(seconds);
  }, [source]);

  const setVolume = useCallback((value) => {
    setVolumeState(value);
    setMuted(value === 0);
    try { localStorage.setItem("tunemate.volume", String(value)); } catch {}
  }, []);

  const toggleShuffle = useCallback(() => {
    setShuffle((on) => {
      const next = !on;
      setOrder((currentOrder) => {
        const playingIndex = currentOrder[cursor];
        if (next) {
          setCursor(0);
          return shuffled(queue.length, playingIndex ?? -1);
        }
        // Back to catalogue order, keeping the current track under the
        // cursor so the music does not jump when shuffle goes off.
        setCursor(playingIndex ?? 0);
        return queue.map((_, i) => i);
      });
      return next;
    });
  }, [cursor, queue]);

  const cycleRepeat = useCallback(() => {
    setRepeat((mode) => (mode === REPEAT.OFF ? REPEAT.ALL
      : mode === REPEAT.ALL ? REPEAT.ONE : REPEAT.OFF));
  }, []);

  const jumpTo = useCallback((queueIndex) => {
    const at = order.indexOf(queueIndex);
    if (at >= 0) setCursor(at);
  }, [order]);

  const clear = useCallback(() => {
    audioRef.current?.pause();
    setQueue([]); setOrder([]); setCursor(-1);
    setPlaying(false); setContext(null); setProblem(null);
  }, []);

  /* -------------------------------------------- element side-effects */
  useEffect(() => {
    const audio = audioRef.current;
    if (audio) {
      audio.volume = muted ? 0 : volume;
      audio.muted = muted;
    }
  }, [volume, muted]);

  useEffect(() => {
    const audio = audioRef.current;
    if (audio) audio.loop = repeat === REPEAT.ONE;
  }, [repeat]);

  // Start the new track, and record the play once it is really playing.
  useEffect(() => {
    setPosition(0);
    setProblem(null);
    const audio = audioRef.current;
    if (!audio || !source) { setPlaying(false); return; }

    audio.load();
    audio.play()
      .then(() => {
        setPlaying(true);
        if (track) api.logPlay(track.id).catch(() => {});
      })
      .catch((error) => {
        setPlaying(false);
        if (error?.name === "NotAllowedError") {
          // Not a broken track: the browser is waiting for a gesture.
          setProblem("Press play to start");
        } else if (error && error.name !== "AbortError") {
          setProblem("Playback unavailable");
        }
      });
  }, [track?.id, source]);     // eslint-disable-line react-hooks/exhaustive-deps

  // Media Session, so phone lock screens and headset buttons work.
  useEffect(() => {
    if (!("mediaSession" in navigator) || !track) return;
    try {
      navigator.mediaSession.metadata = new window.MediaMetadata({
        title: track.title,
        artist: track.artist,
        album: track.genre || "TuneMate",
        artwork: track.cover_url
          ? [{ src: track.cover_url, sizes: "300x300", type: "image/jpeg" }]
          : [],
      });
    } catch { /* MediaMetadata is not everywhere */ }

    const bind = (action, handler) => {
      try { navigator.mediaSession.setActionHandler(action, handler); }
      catch { /* not every browser supports every action */ }
    };
    bind("play", toggle);
    bind("pause", toggle);
    bind("nexttrack", next);
    bind("previoustrack", previous);
  }, [track, toggle, next, previous]);

  const value = useMemo(() => ({
    track, queue, order, cursor, context,
    playing, position, duration, volume, muted, shuffle, repeat, problem,
    hasAudio: Boolean(source),
    playTracks, playNow, addToQueue, jumpTo, clear,
    toggle, next, previous, seek, setVolume,
    setMuted, toggleShuffle, cycleRepeat,
    isLiked, toggleLike, refreshLikes, likedCount: likedIds.size,
  }), [track, queue, order, cursor, context, playing, position, duration,
       volume, muted, shuffle, repeat, problem, source, playTracks, playNow,
       addToQueue, jumpTo, clear, toggle, next, previous, seek, setVolume,
       toggleShuffle, cycleRepeat, isLiked, toggleLike, refreshLikes,
       likedIds.size]);

  return (
    <PlayerContext.Provider value={value}>
      {children}
      {/* Rendered once, outside the routed screens, so navigating
          never tears down the element that is making the sound. */}
      <audio
        ref={audioRef}
        src={source || undefined}
        preload="metadata"
        onTimeUpdate={(e) => setPosition(e.target.currentTime)}
        onLoadedMetadata={(e) => setDuration(e.target.duration || 0)}
        onPlay={() => setPlaying(true)}
        onPause={() => setPlaying(false)}
        onEnded={() => {
          // repeat-one is handled by the element's own loop flag.
          if (repeat !== REPEAT.ONE) next();
        }}
        onError={() => {
          setPlaying(false);
          setProblem("Playback unavailable - skipping");
          next();
        }}
      />
    </PlayerContext.Provider>
  );
}

export function usePlayer() {
  const value = useContext(PlayerContext);
  if (!value) throw new Error("usePlayer must be used inside PlayerProvider");
  return value;
}
