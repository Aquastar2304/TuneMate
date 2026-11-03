import { useState } from "react";
import { browserTimezone } from "../api.js";

// Screen 6. Last to be built and deliberately thin: section 10 is clear
// that auth demonstrates nothing about NLP. The timezone is detected
// rather than asked for, because the scheduler needs an IANA name and
// users do not know theirs.
export default function Auth({ onAuthenticated, busy, error, onSubmit }) {
  const [mode, setMode] = useState("register");
  const [form, setForm] = useState({
    email: "",
    password: "",
    display_name: "",
    timezone: browserTimezone(),
  });

  const set = (key) => (e) => setForm({ ...form, [key]: e.target.value });
  const registering = mode === "register";

  return (
    <>
      <div className="topbar">
        <h1>TuneMate</h1>
      </div>
      <p className="lede">
        Music that matches what you are actually doing, at the time you
        actually do it.
      </p>

      {error && <div className="notice error">{error}</div>}

      <div className="card">
        <label htmlFor="email">Email</label>
        <input id="email" type="email" value={form.email} onChange={set("email")}
               autoComplete="email" />

        {registering && (
          <>
            <label htmlFor="name">Name</label>
            <input id="name" value={form.display_name} onChange={set("display_name")}
                   autoComplete="name" />
          </>
        )}

        <label htmlFor="password">Password</label>
        <input id="password" type="password" value={form.password}
               onChange={set("password")}
               autoComplete={registering ? "new-password" : "current-password"} />
        {registering && (
          <p className="lede" style={{ fontSize: 13, margin: "6px 0 0" }}>
            At least 8 characters. Your timezone ({form.timezone}) was detected
            from your browser.
          </p>
        )}

        <button
          className="btn block"
          style={{ marginTop: 16 }}
          disabled={busy || !form.email || form.password.length < (registering ? 8 : 1)}
          onClick={() => onSubmit(mode, form)}
        >
          {busy ? "Just a moment…" : registering ? "Create account" : "Sign in"}
        </button>
      </div>

      <button
        className="back"
        onClick={() => setMode(registering ? "login" : "register")}
      >
        {registering ? "I already have an account" : "Create an account instead"}
      </button>
    </>
  );
}
