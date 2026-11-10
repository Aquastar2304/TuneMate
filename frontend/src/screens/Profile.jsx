import { useEffect, useRef, useState } from "react";
import {
  Bell, BellRing, Check, Clock, Heart, Library, ListMusic, LogOut, Pencil,
  Sparkles, User, X,
} from "lucide-react";
import { api } from "../api.js";
import { usePlayer } from "../player/PlayerProvider.jsx";

/* The listener as a person: an avatar menu in the top bar, and a profile
 * page with their details, their numbers, and their settings. */

export function initials(user) {
  const name = (user?.display_name || user?.email || "?").trim();
  const parts = name.split(/\s+/).filter(Boolean);
  const letters = parts.length > 1 ? parts[0][0] + parts[parts.length - 1][0] : name.slice(0, 2);
  return letters.toUpperCase();
}

export function Avatar({ user, size = 36 }) {
  return (
    <span className="avatar" style={{ width: size, height: size, fontSize: size * 0.4 }}
          aria-hidden="true">
      {initials(user)}
    </span>
  );
}

/* ------------------------------------------------------ top-bar menu */
export function ProfileMenu({ user, onGo, onSignOut }) {
  const [open, setOpen] = useState(false);
  const box = useRef(null);

  useEffect(() => {
    if (!open) return undefined;
    const away = (e) => { if (box.current && !box.current.contains(e.target)) setOpen(false); };
    const esc = (e) => { if (e.key === "Escape") setOpen(false); };
    document.addEventListener("mousedown", away);
    document.addEventListener("keydown", esc);
    return () => {
      document.removeEventListener("mousedown", away);
      document.removeEventListener("keydown", esc);
    };
  }, [open]);

  const go = (...where) => { setOpen(false); onGo(...where); };

  return (
    <div className="profile-wrap" ref={box}>
      <button className={`avatar-btn ${open ? "open" : ""}`} onClick={() => setOpen((o) => !o)}
              aria-haspopup="menu" aria-expanded={open} aria-label="Your profile" title={user?.display_name || "Profile"}>
        <Avatar user={user} size={34} />
      </button>
      {open && (
        <div className="profile-menu pop-in" role="menu">
          <div className="pm-head">
            <Avatar user={user} size={42} />
            <span style={{ minWidth: 0 }}>
              <strong>{user?.display_name || "Listener"}</strong>
              <small>{user?.email}</small>
            </span>
          </div>
          <button role="menuitem" onClick={() => go("profile")}><User size={17} /> Profile</button>
          <button role="menuitem" onClick={() => go("library")}><Library size={17} /> Your library</button>
          <button role="menuitem" onClick={() => go("liked")}><Heart size={17} /> Liked songs</button>
          <hr />
          <button role="menuitem" className="danger" onClick={() => { setOpen(false); onSignOut(); }}>
            <LogOut size={17} /> Sign out
          </button>
        </div>
      )}
    </div>
  );
}

/* ------------------------------------------------------- profile page */
const ZONES = [
  "Asia/Kolkata", "Asia/Dubai", "Asia/Singapore", "Asia/Tokyo", "Europe/London",
  "Europe/Berlin", "America/New_York", "America/Chicago", "America/Los_Angeles",
  "Australia/Sydney", "UTC",
];

function since(value) {
  if (!value) return null;
  const date = new Date(value.replace(" ", "T") + "Z");
  return Number.isNaN(date.getTime()) ? null
    : date.toLocaleDateString(undefined, { month: "long", year: "numeric" });
}

export default function Profile({ user, onUserChange, onGo, onSignOut, hobbies,
                                  myPlaylists, pushState, onEnableNotifications, toast }) {
  const { likedCount } = usePlayer();
  const [editing, setEditing] = useState(false);
  const [name, setName] = useState(user?.display_name || "");
  const [busy, setBusy] = useState(false);
  const [recent, setRecent] = useState(null);

  useEffect(() => { api.recent().then((r) => setRecent(r.length)).catch(() => setRecent(0)); }, []);
  useEffect(() => { setName(user?.display_name || ""); }, [user]);

  const save = async (patch) => {
    setBusy(true);
    try {
      const updated = await api.updateMe(patch);
      onUserChange(updated);
      setEditing(false);
      toast("Profile updated", "ok");
    } catch (error) {
      toast(error.message, "warn");
    } finally {
      setBusy(false);
    }
  };

  const zones = ZONES.includes(user?.timezone) ? ZONES : [user?.timezone, ...ZONES].filter(Boolean);
  const stats = [
    { label: "Liked songs", value: likedCount, Icon: Heart, go: "liked" },
    { label: "Your playlists", value: myPlaylists.length, Icon: ListMusic, go: "library" },
    { label: "Hobbies", value: hobbies.length, Icon: Sparkles, go: "ai" },
    { label: "Recently played", value: recent ?? "—", Icon: Clock, go: "home" },
  ];

  return (
    <>
      <div className="profile-hero">
        <Avatar user={user} size={132} />
        <div style={{ minWidth: 0 }}>
          <p className="eyebrow">Profile</p>
          {editing ? (
            <form className="name-edit" onSubmit={(e) => { e.preventDefault(); if (name.trim()) save({ display_name: name.trim() }); }}>
              <input className="field" value={name} maxLength={80} autoFocus aria-label="Display name"
                     onChange={(e) => setName(e.target.value)} />
              <button className="mini on" disabled={busy || !name.trim()} aria-label="Save name"><Check size={18} /></button>
              <button type="button" className="mini" onClick={() => { setEditing(false); setName(user?.display_name || ""); }}
                      aria-label="Cancel"><X size={18} /></button>
            </form>
          ) : (
            <h1 className="profile-name">
              {user?.display_name || "Listener"}
              <button className="mini" onClick={() => setEditing(true)} aria-label="Edit name" title="Edit name">
                <Pencil size={17} />
              </button>
            </h1>
          )}
          <p className="hero-sub">
            {user?.email}{since(user?.created_at) ? ` · Member since ${since(user.created_at)}` : ""}
          </p>
        </div>
      </div>

      <div className="stat-grid">
        {stats.map(({ label, value, Icon, go }) => (
          <button key={label} className="stat" onClick={() => onGo(go)}>
            <Icon size={20} />
            <strong>{value}</strong>
            <span>{label}</span>
          </button>
        ))}
      </div>

      <h2 style={{ margin: "30px 0 12px" }}>Settings</h2>
      <div className="settings">
        <div className="setting">
          <span className="set-ico"><Clock size={18} /></span>
          <span className="set-text">
            <strong>Timezone</strong>
            <small>Reminders open at your local time.</small>
          </span>
          <select className="sel" value={user?.timezone || ""} disabled={busy}
                  onChange={(e) => save({ timezone: e.target.value })} aria-label="Timezone">
            {zones.map((z) => <option key={z} value={z}>{z.replace("_", " ")}</option>)}
          </select>
        </div>

        <div className="setting">
          <span className="set-ico">{pushState === "granted" ? <BellRing size={18} /> : <Bell size={18} />}</span>
          <span className="set-text">
            <strong>Reminders</strong>
            <small>{pushState === "granted" ? "On. You will be nudged when a hobby starts."
              : pushState === "denied" ? "Blocked in your phone or browser settings."
              : "Off. Turn on to be nudged when a hobby starts."}</small>
          </span>
          {pushState !== "granted" && (
            <button className="btn small" onClick={onEnableNotifications}>Turn on</button>
          )}
        </div>

        <div className="setting">
          <span className="set-ico"><LogOut size={18} /></span>
          <span className="set-text">
            <strong>Sign out</strong>
            <small>Your playlists and likes stay saved to your account.</small>
          </span>
          <button className="btn ghost small" onClick={onSignOut}>Sign out</button>
        </div>
      </div>
    </>
  );
}
