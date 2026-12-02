import { useEffect, useRef, useState } from "react";
import {
  Bell, BellRing, Camera, Check, Clock, Heart, Library, ListMusic, LogOut, MessageSquare,
  Pencil, PhoneCall, Smartphone, Sparkles, User, X,
} from "lucide-react";
import { api, formatGap, minutesUntil } from "../api.js";
import ImageCrop from "../components/ImageCrop.jsx";
import { usePlayer } from "../player/PlayerProvider.jsx";
import ProfilePreferences from "./ProfilePreferences.jsx";

/* The listener as a person: an avatar menu in the top bar, and a profile
 * page with their details, their numbers, and their settings. */

export function initials(user) {
  const name = (user?.display_name || user?.email || "?").trim();
  const parts = name.split(/\s+/).filter(Boolean);
  const letters = parts.length > 1 ? parts[0][0] + parts[parts.length - 1][0] : name.slice(0, 2);
  return letters.toUpperCase();
}

export function Avatar({ user, size = 36 }) {
  // The uploaded picture if there is one, round; otherwise the initials.
  if (user?.avatar) {
    return <img className="avatar avatar-img" src={user.avatar} alt=""
                style={{ width: size, height: size }} aria-hidden="true" />;
  }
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
                                  myPlaylists, pushState, onEnableNotifications,
                                  onDisableNotifications, toast, listening,
                                  onHobbiesChange = () => {} }) {
  const { likedCount } = usePlayer();
  const [editing, setEditing] = useState(false);
  const [name, setName] = useState(user?.display_name || "");
  const [busy, setBusy] = useState(false);
  const [recent, setRecent] = useState(null);
  const [photoFile, setPhotoFile] = useState(null);

  const savePhoto = async (image) => {
    setPhotoFile(null);
    setBusy(true);
    try {
      onUserChange(image ? await api.setAvatar(image) : await api.removeAvatar());
      toast(image ? "Photo updated" : "Photo removed", "ok");
    } catch (error) {
      toast(error.message, "warn");
    } finally {
      setBusy(false);
    }
  };
  const pickPhoto = (e) => {
    if (e.target.files?.[0]) setPhotoFile(e.target.files[0]);
    e.target.value = "";
  };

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
      {photoFile && (
        <ImageCrop file={photoFile} round size={256} title="Profile photo"
                   onCancel={() => setPhotoFile(null)} onDone={savePhoto} />
      )}
      <div className="profile-hero">
        <div className="avatar-edit">
          <Avatar user={user} size={132} />
          <label className="avatar-cam" title={user?.avatar ? "Change photo" : "Add photo"}>
            <Camera size={18} />
            <input type="file" accept="image/*" hidden onChange={pickPhoto}
                   aria-label={user?.avatar ? "Change photo" : "Add photo"} />
          </label>
        </div>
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
          <div className="photo-actions">
            <label className="btn ghost small">
              <Camera size={15} /> {user?.avatar ? "Change photo" : "Add photo"}
              <input type="file" accept="image/*" hidden onChange={pickPhoto} />
            </label>
            {user?.avatar && (
              <button className="btn ghost small" disabled={busy} onClick={() => savePhoto(null)}>
                Remove photo
              </button>
            )}
          </div>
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

      <ProfilePreferences user={user} onUserChange={onUserChange} toast={toast}
                          listening={listening} />

      <Reminders hobbies={hobbies} pushState={pushState} toast={toast} onGo={onGo}
                 onEnable={onEnableNotifications} onDisable={onDisableNotifications}
                 onHobbiesChange={onHobbiesChange} />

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

        <PhoneSetting user={user} onUserChange={onUserChange} toast={toast} />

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

/* Reminders: the hobbies that have a time, when each one is next, and a
 * switch for each. The row on top says whether this phone or browser can
 * show them as notifications; either way every reminder also lands in the
 * app's own Notifications list (the bell). */
const DAY_NAMES = { MON: "Mon", TUE: "Tue", WED: "Wed", THU: "Thu", FRI: "Fri", SAT: "Sat", SUN: "Sun" };

export function dayText(days) {
  const list = days?.length ? days : ["DAILY"];
  if (list.includes("DAILY") || list.length === 7) return "Every day";
  const set = new Set(list.flatMap((d) => (d === "WEEKDAYS" ? ["MON", "TUE", "WED", "THU", "FRI"]
                                         : d === "WEEKENDS" ? ["SAT", "SUN"] : [d])));
  if (set.size === 5 && !set.has("SAT") && !set.has("SUN")) return "Weekdays";
  if (set.size === 2 && set.has("SAT") && set.has("SUN")) return "Weekends";
  return Object.keys(DAY_NAMES).filter((d) => set.has(d)).map((d) => DAY_NAMES[d]).join(", ");
}

function clock(time) {
  const [h, m] = time.split(":").map(Number);
  const date = new Date(2000, 0, 1, h, m);
  return date.toLocaleTimeString(undefined, { hour: "numeric", minute: "2-digit" });
}

export function Reminders({ hobbies, pushState, toast, onGo, onEnable, onDisable, onHobbiesChange }) {
  const [busyId, setBusyId] = useState(null);
  const timed = hobbies.filter((h) => h.id && h.start_time)
    .sort((a, b) => (minutesUntil(a) ?? 1e9) - (minutesUntil(b) ?? 1e9));
  const device = {
    granted: "Shown as notifications on this device, and in your Notifications.",
    default: "Shown in your Notifications. Turn on to also get them as phone notifications.",
    denied: "Notifications are blocked in your phone's settings. They still show in your Notifications.",
    "update-app": "Shown in your Notifications.",
    unsupported: "Shown in your Notifications.",
  }[pushState] || "Shown in your Notifications.";

  const flip = async (hobby) => {
    setBusyId(hobby.id);
    try {
      await api.patchHobby(hobby.id, { notifications_on: !hobby.notifications_on });
      await onHobbiesChange();
      toast(hobby.notifications_on ? `Reminder for ${hobby.activity} off` : `Reminder for ${hobby.activity} on`, "ok");
    } catch (error) {
      toast(error.message, "warn");
    } finally {
      setBusyId(null);
    }
  };

  return (
    <section className="reminders" aria-labelledby="reminders-head">
      <h2 id="reminders-head" style={{ margin: "30px 0 12px" }}>Reminders</h2>
      <div className="settings">
        <div className="setting">
          <span className="set-ico">{pushState === "granted" ? <BellRing size={18} /> : <Bell size={18} />}</span>
          <span className="set-text">
            <strong>{pushState === "granted" ? "Notifications on" : "Phone notifications"}</strong>
            <small>{device}</small>
          </span>
          {pushState === "granted" && (
            <button className="btn ghost small" onClick={onDisable}>Turn off</button>
          )}
          {(pushState === "default" || pushState === "denied") && (
            <button className="btn small" onClick={onEnable}>Turn on</button>
          )}
        </div>
        {timed.length === 0 && (
          <div className="setting rem-empty">
            <span className="set-ico"><Clock size={18} /></span>
            <span className="set-text">
              <strong>No reminders yet</strong>
              <small>Add a hobby with a time, like "I run at 6 am on weekdays", and TuneMate reminds you with music for it.</small>
            </span>
            <button className="btn ghost small" onClick={() => onGo("input")}>Add a hobby</button>
          </div>
        )}
        {timed.map((hobby) => {
          const on = hobby.notifications_on !== false;
          return (
            <div className="setting rem-item" key={hobby.id}>
              <span className="set-ico"><Clock size={18} /></span>
              <span className="set-text">
                <strong className="clamp-1">{hobby.activity}</strong>
                <small>
                  {clock(hobby.start_time)} · {dayText(hobby.days)}
                  {on ? ` · next ${formatGap(minutesUntil(hobby))}` : " · off"}
                </small>
              </span>
              <button role="switch" aria-checked={on} aria-label={`Reminder for ${hobby.activity}`}
                      className={`tm-switch ${on ? "on" : ""}`} disabled={busyId === hobby.id}
                      onClick={() => flip(hobby)}>
                <span />
              </button>
            </div>
          );
        })}
      </div>
    </section>
  );
}

/* A phone on the account: verified by a text or a call, after which the
 * listener can sign in with a code sent to it. Shown only when this server
 * can send phone codes. */
function PhoneSetting({ user, onUserChange, toast }) {
  const [offered, setOffered] = useState(false);
  const [stage, setStage] = useState("idle");          // idle | enter | code
  const [phone, setPhone] = useState("");
  const [code, setCode] = useState("");
  const [sentTo, setSentTo] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);

  useEffect(() => {
    api.authMethods().then((m) => setOffered(Boolean(m.phone_code))).catch(() => {});
  }, []);
  if (!offered) return null;

  const run = async (work) => {
    setBusy(true);
    setError(null);
    try { await work(); } catch (problem) { setError(problem.message); }
    finally { setBusy(false); }
  };

  const send = (channel) => run(async () => {
    const result = await api.phoneStart(phone, channel);
    setSentTo(result.sent_to);
    setCode("");
    setStage("code");
  });

  const verify = (event) => {
    event.preventDefault();
    run(async () => {
      const updated = await api.phoneVerify(phone, code);
      onUserChange(updated);
      setStage("idle");
      toast("Phone added. You can now sign in with a code by text or call.", "ok");
    });
  };

  const remove = () => run(async () => {
    onUserChange(await api.phoneRemove());
    toast("Phone removed", "ok");
  });

  return (
    <div className="setting phone-setting">
      <span className="set-ico"><Smartphone size={18} /></span>
      <span className="set-text">
        <strong>Phone number</strong>
        <small>{user?.phone
          ? `${user.phone}, for signing in with a code by text or call.`
          : "Add one to sign in with a code by text or call."}</small>

        {stage === "enter" && (
          <span className="phone-flow">
            <input className="field" type="tel" inputMode="tel" autoComplete="tel"
                   placeholder="+91 98765 43210" value={phone}
                   onChange={(e) => setPhone(e.target.value)} />
            <span className="phone-actions">
              <button className="btn small" disabled={busy || !phone.trim()}
                      onClick={() => send("sms")}><MessageSquare size={15} /> Text me</button>
              <button className="btn ghost small" disabled={busy || !phone.trim()}
                      onClick={() => send("call")}><PhoneCall size={15} /> Call me</button>
              <button className="btn ghost small" onClick={() => setStage("idle")}>Cancel</button>
            </span>
          </span>
        )}

        {stage === "code" && (
          <form className="phone-flow" onSubmit={verify}>
            <small>Enter the 6-digit code sent to {sentTo}.</small>
            <input className="field" inputMode="numeric" autoComplete="one-time-code"
                   pattern="[0-9]*" maxLength={6} placeholder="6-digit code" value={code}
                   onChange={(e) => setCode(e.target.value.replace(/\D/g, ""))} />
            <span className="phone-actions">
              <button className="btn small" disabled={busy || code.length < 6}>Verify</button>
              <button type="button" className="btn ghost small"
                      onClick={() => setStage("enter")}>Change number</button>
            </span>
          </form>
        )}

        {error && <small className="phone-error">{error}</small>}
      </span>

      {stage === "idle" && (user?.phone
        ? <button className="btn ghost small" disabled={busy} onClick={remove}>Remove</button>
        : <button className="btn small" onClick={() => setStage("enter")}>Add</button>)}
    </div>
  );
}
