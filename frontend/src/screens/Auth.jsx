import { useEffect, useRef, useState } from "react";
import {
  ArrowLeft, ArrowRight, Eye, EyeOff, KeyRound, Lock, Mail, MailCheck,
  MessageSquare, PhoneCall, Smartphone, User,
} from "lucide-react";
import { api, browserTimezone } from "../api.js";
import Logo from "../components/Logo.jsx";
import "./auth.css";

/* Sign in, or create an account and confirm it with an emailed code.
 *
 * Three views share one card: sign in, sign up, and the 6-digit code.
 * Behind it: drifting colour and a quiet equaliser; above it, the logo,
 * its bars moving gently, so the first screen feels like the app.
 */

const MOMENTS = [
  "morning run", "study session", "Sunday cooking",
  "late-night drive", "gym hour", "slow evening",
];

export default function Auth({ busy, error, onSubmit, onVerify, onResend,
                               onCodeStart, onCodeVerify, onClearError }) {
  const [mode, setMode] = useState("login");            // login | register
  const [pending, setPending] = useState(null);         // {email, resendAfter}
  // Sign in with a code: null, "choose", or the code sent {target, ...}.
  const [codeFlow, setCodeFlow] = useState(null);
  const [methods, setMethods] = useState(null);         // what the server offers
  useEffect(() => {
    api.authMethods().then(setMethods).catch(() => setMethods(null));
  }, []);
  const codesOffered = Boolean(methods && (methods.email_code || methods.phone_code));
  const [showPassword, setShowPassword] = useState(false);
  const [form, setForm] = useState({
    email: "", password: "", display_name: "",
    timezone: browserTimezone(),
  });

  const set = (key) => (event) =>
    setForm({ ...form, [key]: event.target.value });

  const switchMode = (next) => {
    if (next === mode) return;
    onClearError?.();
    setMode(next);
  };

  const submit = async (event) => {
    event.preventDefault();
    const result = await onSubmit(mode, form);
    if (result?.verification_required) {
      setPending({ email: result.email, resendAfter: result.resend_after });
    }
  };

  const registering = mode === "register";

  return (
    <div className="auth-page auth-v2">
      <Backdrop />

      <div className="auth-stack">
        <header className="auth-hero">
          <Logo size={104} live className="auth-logo" />
          <h1 className="auth-name">TuneMate</h1>
          <p className="auth-tag">
            Music for your <Rotating words={MOMENTS} />
          </p>
        </header>

        <div className="auth-card glass">
          {pending ? (
            <CodeStep
              key="code"
              email={pending.email}
              resendAfter={pending.resendAfter}
              busy={busy}
              error={error}
              onVerify={(code) => onVerify(pending.email, code)}
              onResend={async () => {
                const result = await onResend(pending.email);
                return result?.resend_after;
              }}
              onBack={() => { onClearError?.(); setPending(null); }}
            />
          ) : codeFlow && codeFlow !== "choose" ? (
            <CodeStep
              key={`code-${codeFlow.target}`}
              resendAfter={codeFlow.resendAfter}
              busy={busy}
              error={error}
              icon={codeFlow.channel === "email" ? <MailCheck size={26} />
                : codeFlow.channel === "call" ? <PhoneCall size={26} /> : <MessageSquare size={26} />}
              title={codeFlow.channel === "email" ? "Check your email"
                : codeFlow.channel === "call" ? "Answer the call" : "Check your messages"}
              detail={codeFlow.channel === "call"
                ? <>We're calling <strong>{codeFlow.sentTo}</strong> to read out a 6-digit code</>
                : <>If <strong>{codeFlow.sentTo}</strong> has an account, a 6-digit code is on its way</>}
              fine={codeFlow.channel === "email"
                ? "Check your spam folder too. The code works for 10 minutes."
                : "Phone sign-in works once your number is added in Profile."}
              onVerify={(code) => onCodeVerify({ ...codeFlow.body, code })}
              onResend={async () => {
                const result = await onCodeStart(codeFlow.request);
                return result?.resend_after;
              }}
              onBack={() => { onClearError?.(); setCodeFlow("choose"); }}
            />
          ) : codeFlow === "choose" ? (
            <CodeChooser
              key="choose"
              methods={methods}
              busy={busy}
              error={error}
              defaultEmail={form.email}
              onSend={async (request, body) => {
                const result = await onCodeStart(request);
                if (result) {
                  setCodeFlow({ request, body, channel: request.channel,
                                target: body.email || body.phone,
                                sentTo: result.sent_to, resendAfter: result.resend_after });
                }
              }}
              onBack={() => { onClearError?.(); setCodeFlow(null); }}
            />
          ) : (
            <div className="auth-view" key="form">
              <div className="seg" role="tablist" data-mode={mode}>
                <span className="seg-pill" aria-hidden="true" />
                <button type="button" role="tab" aria-selected={!registering}
                        onClick={() => switchMode("login")}>Sign in</button>
                <button type="button" role="tab" aria-selected={registering}
                        onClick={() => switchMode("register")}>Create account</button>
              </div>

              {error && <div className="auth-error" key={error}>{error}</div>}

              <form onSubmit={submit} className="auth-form">
                {registering && (
                  <Field icon={<User size={17} />} label="Your name">
                    <input required value={form.display_name}
                           onChange={set("display_name")} autoComplete="name"
                           placeholder="What should we call you?" />
                  </Field>
                )}
                <Field icon={<Mail size={17} />} label="Email">
                  <input type="email" required value={form.email}
                         onChange={set("email")} autoComplete="email"
                         inputMode="email" placeholder="you@example.com" />
                </Field>
                <Field icon={<Lock size={17} />} label="Password"
                       hint={registering ? "At least 8 characters." : null}
                       trailing={
                         <button type="button" className="eye"
                                 onClick={() => setShowPassword(!showPassword)}
                                 aria-label={showPassword ? "Hide password" : "Show password"}>
                           {showPassword ? <EyeOff size={17} /> : <Eye size={17} />}
                         </button>
                       }>
                  <input type={showPassword ? "text" : "password"} required
                         minLength={registering ? 8 : undefined}
                         value={form.password} onChange={set("password")}
                         autoComplete={registering ? "new-password" : "current-password"}
                         placeholder={registering ? "Choose a password" : "Your password"} />
                </Field>

                <button className="auth-go" disabled={busy}>
                  {busy ? <span className="spin" aria-label="Working" />
                    : <>{registering ? "Create account" : "Sign in"} <ArrowRight size={18} /></>}
                </button>
              </form>

              {!registering && codesOffered && (
                <button type="button" className="auth-alt"
                        onClick={() => { onClearError?.(); setCodeFlow("choose"); }}>
                  <KeyRound size={16} /> Sign in with a code instead
                </button>
              )}

              <p className="auth-fine">
                {registering
                  ? "We'll email you a 6-digit code to confirm it's you."
                  : "Tell TuneMate about your week, and it plays the right music at the right time."}
              </p>
            </div>
          )}
        </div>
      </div>
    </div>
  );
}

/* --------------------------------------------------------------- parts */
function Field({ icon, label, hint, trailing, children }) {
  return (
    <label className="afield">
      <span className="afield-label">{label}</span>
      <span className="afield-box">
        <span className="afield-icon" aria-hidden="true">{icon}</span>
        {children}
        {trailing}
      </span>
      {hint && <span className="afield-hint">{hint}</span>}
    </label>
  );
}

/* One word at a time, sliding up into place. */
function Rotating({ words }) {
  const [index, setIndex] = useState(0);
  useEffect(() => {
    const timer = setInterval(() => setIndex((i) => (i + 1) % words.length), 2400);
    return () => clearInterval(timer);
  }, [words.length]);
  return <span className="rot" key={index}>{words[index]}</span>;
}

/* Drifting colour and an equaliser, behind everything. Decorative only. */
function Backdrop() {
  return (
    <div className="auth-bg" aria-hidden="true">
      <span className="orb o1" /><span className="orb o2" /><span className="orb o3" />
      <div className="eq">
        {Array.from({ length: 36 }, (_, i) => (
          <span key={i} style={{ "--d": `${(i * 0.37) % 1.6}s`,
                                 "--h": `${30 + ((i * 47) % 70)}%` }} />
        ))}
      </div>
    </div>
  );
}

/* ------------------------------------------------------- the code step */
function CodeStep({ email, resendAfter, busy, error, onVerify, onResend, onBack,
                    icon = <MailCheck size={26} />, title = "Check your email",
                    detail = null,
                    fine = "Check your spam folder too. The code works for 10 minutes." }) {
  const [digits, setDigits] = useState(Array(6).fill(""));
  const [wait, setWait] = useState(resendAfter || 30);
  const [sentAgain, setSentAgain] = useState(false);
  const boxes = useRef([]);
  const tried = useRef("");

  useEffect(() => { boxes.current[0]?.focus(); }, []);

  // Count down to when another code may be requested.
  useEffect(() => {
    if (wait <= 0) return undefined;
    const timer = setTimeout(() => setWait(wait - 1), 1000);
    return () => clearTimeout(timer);
  }, [wait]);

  // A wrong code: empty the boxes and start again from the first.
  useEffect(() => {
    if (!error) return;
    setDigits(Array(6).fill(""));
    boxes.current[0]?.focus();
  }, [error]);

  // Submit by itself as soon as all six are in. The guard forgets the last
  // code only once the boxes are no longer full, so the render that brings
  // the error back (still holding the old six digits) cannot resend it.
  const code = digits.join("");
  useEffect(() => {
    if (code.length < 6) { tried.current = ""; return; }
    if (!busy && tried.current !== code) {
      tried.current = code;
      onVerify(code);
    }
  }, [code, busy, onVerify]);

  const fill = (start, text) => {
    const incoming = text.replace(/\D/g, "").slice(0, 6 - start).split("");
    if (!incoming.length) return;
    const next = digits.slice();
    incoming.forEach((d, i) => { next[start + i] = d; });
    setDigits(next);
    boxes.current[Math.min(start + incoming.length, 5)]?.focus();
  };

  const change = (i) => (event) => {
    const value = event.target.value.replace(/\D/g, "");
    if (value.length > 1) { fill(i, value); return; }     // autofill
    const next = digits.slice();
    next[i] = value;
    setDigits(next);
    if (value && i < 5) boxes.current[i + 1]?.focus();
  };

  const key = (i) => (event) => {
    if (event.key === "Backspace" && !digits[i] && i > 0) {
      const next = digits.slice();
      next[i - 1] = "";
      setDigits(next);
      boxes.current[i - 1]?.focus();
      event.preventDefault();
    } else if (event.key === "ArrowLeft" && i > 0) {
      boxes.current[i - 1]?.focus();
    } else if (event.key === "ArrowRight" && i < 5) {
      boxes.current[i + 1]?.focus();
    }
  };

  const resend = async () => {
    const after = await onResend();
    if (after) {
      setWait(after);
      setSentAgain(true);
      setDigits(Array(6).fill(""));
      tried.current = "";
      boxes.current[0]?.focus();
    }
  };

  return (
    <div className="auth-view code-view">
      <button type="button" className="auth-back" onClick={onBack}>
        <ArrowLeft size={16} /> Back
      </button>
      <span className="code-badge" aria-hidden="true">{icon}</span>
      <h2>{title}</h2>
      <p className="code-sub">
        {detail || <>We sent a 6-digit code to <strong>{email}</strong></>}
      </p>

      {error && <div className="auth-error" key={error}>{error}</div>}
      {!error && sentAgain && <div className="auth-ok">A new code is on its way.</div>}

      <div className={`code-boxes ${busy ? "checking" : ""}`}
           onPaste={(event) => { event.preventDefault();
                                 fill(0, event.clipboardData.getData("text")); }}>
        {digits.map((digit, i) => (
          <input key={i} ref={(el) => { boxes.current[i] = el; }}
                 className={digit ? "filled" : ""}
                 value={digit} onChange={change(i)} onKeyDown={key(i)}
                 inputMode="numeric" pattern="[0-9]*" maxLength={i === 0 ? 6 : 1}
                 autoComplete={i === 0 ? "one-time-code" : "off"}
                 aria-label={`Digit ${i + 1} of 6`} disabled={busy} />
        ))}
      </div>

      <p className="code-resend">
        {wait > 0
          ? <>Didn't get it? You can ask again in <b>{wait}s</b></>
          : <>Didn't get it? <button type="button" onClick={resend} disabled={busy}>
              Send a new code</button></>}
      </p>
      <p className="auth-fine">{fine}</p>
    </div>
  );
}

/* ------------------------------------------ choose how to get a code */
function CodeChooser({ methods, busy, error, defaultEmail, onSend, onBack }) {
  const both = methods?.email_code && methods?.phone_code;
  const [via, setVia] = useState(methods?.email_code ? "email" : "phone");
  const [email, setEmail] = useState(defaultEmail || "");
  const [phone, setPhone] = useState("");

  const sendEmail = (event) => {
    event.preventDefault();
    onSend({ channel: "email", email }, { email });
  };
  const sendPhone = (channel) => (event) => {
    event.preventDefault();
    if (!phone.trim()) return;
    onSend({ channel, phone }, { phone });
  };

  return (
    <div className="auth-view">
      <button type="button" className="auth-back" onClick={onBack}>
        <ArrowLeft size={16} /> Password instead
      </button>
      <h2 className="code-chooser-title">Sign in with a code</h2>

      {both && (
        <div className="seg seg-small" role="tablist" data-mode={via === "phone" ? "register" : "login"}>
          <span className="seg-pill" aria-hidden="true" />
          <button type="button" role="tab" aria-selected={via === "email"}
                  onClick={() => setVia("email")}>Email</button>
          <button type="button" role="tab" aria-selected={via === "phone"}
                  onClick={() => setVia("phone")}>Phone</button>
        </div>
      )}

      {error && <div className="auth-error" key={error}>{error}</div>}

      {via === "email" ? (
        <form onSubmit={sendEmail} className="auth-form">
          <Field icon={<Mail size={17} />} label="Email">
            <input type="email" required value={email} autoComplete="email"
                   inputMode="email" placeholder="you@example.com"
                   onChange={(e) => setEmail(e.target.value)} />
          </Field>
          <button className="auth-go" disabled={busy}>
            {busy ? <span className="spin" aria-label="Working" />
              : <>Email me a code <ArrowRight size={18} /></>}
          </button>
        </form>
      ) : (
        <form onSubmit={sendPhone("sms")} className="auth-form">
          <Field icon={<Smartphone size={17} />} label="Phone number">
            <input type="tel" required value={phone} autoComplete="tel"
                   inputMode="tel" placeholder="+91 98765 43210"
                   onChange={(e) => setPhone(e.target.value)} />
          </Field>
          <div className="channel-pick">
            <button className="auth-go" disabled={busy} onClick={sendPhone("sms")}>
              {busy ? <span className="spin" aria-label="Working" />
                : <><MessageSquare size={18} /> Text me</>}
            </button>
            <button type="button" className="auth-go ghost" disabled={busy}
                    onClick={sendPhone("call")}>
              <PhoneCall size={18} /> Call me
            </button>
          </div>
          <p className="afield-hint">Works once you've added this number in Profile.</p>
        </form>
      )}
    </div>
  );
}
