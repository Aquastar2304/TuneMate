import { nativePlayer } from "./native.js";
import { createListeningTracker } from "./listening.js";
import { moved } from "../useDragReorder.js";
import {
  createContext, useCallback, useContext, useEffect, useMemo, useRef, useState,
} from "react";
import { api } from "../api.js";
import { downloads, useSavedIds } from "../offline/downloads.js";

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
  // Sleep timer: {mode: "minutes", endsAt, minutes} | {mode: "track"} | null
  const [sleep, setSleep] = useState(null);
  const [sleepLeft, setSleepLeft] = useState(null);       // seconds

  const track = cursor >= 0 && order[cursor] !== undefined
    ? queue[order[cursor]] || null
    : null;
  /* A downloaded song plays from its saved file, with no network.
   * Decided once per track, when it starts: downloading or removing the
   * song that is playing must not restart it. */
  const savedIds = useSavedIds();
  const plan = useRef({ id: null, local: false });
  if (track && plan.current.id !== track.id) {
    plan.current = { id: track.id, local: savedIds.has(track.id) };
  }
  const playLocal = Boolean(track) && plan.current.id === track.id && plan.current.local;
  const [localFile, setLocalFile] = useState({ id: null, url: null, failed: false });
  useEffect(() => {
    if (!playLocal) return undefined;
    let live = true;
    let url = null;
    downloads.audioUrl(track.id)
      .then((made) => {
        if (!live) { if (made) URL.revokeObjectURL(made); return; }
        url = made;
        setLocalFile({ id: track.id, url: made, failed: !made });
      })
      .catch(() => { if (live) setLocalFile({ id: track.id, url: null, failed: true }); });
    return () => { live = false; if (url) URL.revokeObjectURL(url); };
  }, [track?.id, playLocal]);    // eslint-disable-line react-hooks/exhaustive-deps
  let source = track?.audio_url || null;
  if (playLocal) {
    // Until the file is open there is no source; if it can't be read, the
    // song streams as before.
    source = localFile.id !== track.id ? null
      : localFile.url || (localFile.failed ? track.audio_url || null : null);
  }

  /* ------------------------------------------------ listening history */
  // What was really heard, sent in batches (player/listening.js). Made
  // once; it outlives renders like the <audio> element does.
  const listeningRef = useRef(null);
  if (!listeningRef.current) {
    listeningRef.current = createListeningTracker({
      send: (events, options) => api.sendListening(events, options),
    });
  }
  const listening = listeningRef.current;
  useEffect(() => {
    listening.flush();                       // anything left from last time
    const every = setInterval(() => listening.flush(), 60000);
    // Hidden is not closed: on a phone the screen goes off while music
    // keeps playing, so only send what is already finished.
    const onHidden = () => {
      if (document.visibilityState === "hidden") listening.flush({ keepalive: true });
    };
    // The page really closing ends the current play.
    const onLeave = () => { listening.stop(); listening.flush({ keepalive: true }); };
    const onOnline = () => listening.flush();
    document.addEventListener("visibilitychange", onHidden);
    window.addEventListener("pagehide", onLeave);
    window.addEventListener("online", onOnline);
    return () => {
      clearInterval(every);
      document.removeEventListener("visibilitychange", onHidden);
      window.removeEventListener("pagehide", onLeave);
      window.removeEventListener("online", onOnline);
      // Signing out unmounts the player: close the play. It stays queued
      // under this account and is sent the next time they sign in.
      listening.stop();
    };
  }, [listening]);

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

  // The playlist being played was rearranged: the queue takes the new
  // order, and the song playing now carries on from its new place.
  const followReorder = useCallback((meta, tracks) => {
    if (!context || !meta || context.kind !== meta.kind || context.id !== meta.id) return;
    if (shuffle) return;                       // shuffled order ignores it anyway
    const list = (tracks || []).filter((t) => t.audio_url);
    const playingId = queue[order[cursor]]?.id;
    const at = list.findIndex((t) => t.id === playingId);
    setQueue(list);
    setOrder(list.map((_, i) => i));
    setCursor(at >= 0 ? at : 0);
  }, [context, shuffle, queue, order, cursor]);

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
    audio.currentTime = seconds;          // Jamendo and Audius send Accept-Ranges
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

  // Rearranging "Up next". Positions are places in the play order; the
  // cursor follows the song that is playing, wherever it lands.
  const moveInQueue = useCallback((from, to) => {
    if (from === to) return;
    setOrder((o) => moved(o, from, to));
    setCursor((c) => {
      if (c === from) return to;
      if (from < c && to >= c) return c - 1;
      if (from > c && to <= c) return c + 1;
      return c;
    });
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

  /* ---------------------------------------------------- sleep timer */
  // What the volume should return to after a fade, read without making
  // the fade depend on every volume change.
  const levelRef = useRef(volume);
  useEffect(() => { levelRef.current = muted ? 0 : volume; }, [volume, muted]);

  // Fade over four seconds and then pause, rather than cutting the sound
  // dead: someone falling asleep should not be woken by the silence.
  const fadeOutAndPause = useCallback(() => new Promise((resolve) => {
    const audio = audioRef.current;
    if (!audio || audio.paused) { resolve(); return; }
    const start = audio.volume;
    const steps = 20;
    let step = 0;
    const timer = setInterval(() => {
      step += 1;
      audio.volume = Math.max(0, start * (1 - step / steps));
      if (step >= steps) {
        clearInterval(timer);
        audio.pause();
        audio.volume = levelRef.current;   // ready for the next play
        setPlaying(false);
        resolve();
      }
    }, 200);
  }), []);

  const setSleepTimer = useCallback((choice) => {
    if (!choice) { setSleep(null); setSleepLeft(null); return; }
    if (choice === "track") { setSleep({ mode: "track" }); setSleepLeft(null); return; }
    setSleep({ mode: "minutes", minutes: choice,
               endsAt: Date.now() + choice * 60 * 1000 });
  }, []);

  useEffect(() => {
    if (!sleep || sleep.mode !== "minutes") return undefined;
    let fading = false;
    const tick = () => {
      const left = Math.max(0, Math.round((sleep.endsAt - Date.now()) / 1000));
      setSleepLeft(left);
      if (left <= 0 && !fading) {
        fading = true;
        fadeOutAndPause().then(() => { setSleep(null); setSleepLeft(null); });
      }
    };
    tick();
    const timer = setInterval(tick, 1000);
    return () => clearInterval(timer);
  }, [sleep, fadeOutAndPause]);

  /* ------------------------------------------------------- keyboard */
  // The latest handlers, so the listener is bound once and never stale.
  const keys = useRef({});
  keys.current = { toggle, next, previous, seek, setMuted, muted,
                   hasAudio: Boolean(source) };

  useEffect(() => {
    const onKey = (event) => {
      if (event.defaultPrevented || event.ctrlKey || event.metaKey
          || event.altKey) return;
      // Typing a playlist name or a routine must never pause the music.
      const el = event.target;
      const tag = el && el.tagName;
      if (el && (el.isContentEditable || tag === "INPUT"
                 || tag === "TEXTAREA" || tag === "SELECT")) return;

      const k = keys.current;
      const audio = audioRef.current;
      if (!k.hasAudio || !audio) return;

      if (event.code === "Space") {
        event.preventDefault();             // and do not scroll the page
        k.toggle();
      } else if (event.key === "ArrowRight" && event.shiftKey) {
        event.preventDefault(); k.next();
      } else if (event.key === "ArrowLeft" && event.shiftKey) {
        event.preventDefault(); k.previous();
      } else if (event.key === "ArrowRight") {
        event.preventDefault();
        k.seek(Math.min(audio.duration || 0, audio.currentTime + 5));
      } else if (event.key === "ArrowLeft") {
        event.preventDefault();
        k.seek(Math.max(0, audio.currentTime - 5));
      } else if (event.key === "m" || event.key === "M") {
        k.setMuted(!k.muted);
      }
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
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
    // With "end of track" set, the track has to be allowed to end.
    if (audio) audio.loop = repeat === REPEAT.ONE && sleep?.mode !== "track";
  }, [repeat, sleep]);

  // Start the new track, and record the play once it is really playing.
  useEffect(() => {
    setPosition(0);
    setProblem(null);
    const audio = audioRef.current;
    if (!audio || !source) { listening.stop(); setPlaying(false); return; }
    // A recording the listener made isn't a catalogue song: it stays out of
    // listening history, recommendations and "recently played".
    const ownRecording = track?.kind === "recording";
    if (ownRecording) listening.stop();
    else {
      listening.begin(track, context);
      listening.flush();
    }

    audio.load();
    audio.play()
      .then(() => {
        setPlaying(true);
        if (track && !ownRecording) api.logPlay(track.id).catch(() => {});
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

  // Inside the Android app: the native service mirrors the play state, so
  // music keeps going in the background with notification controls.
  const native = useMemo(() => nativePlayer(), []);
  useEffect(() => {
    if (!native || !track) return;
    native.update({
      playing, title: track.title, artist: track.artist,
      cover: track.cover_url || null,
    });
  }, [native, track, playing]);

  // Presses on the notification, lock screen or headset.
  const remote = useRef({});
  remote.current = {
    toggle, next, previous,
    pause: () => { if (playing) toggle(); },
  };
  useEffect(() => {
    if (!native) return undefined;
    const listener = native.onRemote((action) => remote.current[action]?.());
    return () => { listener?.remove?.(); };
  }, [native]);

  const value = useMemo(() => ({
    track, queue, order, cursor, context,
    playing, position, duration, volume, muted, shuffle, repeat, problem,
    hasAudio: Boolean(source),
    playTracks, playNow, followReorder, addToQueue, jumpTo, moveInQueue, clear,
    toggle, next, previous, seek, setVolume,
    setMuted, toggleShuffle, cycleRepeat,
    isLiked, toggleLike, refreshLikes, likedCount: likedIds.size,
    sleep, sleepLeft, setSleepTimer,
    listening,
  }), [track, queue, order, cursor, context, playing, position, duration,
       volume, muted, shuffle, repeat, problem, source, playTracks, playNow,
       followReorder, addToQueue, jumpTo, moveInQueue, clear, toggle, next, previous, seek, setVolume,
       toggleShuffle, cycleRepeat, isLiked, toggleLike, refreshLikes,
       likedIds.size, sleep, sleepLeft, setSleepTimer]);

  return (
    <PlayerContext.Provider value={value}>
      {children}
      {/* Rendered once, outside the routed screens, so navigating
          never tears down the element that is making the sound. */}
      <audio
        ref={audioRef}
        src={source || undefined}
        preload="metadata"
        onTimeUpdate={(e) => {
          setPosition(e.target.currentTime);
          listening.progress(e.target.currentTime, !e.target.paused, e.target.duration);
        }}
        onLoadedMetadata={(e) => setDuration(e.target.duration || 0)}
        onPlay={() => setPlaying(true)}
        onPause={() => setPlaying(false)}
        onEnded={() => {
          listening.ended();
          if (sleep?.mode === "track") {     // the sleep timer wins
            setSleep(null);
            setPlaying(false);
            return;
          }
          // repeat-one is handled by the element loop flag.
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
