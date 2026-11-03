import { useCallback, useEffect, useState } from "react";
import { ApiError, api, token } from "./api.js";
import Auth from "./screens/Auth.jsx";
import HobbyInput from "./screens/HobbyInput.jsx";
import Review from "./screens/Review.jsx";
import Home from "./screens/Home.jsx";
import Playlist from "./screens/Playlist.jsx";
import NowPlaying from "./screens/NowPlaying.jsx";
import { enableNotifications, notificationState, registerServiceWorker } from "./push.js";

// One component holds the view and the player. Section 8: plain React
// with fetch, no state library and no component framework - the project
// is marked on its NLP, not on its front-end architecture.

export default function App() {
  const [view, setView] = useState(token.get() ? "loading" : "auth");
  const [error, setError] = useState(null);
  const [busy, setBusy] = useState(false);
  const [offline, setOffline] = useState(!navigator.onLine);

  const [hobbies, setHobbies] = useState([]);
  const [playlists, setPlaylists] = useState([]);
  const [analysis, setAnalysis] = useState(null);
  const [rawText, setRawText] = useState("");
  const [playlist, setPlaylist] = useState(null);

  const [track, setTrack] = useState(null);
  const [queue, setQueue] = useState([]);
  const [pushState, setPushState] = useState(notificationState());

  // The service worker is what lets a notification arrive with the
  // browser closed, so it is registered as soon as there is a session.
  useEffect(() => {
    if (!token.get()) return;
    registerServiceWorker(token.get()).catch(() => {});
    const onMessage = (event) => {
      if (event.data?.type === "OPEN_PLAYLIST") openPlaylist(event.data.playlistId);
    };
    navigator.serviceWorker?.addEventListener("message", onMessage);
    return () => navigator.serviceWorker?.removeEventListener("message", onMessage);
  }, [view]);

  useEffect(() => {
    const online = () => setOffline(false);
    const down = () => setOffline(true);
    window.addEventListener("online", online);
    window.addEventListener("offline", down);
    return () => {
      window.removeEventListener("online", online);
      window.removeEventListener("offline", down);
    };
  }, []);

  const loadHome = useCallback(async () => {
    const [hobbyList, playlistList] = await Promise.all([
      api.hobbies(),
      api.playlists(),
    ]);
    setHobbies(hobbyList);
    setPlaylists(playlistList);
    setView(hobbyList.length ? "home" : "input");
  }, []);

  useEffect(() => {
    if (!token.get()) return;
    loadHome().catch((e) => {
      // An expired or rejected token should land on sign-in, not an error
      // screen the user cannot act on.
      if (e.status === 401) {
        token.clear();
        setView("auth");
      } else {
        setError(e.message);
        setView("input");
      }
    });
  }, [loadHome]);

  const signOut = () => {
    token.clear();
    setTrack(null);
    setHobbies([]);
    setPlaylists([]);
    setView("auth");
  };

  const authenticate = async (mode, form) => {
    setBusy(true);
    setError(null);
    try {
      const body =
        mode === "register"
          ? form
          : { email: form.email, password: form.password };
      const result = await (mode === "register" ? api.register(body) : api.login(body));
      token.set(result.access_token);
      await loadHome();
    } catch (e) {
      setError(e.message);
    } finally {
      setBusy(false);
    }
  };

  const analyze = async (text) => {
    setBusy(true);
    setError(null);
    setRawText(text);
    try {
      const result = await api.analyze(text);
      if (result.hobbies.length === 0) {
        // Keep their text, explain, show the example again.
        setError({
          kind: "empty",
          title: "We could not find any hobbies in that.",
          message:
            "Try naming the activity and when you do it, for example: " +
            "I go running early in the morning, and paint on Sunday afternoons.",
        });
        return;
      }
      setAnalysis(result);
      setView("review");
    } catch (e) {
      setError({
        kind: e.code === "OFFLINE" ? "offline" : "error",
        title: e.code === "TIMEOUT" ? "That took longer than usual." : "Analysis failed.",
        message: `${e.message} Your text is still here — try again.`,
      });
    } finally {
      setBusy(false);
    }
  };

  const confirm = async (edited, text) => {
    setBusy(true);
    setError(null);
    try {
      await api.confirm(edited, text);
      await loadHome();
    } catch (e) {
      setError(e.message);
    } finally {
      setBusy(false);
    }
  };

  const openPlaylist = async (id) => {
    setBusy(true);
    try {
      setPlaylist(await api.playlist(id));
      setView("playlist");
    } catch (e) {
      setError(e.message);
    } finally {
      setBusy(false);
    }
  };

  const refresh = async () => {
    setBusy(true);
    try {
      setPlaylist(await api.refreshPlaylist(playlist.id));
    } catch (e) {
      setError(e.message);
    } finally {
      setBusy(false);
    }
  };

  const play = (first, playable) => {
    setQueue(playable);
    setTrack(first);
  };

  const shuffle = (playable) => {
    const order = [...playable];
    for (let i = order.length - 1; i > 0; i -= 1) {
      const j = Math.floor(Math.random() * (i + 1));
      [order[i], order[j]] = [order[j], order[i]];
    }
    setQueue(order);
    setTrack(order[0]);
  };

  const screen = () => {
    if (view === "loading") {
      return (
        <div className="center">
          <div className="spinner" />
          Loading your hobbies…
        </div>
      );
    }
    if (view === "auth") {
      return <Auth busy={busy} error={typeof error === "string" ? error : null}
                   onSubmit={authenticate} />;
    }
    if (view === "review" && analysis) {
      return (
        <Review
          analysis={analysis}
          rawText={rawText}
          busy={busy}
          error={typeof error === "string" ? error : null}
          onBack={() => setView("input")}
          onConfirm={confirm}
        />
      );
    }
    if (view === "playlist" && playlist) {
      return (
        <Playlist
          playlist={playlist}
          current={track}
          playing={Boolean(track)}
          busy={busy || offline}
          onBack={() => setView("home")}
          onPlay={play}
          onShuffle={shuffle}
          onRefresh={refresh}
        />
      );
    }
    if (view === "home") {
      return (
        <Home
          hobbies={hobbies}
          playlists={playlists}
          offline={offline}
          onOpenPlaylist={openPlaylist}
          onAddMore={() => setView("input")}
          onSignOut={signOut}
          pushState={pushState}
          onEnableNotifications={async () => {
            const result = await enableNotifications(token.get());
            setPushState(result.ok ? "granted" : notificationState());
            if (!result.ok) setError(result.reason);
          }}
        />
      );
    }
    return (
      <HobbyInput
        initialText={rawText}
        busy={busy}
        error={typeof error === "object" ? error : null}
        onAnalyze={analyze}
        onSignOut={signOut}
      />
    );
  };

  const hobbyForPlaylist = playlist
    ? hobbies.find((h) => h.id === playlist.hobby_id)
    : null;

  return (
    <div className="app">
      {screen()}
      <NowPlaying
        track={track}
        queue={queue}
        hobbyId={hobbyForPlaylist ? hobbyForPlaylist.id : null}
        onChange={setTrack}
      />
    </div>
  );
}
