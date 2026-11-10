import { useState } from "react";
import { ListMusic } from "lucide-react";
import { browserTimezone } from "../api.js";

/* Sign in or create an account. One card on a violet wash. */
export default function Auth({ busy, error, onSubmit }) {
  const [mode, setMode] = useState("login");
  const [form, setForm] = useState({
    email: "", password: "", display_name: "",
    timezone: browserTimezone(),
  });

  const set = (key) => (event) =>
    setForm({ ...form, [key]: event.target.value });

  const submit = (event) => {
    event.preventDefault();
    onSubmit(mode, form);
  };

  const registering = mode === "register";

  return (
    <div className="auth-page">
      <div className="auth-card">
        <div className="brand">
          <span className="mark" aria-hidden="true"><ListMusic size={17} strokeWidth={2.4} /></span>
          <span>TuneMate</span>
        </div>
        <h2 style={{ textAlign: "center" }}>
          {registering ? "Create your account" : "Welcome back"}
        </h2>
        <p style={{ textAlign: "center", color: "var(--muted)",
                    fontSize: 13.5, marginTop: 8 }}>
          Music that follows your week, not just your taste.
        </p>

        {error && (
          <div className="notice warn" style={{ marginTop: 18 }}>{error}</div>
        )}

        <form onSubmit={submit}>
          <div className="fields">
            {registering && (
              <div>
                <label className="lbl" htmlFor="display_name">Your name</label>
                <input id="display_name" className="field" required
                       value={form.display_name} onChange={set("display_name")}
                       autoComplete="name" />
              </div>
            )}
            <div>
              <label className="lbl" htmlFor="email">Email</label>
              <input id="email" className="field" type="email" required
                     value={form.email} onChange={set("email")}
                     autoComplete="email" />
            </div>
            <div>
              <label className="lbl" htmlFor="password">Password</label>
              <input id="password" className="field" type="password" required
                     minLength={registering ? 8 : undefined}
                     value={form.password} onChange={set("password")}
                     autoComplete={registering
                       ? "new-password" : "current-password"} />
              {registering && (
                <p style={{ color: "var(--dim)", fontSize: 12, marginTop: 6 }}>
                  At least 8 characters.
                </p>
              )}
            </div>
          </div>

          <button className="btn" style={{ width: "100%" }} disabled={busy}>
            {busy ? "Just a moment…"
              : registering ? "Create account" : "Sign in"}
          </button>
        </form>

        <p className="auth-switch">
          {registering ? "Already have an account?" : "New to TuneMate?"}{" "}
          <button type="button"
                  onClick={() => setMode(registering ? "login" : "register")}>
            {registering ? "Sign in" : "Create one"}
          </button>
        </p>
      </div>
    </div>
  );
}
