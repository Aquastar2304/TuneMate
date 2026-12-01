import { useCallback, useEffect, useRef, useState } from "react";
import Logo from "./components/Logo.jsx";
import useEdgeSwipe from "./useEdgeSwipe.js";
import {
  nativePermission, nativeReminders, onReminderOpened, scheduleHobbyReminders,
} from "./reminders.js";
import { SESSION_ENDED, api, token, waitForServer } from "./api.js";

import { PlayerProvider, usePlayer } from "./player/PlayerProvider.jsx";
import Sidebar, { TabBar } from "./components/Sidebar.jsx";
import Player from "./components/Player.jsx";
import NowPlayingPanel from "./components/NowPlayingPanel.jsx";
import SearchBar from "./components/SearchBar.jsx";
import AddToPlaylist from "./components/AddToPlaylist.jsx";
import { Loading, NameDialog, Overlay } from "./components/Bits.jsx";
import { Bell } from "lucide-react";

import Auth from "./screens/Auth.jsx";
import HobbyInput from "./screens/HobbyInput.jsx";
import Review from "./screens/Review.jsx";
import Home from "./screens/Home.jsx";
import SearchResults from "./screens/Search.jsx";
import Browse from "./screens/Browse.jsx";
import MoodView from "./screens/MoodView.jsx";
import Recommendations from "./screens/Recommendations.jsx";
import HobbyPlaylist from "./screens/HobbyPlaylist.jsx";
import Library from "./screens/Library.jsx";
import LikedSongs from "./screens/LikedSongs.jsx";
import UserPlaylist from "./screens/UserPlaylist.jsx";
import SharedPlaylist from "./screens/SharedPlaylist.jsx";
import Profile, { ProfileMenu } from "./screens/Profile.jsx";
import Onboarding from "./screens/Onboarding.jsx";
import Regional from "./screens/Regional.jsx";
import Downloads from "./screens/Downloads.jsx";
import Mix from "./screens/Mix.jsx";
import Insights from "./screens/Insights.jsx";
import { downloads, useDownloadCount } from "./offline/downloads.js";
import { tokenOwner } from "./player/listening.js";
import { WifiOff } from "lucide-react";
import FullPlayer from "./components/FullPlayer.jsx";

import {
  disableNotifications, enableNotifications, notificationState, registerServiceWorker,
  reminderStatus,
} from "./push.js";

/* The shell.
 *
 * Routing is a hash, parsed into {name, id, extra}. A hash needs no
 * server rewrite rule, so Cloudflare Pages keeps serving the same single
 * file and the deployment configuration is untouched.
 *
 * The player sits outside the routed area, inside PlayerProvider, which
 * is what lets the music keep going while pages change.
 */

function parseHash() {
  const raw = window.location.hash.replace(/^#\/?/, "");
  if (!raw) return { name: "home" };
  const [name, id, extra] = raw.split("/").map(decodeURIComponent);
  const numeric = Number(id);
  return {
    name,
    id: id !== undefined && id !== "" && !Number.isNaN(numeric)
      ? numeric : id,
    extra,
  };
}

// The screen to come back to: when Android closes the app in the
// background and it is opened again, it starts on the last screen used
// rather than Home. Shared links and the sign-in flow are not remembered.
const LAST_ROUTE = "tm-last-route";
const rememberable = (hash) => hash && hash !== "#/" && !hash.startsWith("#/shared/");

function restoreLastRoute() {
  try {
    const saved = localStorage.getItem(LAST_ROUTE);
    if ((!window.location.hash || window.location.hash === "#/") && rememberable(saved)) {
      window.history.replaceState(null, "", saved);
    }
  } catch { /* storage blocked: start on Home */ }
}

// Where we are in this session's history: each entry carries its index in
// history.state, stamped when it is first visited, whatever opened it (tab
// bar links, buttons, notifications). Back then knows exactly whether
// there is a previous screen, and the phone's Back, the edge swipe and the
// in-app Back buttons all walk the same real history.
function stampHistory() {
  const state = window.history.state;
  if (state && typeof state.idx === "number") return state.idx;
  let last = 0;
  try { last = Number(sessionStorage.getItem("tm-last-idx") || -1); } catch { last = -1; }
  const idx = last + 1;
  window.history.replaceState({ ...(state || {}), idx }, "");
  return idx;
}

function useHashRoute() {
  const [route, setRoute] = useState(() => { restoreLastRoute(); return parseHash(); });
  const idx = useRef(0);

  useEffect(() => {
    // The entry we started on is the bottom of this session's history.
    if (!(window.history.state && typeof window.history.state.idx === "number")) {
      window.history.replaceState({ ...(window.history.state || {}), idx: 0 }, "");
    }
    idx.current = window.history.state.idx;
    try { sessionStorage.setItem("tm-last-idx", String(idx.current)); } catch { /* blocked */ }

    const onChange = () => {
      idx.current = stampHistory();
      try { sessionStorage.setItem("tm-last-idx", String(idx.current)); } catch { /* blocked */ }
      setRoute(parseHash());
      try {
        const hash = window.location.hash;
        if (rememberable(hash)) localStorage.setItem(LAST_ROUTE, hash);
        else localStorage.removeItem(LAST_ROUTE);
      } catch { /* storage blocked */ }
    };
    window.addEventListener("hashchange", onChange);
    return () => window.removeEventListener("hashchange", onChange);
  }, []);

  const go = useCallback((name, id, extra) => {
    const parts = [name];
    if (id !== undefined && id !== null) parts.push(encodeURIComponent(id));
    if (extra !== undefined && extra !== null) {
      parts.push(encodeURIComponent(extra));
    }
    window.location.hash = "#/" + parts.join("/");
  }, []);

  // Back one screen. Returns false when there is nowhere to go back to.
  const back = useCallback((fallback = "home") => {
    if (idx.current > 0) {
      window.history.back();
      return true;
    }
    const here = parseHash().name;
    if (here === fallback) return false;
    // Opened straight onto this screen (a link, a restore): replace, so
    // Back from the fallback does not bounce back here.
    window.location.replace("#/" + fallback);
    return true;
  }, []);

  return [route, go, back];
}

/* ------------------------------------------------------- signed in */
function Workspace({ onSignOut }) {
  const [route, go, back] = useHashRoute();
  // Swipe in from the left edge: back to the previous screen.
  const swipeBack = useCallback(() => { back("home"); }, [back]);
  useEdgeSwipe(swipeBack);

  // The phone's Back button and back gesture (Android app). The app decides,
  // from its own history: close an open popup, else go back a screen, else
  // (on Home with nothing behind) leave the app running in the background,
  // as music apps do.
  useEffect(() => {
    const cap = window.Capacitor;
    if (!cap?.addListener || !cap?.Plugins?.App) return undefined;
    const listener = cap.addListener("App", "backButton", () => {
      const scrim = document.querySelector(".scrim");
      if (scrim) {
        scrim.dispatchEvent(new MouseEvent("click", { bubbles: true }));
        return;
      }
      if (!back("home")) cap.nativePromise("App", "minimizeApp").catch(() => {});
    });
    return () => listener?.remove?.();
  }, [back]);
  const { track, refreshLikes, playTracks, listening } = usePlayer();
  const online = useOnline();

  const [user, setUser] = useState(null);
  const [hobbies, setHobbies] = useState([]);
  const [hobbyPlaylists, setHobbyPlaylists] = useState([]);
  const [myPlaylists, setMyPlaylists] = useState([]);
  const [loaded, setLoaded] = useState(false);

  const [analysis, setAnalysis] = useState(null);
  const [rawText, setRawText] = useState("");
  const [openHobbyPlaylist, setOpenHobbyPlaylist] = useState(null);
  const [openHobby, setOpenHobby] = useState(null);

  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState(null);
  const [panelOpen, setPanelOpen] = useState(true);
  const [fullOpen, setFullOpen] = useState(false);
  const [adding, setAdding] = useState(null);     // track pending "add to"
  const [pushState, setPushState] = useState(notificationState());
  // A short message that appears above the player and goes away by itself,
  // for news that needs no action: a setting turned on, a permission refused.
  const [toast, setToast] = useState(null);
  const toastTimer = useRef(null);
  const showToast = useCallback((message, kind = "info") => {
    clearTimeout(toastTimer.current);
    setToast({ message, kind, id: Date.now() });
    toastTimer.current = setTimeout(() => setToast(null), 4500);
  }, []);
  useEffect(() => () => clearTimeout(toastTimer.current), []);

  /* ------------------------------------------------------- loading */
  const reloadLibrary = useCallback(async () => {
    try {
      setMyPlaylists(await api.myPlaylists());
    } catch (error) {
      if (error.status === 401) onSignOut();
    }
  }, [onSignOut]);

  const reloadHobbies = useCallback(async () => {
    const [hobbyList, playlistList] = await Promise.all([
      api.hobbies(), api.playlists(),
    ]);
    setHobbies(hobbyList);
    setHobbyPlaylists(playlistList);
  }, []);

  useEffect(() => {
    let cancelled = false;
    (async () => {
      try {
        const me = await api.me();
        await reloadHobbies();
        if (cancelled) return;
        setUser(me);
        await Promise.all([reloadLibrary(), refreshLikes()]);
      } catch (error) {
        // A token for an account the server no longer has is not an
        // error the listener can act on, so end the session and say why.
        if (error.status === 401 || SESSION_ENDED.has(error.code)) {
          onSignOut("Your session ended. Please sign in again.");
          return;
        }
        setProblem(error.message);
      } finally {
        if (!cancelled) setLoaded(true);
      }
    })();
    return () => { cancelled = true; };
  }, [reloadHobbies, reloadLibrary, refreshLikes, onSignOut]);

  // The service worker is what lets a reminder arrive with the browser
  // closed, so it is registered as soon as there is a session.
  useEffect(() => {
    registerServiceWorker(token.get()).catch(() => {});
    const onMessage = (event) => {
      if (event.data && event.data.type === "OPEN_PLAYLIST") {
        go("hobby", event.data.playlistId);
      }
    };
    navigator.serviceWorker?.addEventListener("message", onMessage);
    return () =>
      navigator.serviceWorker?.removeEventListener("message", onMessage);
  }, [go]);

  // First open after sign-up: ask once about reminders, then never again;
  // they can still be turned on from Profile.
  const [askNotify, setAskNotify] = useState(false);
  useEffect(() => {
    // Not on top of onboarding: that comes first, this right after.
    if (!loaded || !user || !user.onboarding_completed || pushState !== "default") return;
    try { if (localStorage.getItem(`tm-notify-later:${user.id}`)) return; } catch { return; }
    const timer = setTimeout(() => setAskNotify(true), 900);
    return () => clearTimeout(timer);
  }, [loaded, user, pushState]);
  const answerNotify = async (enable) => {
    setAskNotify(false);
    // "Not now" holds until the next sign-in, which asks again.
    try { localStorage.setItem(`tm-notify-later:${user.id}`, "1"); } catch { /* blocked */ }
    if (enable) await enableReminders();
  };

  /* ------------------------------------------------ hobby reminders */
  // In the Android app, reminders are scheduled on the phone (reminders.js):
  // ask what Android allows, then (re)schedule whenever hobbies change.
  const refreshReminders = useCallback(async () => {
    if (!user) return;
    setPushState(await reminderStatus(user, token.get()));
  }, [user]);
  useEffect(() => {
    refreshReminders();
    const onVisible = () => { if (document.visibilityState === "visible") refreshReminders(); };
    document.addEventListener("visibilitychange", onVisible);
    return () => document.removeEventListener("visibilitychange", onVisible);
  }, [refreshReminders]);

  useEffect(() => {
    if (!nativeReminders() || pushState !== "granted" || !loaded) return;
    scheduleHobbyReminders(hobbies, hobbyPlaylists, api.playlist).catch(() => {});
  }, [hobbies, hobbyPlaylists, pushState, loaded]);

  // A reminder tapped: open that hobby's playlist; "Play now" also plays it.
  useEffect(() => onReminderOpened(async ({ playlistId }, actionId) => {
    if (!playlistId) return;
    try {
      const detail = await api.playlist(playlistId);
      setOpenHobbyPlaylist(detail);
      setOpenHobby(hobbies.find((h) => h.id === detail.hobby_id) || null);
      go("hobby", playlistId);
      if (actionId === "play") {
        const playable = (detail.tracks || []).filter((t) => t.playable ?? Boolean(t.audio_url));
        if (playable.length) {
          playTracks(playable, 0, { kind: "hobby", id: detail.id, name: detail.name,
                                    hobbyId: detail.hobby_id });
        }
      }
    } catch { /* the app is open; the listener can find it from Home */ }
  }), [go, hobbies, playTracks]);

  /* ------------------------------------------------------- actions */
  const analyze = async (text) => {
    setBusy(true);
    setProblem(null);
    setRawText(text);
    try {
      const result = await api.analyze(text);
      if (!result.hobbies.length) {
        setProblem({
          kind: "empty",
          title: "We could not find any hobbies in that.",
          message: "Try naming the activity and when you do it, for example: "
            + "I go running early in the morning, and paint on Sunday "
            + "afternoons.",
        });
        return;
      }
      setAnalysis(result);
      go("review");
    } catch (error) {
      setProblem({
        kind: error.code === "OFFLINE" ? "offline" : "error",
        title: error.code === "TIMEOUT"
          ? "That took longer than usual." : "Analysis failed.",
        message: error.message + " Your text is still here, so try again.",
      });
    } finally {
      setBusy(false);
    }
  };

  const confirm = async (edited, text) => {
    setBusy(true);
    try {
      await api.confirm(edited, text);
      await reloadHobbies();
      go("ai");
    } catch (error) {
      setProblem(error.message);
    } finally {
      setBusy(false);
    }
  };

  const regenerateAll = async () => {
    setBusy(true);
    try {
      // Rebuild each hobby playlist from its current target vector,
      // which the thumbs up and down have been drifting.
      await Promise.all(hobbyPlaylists.map((p) => api.refreshPlaylist(p.id)));
      await reloadHobbies();
    } catch (error) {
      setProblem(error.message);
    } finally {
      setBusy(false);
    }
  };

  const openHobbyPlaylistById = useCallback(async (id, hobby) => {
    setBusy(true);
    try {
      const detail = await api.playlist(id);
      setOpenHobbyPlaylist(detail);
      setOpenHobby(hobby
        || hobbies.find((h) => h.id === detail.hobby_id) || null);
      go("hobby", id);
    } catch (error) {
      setProblem(error.message);
    } finally {
      setBusy(false);
    }
  }, [go, hobbies]);

  const refreshHobbyPlaylist = async () => {
    if (!openHobbyPlaylist) return;
    setBusy(true);
    try {
      setOpenHobbyPlaylist(await api.refreshPlaylist(openHobbyPlaylist.id));
    } catch (error) {
      setProblem(error.message);
    } finally {
      setBusy(false);
    }
  };

  // A new playlist: name it in the app's own dialog, then go straight to
  // picking songs for it.
  const [naming, setNaming] = useState(null);       // null | {busy, error}
  const createPlaylist = () => setNaming({ busy: false, error: null });
  const finishCreate = async (name) => {
    setNaming({ busy: true, error: null });
    try {
      const created = await api.createPlaylist({ name });
      await reloadLibrary();
      setNaming(null);
      go("playlist", created.id, "add");
    } catch (error) {
      setNaming({ busy: false, error: error.message });
    }
  };

  // Delete a hobby and the playlist made for it (button or bin).
  const deleteHobby = async (hobby) => {
    const name = hobbyPlaylists.find((p) => p.hobby_id === hobby.id)?.name || hobby.activity;
    try {
      await api.deleteHobby(hobby.id);
      if (route.name === "hobby" && openHobbyPlaylist?.hobby_id === hobby.id) back("ai");
      await reloadHobbies();
      showToast(`Deleted ${name}`, "ok");
    } catch (error) {
      showToast(error.message, "warn");
    }
  };

  // Reminders: one switch, used by Home, Profile and the first-run prompt.
  const enableReminders = async () => {
    const result = await enableNotifications(token.get());
    try { setUser(await api.me()); } catch { /* keep the old copy */ }
    setPushState(await reminderStatus({ ...user, push_enabled: result.ok || user?.push_enabled }, token.get()));
    showToast(result.ok ? "Reminders on" : result.reason, result.ok ? "ok" : "warn");
  };
  const disableReminders = async () => {
    await disableNotifications(token.get());
    try { setUser(await api.me()); } catch { /* keep the old copy */ }
    setPushState("default");
    showToast("Reminders off", "ok");
  };

  // Resolve a hobby playlist the listener reached by reload or by a
  // notification, rather than by clicking a card.
  useEffect(() => {
    if (route.name === "hobby" && typeof route.id === "number"
        && (!openHobbyPlaylist || openHobbyPlaylist.id !== route.id)) {
      api.playlist(route.id)
        .then((detail) => {
          setOpenHobbyPlaylist(detail);
          setOpenHobby(hobbies.find((h) => h.id === detail.hobby_id) || null);
        })
        .catch((error) => setProblem(error.message));
    }
  }, [route.name, route.id, openHobbyPlaylist, hobbies]);

  if (!loaded) {
    return <div className="center"><Loading label="Loading TuneMate" /></div>;
  }

  /* --------------------------------------------------------- views */
  const page = () => {
    switch (route.name) {
      case "search":
        return <SearchResults
                 key={"e" + (route.id || "all")}
                 initialQuery={typeof route.id === "string" ? route.id : ""}
                 onAddTo={setAdding} />;
      case "genre":
        return <SearchResults key={"g" + route.id} initialGenre={String(route.id)}
                        onAddTo={setAdding} />;
      case "browse":
        return <Browse onOpenGenre={(genre) => go("genre", genre)}
                       onRegionalLanguage={(code) => go("regional", "", code)}
                       onOpenMood={(mood, label) => go("mood", mood, label)} />;
      case "mood":
        return <MoodView mood={String(route.id)} label={route.extra}
                         onBack={() => back("browse")} onAddTo={setAdding} />;
      case "ai":
        return <Recommendations
                 hobbies={hobbies} playlists={hobbyPlaylists} busy={busy}
                 onOpen={openHobbyPlaylistById}
                 onAddMore={() => go("input")}
                 onDeleteHobby={deleteHobby}
                 onRegenerate={regenerateAll} />;
      case "hobby":
        return openHobbyPlaylist
          ? <HobbyPlaylist playlist={openHobbyPlaylist} hobby={openHobby}
                           busy={busy} onBack={() => back("ai")}
                           onRefresh={refreshHobbyPlaylist}
                           onDelete={() => deleteHobby(openHobby
                             || hobbies.find((h) => h.id === openHobbyPlaylist.hobby_id)
                             || { id: openHobbyPlaylist.hobby_id, activity: openHobbyPlaylist.name })}
                           onAddTo={setAdding} />
          : <Loading label="Loading playlist" />;
      case "library":
        return <Library playlists={myPlaylists}
                        onOpen={(id) => go("playlist", id)}
                        onCreate={createPlaylist}
                        onLiked={() => go("liked")}
                        onDownloads={() => go("downloads")}
                        onExplore={() => go("browse")} />;
      case "mix":
        return <Mix key={String(route.id)} mixId={route.id} onBack={() => back("home")}
                    onAddTo={setAdding} />;
      case "insights":
        return <Insights key={String(route.id || "all")}
                         month={typeof route.id === "string" && /^\d{4}-\d{2}$/.test(route.id) ? route.id : null}
                         onGo={go} />;
      case "downloads":
        return <Downloads offline={!online} onExplore={() => go("browse")} />;
      case "liked":
        return <LikedSongs onAddTo={setAdding}
                           onExplore={() => go("browse")} />;
      case "playlist":
        return <UserPlaylist key={route.id} playlistId={route.id}
                             openAdd={route.extra === "add"}
                             onBack={() => back("library")}
                             onChanged={reloadLibrary}
                             onDeleted={() => go("library")}
                             onExplore={() => go("browse")}
                             onAddTo={setAdding} />;
      case "regional":
        return <Regional key={`${route.id || ""}:${route.extra || ""}`}
                         regionCode={typeof route.id === "string" && route.id ? route.id : null}
                         initialLanguage={route.extra || null}
                         onGo={go} onAddTo={setAdding} />;
      case "profile":
        return <Profile user={user} onUserChange={setUser} onGo={go} onSignOut={onSignOut}
                        listening={listening}
                        hobbies={hobbies} myPlaylists={myPlaylists} pushState={pushState}
                        toast={showToast}
                        onEnableNotifications={enableReminders}
                        onDisableNotifications={disableReminders} />;
      case "input":
        return <HobbyInput initialText={rawText} busy={busy}
                           error={typeof problem === "object" ? problem : null}
                           onAnalyze={analyze}
                           onSignOut={onSignOut} />;
      case "review":
        return analysis
          ? <Review analysis={analysis} rawText={rawText} busy={busy}
                    error={typeof problem === "string" ? problem : null}
                    onBack={() => go("input")} onConfirm={confirm} />
          : <Loading />;
      default:
        return <Home user={user} hobbies={hobbies}
                     hobbyPlaylists={hobbyPlaylists}
                     myPlaylists={myPlaylists}
                     onOpenHobbyPlaylist={openHobbyPlaylistById}
                     onOpenPlaylist={(id) => go("playlist", id)}
                     onLiked={() => go("liked")}
                     onExplore={() => go("browse")}
                     onBrowse={() => go("browse")}
                     onRegional={(code) => go("regional", code)}
                     onMix={(id) => go("mix", id)}
                     onInsights={(month) => go("insights", month)}
                     onPreferences={() => go("profile")}
                     onOpenMood={(mood, label) => go("mood", mood, label)}
                     onAddMore={() => go("input")}
                     pushState={pushState}
                     onDeleteHobby={deleteHobby}
                     onEnableNotifications={enableReminders} />;
    }
  };

  const showPanel = Boolean(track) && panelOpen;


  return (
    <div className={"shell " + (showPanel ? "with-panel " : "")
                    + (track ? "" : "no-player")}>
      <Sidebar route={route} onGo={go} playlists={myPlaylists}
               onCreate={createPlaylist} />

      {naming && (
        <NameDialog title="New playlist" confirmLabel="Create"
                    busy={naming.busy} error={naming.error}
                    onSubmit={finishCreate} onCancel={() => setNaming(null)} />
      )}

      {/* First run (after sign-up, or the first sign-in after 2.0 shipped):
          a few questions, saved step by step. Shown until finished or
          skipped, then never again; Profile can edit the answers. */}
      {loaded && user && !user.onboarding_completed && (
        <Onboarding user={user} onUserChange={setUser}
                    onDone={(prefs) => {
                      setUser((u) => ({ ...u, onboarding_completed: true }));
                      if (prefs && prefs.personalisation_effective === false) listening.pause();
                    }} />
      )}

      {askNotify && (
        <Overlay>
        <div className="scrim" role="dialog" aria-modal="true" aria-label="Turn on reminders">
          <div className="modal notify-ask">
            <span className="notify-ask-icon" aria-hidden="true"><Bell size={26} /></span>
            <h3>Get hobby reminders?</h3>
            <p>Music when each hobby starts.</p>
            <div className="mfoot">
              <button className="btn ghost small" onClick={() => answerNotify(false)}>Not now</button>
              <button className="btn small" onClick={() => answerNotify(true)}>Enable notifications</button>
            </div>
          </div>
        </div>
        </Overlay>
      )}

      <main className="main">
        <div className="wash" aria-hidden="true" />
        <div className="topbar">
          <SearchBar onSubmit={(term) => go("search", term)}
                     onOpenGenre={(genre) => go("genre", genre)} />
          <div className="spacer" />
          <ProfileMenu user={user} onGo={go} onSignOut={onSignOut} />
        </div>

        <div className="main-inner">
          {!online && route.name !== "downloads" && (
            <div className="notice dl-offline" role="status" style={{ marginBottom: 18 }}>
              <WifiOff size={18} aria-hidden="true" />
              <span>You're offline. Downloaded songs still play.</span>
              <button className="btn ghost small" onClick={() => go("downloads")}>Downloads</button>
            </div>
          )}
          {typeof problem === "string" && (
            <div className="notice warn" style={{ marginBottom: 18 }}>
              {problem}
            </div>
          )}
          <div key={`${route.name}:${route.id ?? ""}:${route.extra ?? ""}`} className="page">
            {page()}
          </div>
        </div>
      </main>

      {showPanel && <NowPlayingPanel onClose={() => setPanelOpen(false)} />}

      <Player onExpand={() => setFullOpen(true)}
              panelOpen={showPanel} onTogglePanel={() => setPanelOpen((o) => !o)} />
      {fullOpen && <FullPlayer onClose={() => setFullOpen(false)} />}
      <TabBar route={route} onGo={go} />

      {toast && (
        <div key={toast.id} className={`toast ${toast.kind}`} role="status"
             aria-live="polite" onClick={() => setToast(null)}>
          {toast.message}
        </div>
      )}

      {adding && (
        <AddToPlaylist track={adding} onClose={() => setAdding(null)}
                       onChanged={reloadLibrary} />
      )}
    </div>
  );
}

/* A share link: #/shared/{token}. Read outside the workspace router,
 * because it has to work for someone who is not signed in. */
function readSharedToken() {
  const match = window.location.hash.match(/^#\/shared\/([^/?#]+)/);
  return match ? decodeURIComponent(match[1]) : null;
}

/* ------------------------------------------------------ offline */
function useOnline() {
  const [online, setOnline] = useState(() => navigator.onLine !== false);
  useEffect(() => {
    const up = () => setOnline(true);
    const down = () => setOnline(false);
    window.addEventListener("online", up);
    window.addEventListener("offline", down);
    return () => { window.removeEventListener("online", up); window.removeEventListener("offline", down); };
  }, []);
  return online;
}

/* With no connection (or a server that won't answer), the app is just
 * its downloads: they play from this device, so nothing else is needed.
 * "Try again" reloads into the full app. */
function OfflineApp({ onRetry }) {
  const [fullOpen, setFullOpen] = useState(false);
  const { track } = usePlayer();
  return (
    <div className={"shell offline-shell " + (track ? "" : "no-player")}>
      <main className="main">
        <div className="wash" aria-hidden="true" />
        <div className="main-inner">
          <div className="page"><Downloads offline onRetry={onRetry} /></div>
        </div>
      </main>
      <Player onExpand={() => setFullOpen(true)} panelOpen={false} onTogglePanel={() => {}} />
      {fullOpen && <FullPlayer onClose={() => setFullOpen(false)} />}
    </div>
  );
}

/* -------------------------------------------------- waking screen */
function Waking({ slow, onOffline }) {
  // Picks up where the launch left off: the logo alone on black, its bars
  // moving like an equaliser while the server answers.
  return (
    <div className="waking" role="status" aria-live="polite">
      <Logo size={120} live className="waking-logo" />
      <p className="waking-title">{slow ? "Waking up the server" : "Connecting"}</p>
      {slow && (
        <p className="waking-note">
          This can take up to a minute.
        </p>
      )}
      {onOffline && (
        <button className="btn ghost small waking-offline" onClick={onOffline}>
          Play your downloads
        </button>
      )}
    </div>
  );
}

/* ---------------------------------------------------------- root */
export default function App() {
  const [signedIn, setSignedIn] = useState(Boolean(token.get()));
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  // "checking" -> "waking" (only if slow) -> "ready" | "down"
  const [server, setServer] = useState("checking");
  const [sharedToken, setSharedToken] = useState(readSharedToken);
  // No connection at all: straight to the downloads, without waiting.
  const [offlineMode, setOfflineMode] = useState(
    () => Boolean(token.get()) && navigator.onLine === false);
  const savedCount = useDownloadCount();

  // Downloads belong to the signed-in account.
  useEffect(() => {
    downloads.ready(signedIn ? tokenOwner(token.get()) : null);
  }, [signedIn]);

  useEffect(() => {
    const onChange = () => setSharedToken(readSharedToken());
    window.addEventListener("hashchange", onChange);
    return () => window.removeEventListener("hashchange", onChange);
  }, []);

  // Nothing talks to the API until it answers /health, so a cold start
  // shows a waiting screen instead of a timeout or a token error.
  useEffect(() => {
    let cancelled = false;
    waitForServer({ onWaiting: () => !cancelled && setServer("waking") })
      .then((ok) => { if (!cancelled) setServer(ok ? "ready" : "down"); });
    return () => { cancelled = true; };
  }, []);

  const signOut = useCallback((reason) => {
    token.clear();
    setSignedIn(false);
    // Called from click handlers too, which pass an event, not a reason.
    setError(typeof reason === "string" ? reason : null);
    try {
      localStorage.removeItem("tm-last-route");
      Object.keys(localStorage).filter((k) => k.startsWith("tm-notify-later:"))
        .forEach((k) => localStorage.removeItem(k));
    } catch { /* blocked */ }
    window.location.hash = "";
  }, []);

  // Every auth call shares the same waking, busy and error handling.
  // Returns the server's answer, or null when it failed.
  const authCall = async (call) => {
    setBusy(true);
    setError(null);
    try {
      // The server may have gone back to sleep while the form was open.
      await waitForServer({ maxMs: 90000 });
      return await call();
    } catch (problem) {
      setError(problem.code === "TIMEOUT"
        ? "The server is still starting. Give it a few seconds and try again."
        : problem.message);
      return null;
    } finally {
      setBusy(false);
    }
  };

  const signedInWith = (result) => {
    token.set(result.access_token);
    setSignedIn(true);
  };

  // Sign in, or start sign-up. When the server emails a code, the answer
  // goes back to the Auth screen, which then asks for it.
  const authenticate = async (mode, form) => {
    const result = await authCall(() => (mode === "register"
      ? api.registerStart(form)
      : api.login({ email: form.email, password: form.password })));
    if (result?.access_token) signedInWith(result);
    return result;
  };

  const verifyCode = async (email, code) => {
    const result = await authCall(() => api.registerVerify(email, code));
    if (result?.access_token) signedInWith(result);
    return result;
  };

  const resendCode = (email) => authCall(() => api.registerResend(email));

  // Sign in with a code by email, text or call (instead of the password).
  const startSignInCode = (body) => authCall(() => api.codeStart(body));
  const verifySignInCode = async (body) => {
    const result = await authCall(() => api.codeVerify(body));
    if (result?.access_token) signedInWith(result);
    return result;
  };

  if (offlineMode && signedIn && !sharedToken) {
    return (
      <PlayerProvider onAuthError={() => {}}>
        <OfflineApp onRetry={() => window.location.reload()} />
      </PlayerProvider>
    );
  }

  // While the server wakes (or if it never answers), downloads can play.
  const offerOffline = signedIn && savedCount > 0 && !sharedToken
    ? () => setOfflineMode(true) : null;

  if (server === "checking" || server === "waking") {
    return <Waking slow={server === "waking"} onOffline={server === "waking" ? offerOffline : null} />;
  }

  if (server === "down") {
    return (
      <div className="auth-page">
        <div className="auth-card" style={{ textAlign: "center" }}>
          <h2 style={{ fontSize: 18 }}>The server is not answering</h2>
          <p style={{ color: "var(--muted)", fontSize: 13.5, margin: "10px 0 18px" }}>
            Check your connection and try again.
          </p>
          <div className="row" style={{ justifyContent: "center" }}>
            <button className="btn" onClick={() => window.location.reload()}>
              Try again
            </button>
            {offerOffline && (
              <button className="btn ghost" onClick={offerOffline}>Play your downloads</button>
            )}
          </div>
        </div>
      </div>
    );
  }

  // A share link opens for anyone, signed in or not.
  if (sharedToken) {
    return (
      <PlayerProvider onAuthError={() => {}}>
        <SharedPlaylist token={sharedToken} signedIn={signedIn} />
      </PlayerProvider>
    );
  }

  if (!signedIn) {
    return <Auth busy={busy} error={error} onSubmit={authenticate}
                 onVerify={verifyCode} onResend={resendCode}
                 onCodeStart={startSignInCode} onCodeVerify={verifySignInCode}
                 onClearError={() => setError(null)} />;
  }

  return (
    <PlayerProvider onAuthError={signOut}>
      <Workspace onSignOut={signOut} />
    </PlayerProvider>
  );
}
