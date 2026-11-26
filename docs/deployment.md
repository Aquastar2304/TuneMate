# Deploying TuneMate

The goal of section 12: a public URL an examiner can open and install to a
phone, with no laptop running.

## 1. Generate the keys

```bash
cd backend
python scripts/make_vapid_keys.py          # Web Push key pair, once
python -c "import secrets; print('JWT_SECRET=' + secrets.token_urlsafe(48))"
python -c "import secrets; print('INTERNAL_TICK_SECRET=' + secrets.token_urlsafe(32))"
```

Paste all of them into the host's environment variables. Never into the
repository — `.env` is gitignored for exactly this reason, and a leaked key
in a public student repo is the avoidable mistake section 12 names.

## 2. Environment

| Variable | Example | Notes |
| --- | --- | --- |
| `DATABASE_URL` | `sqlite:///./tunemate.db` | Swap for a Postgres/Mongo URI if you want the hosted-database line in the report |
| `JWT_SECRET` | 48 random chars | Rotating it signs every user out |
| `BREVO_API_KEY` | from Brevo, SMTP & API, API keys | Turns on sign-up email codes. Works on Render free (HTTPS, not SMTP) |
| `MAIL_FROM` | your Gmail address | Must be a verified sender in Brevo |
| `SMTP_USER` / `SMTP_PASSWORD` | Gmail + app password | Alternative to Brevo; Render free blocks SMTP, so local or paid hosts only |
| `TWILIO_ACCOUNT_SID` | Twilio console, Account Info | Turns on phone sign-in codes (text and call), with the two below |
| `TWILIO_AUTH_TOKEN` | Twilio console, Account Info | Secret: never commit it |
| `TWILIO_VERIFY_SID` | Twilio console, Verify, Services (starts VA) | The Verify service that sends the codes |
| `JWT_EXPIRY_HOURS` | `168` | One week |
| `VAPID_PRIVATE_KEY` | base64url | Signs every push |
| `VAPID_PUBLIC_KEY` | base64url | Served to the client at `/api/v1/push/vapid-public-key` |
| `VAPID_CONTACT` | `you@example.com` | Push services require a reachable contact |
| `JAMENDO_CLIENT_ID` | | Audio source |
| `INTERNAL_TICK_SECRET` | 32 random chars | Guards `/internal/tick` |
| `ALLOWED_ORIGINS` | `https://tunemate.pages.dev` | CORS whitelist — the client's origin |

## 3. Deploy the backend

```bash
cd backend
docker build -t tunemate-api .
docker run -p 8000:8000 --env-file .env tunemate-api
```

On Render or Railway: point the service at `backend/`, let it use the
Dockerfile, and set the variables above. First boot takes a couple of
minutes because the image bakes spaCy and SBERT in — that is deliberate.
Without it the models download on the first request after every cold start
and the first user waits 30 seconds.

### The catalogue seeds itself

Earlier versions of this page told you to seed the catalogue "from a shell
on the host". That does not work on a free tier: there is no shell, the
filesystem is ephemeral, and `*.db` plus `data/raw/` are excluded from both
git and the Docker image. The deployed API therefore booted with an empty
`tracks` table and every `POST /hobbies/confirm` failed.

The catalogue now ships with the code, as `backend/data/seed/tracks.csv.gz`
(4,764 tracks, 1,767 of them streamable, 326 KB). `app/seed.py` loads it on
startup when the table is empty, so a fresh container is playable with no
manual step. Confirm it after deploying:

```bash
curl https://your-api.onrender.com/health
```

`tracks` must be non-zero and `jwt_secret_set` must be `true`.

To refresh the catalogue, re-ingest locally and regenerate the seed:

```bash
python scripts/init_db.py
python scripts/ingest_tracks.py --limit 3000
python scripts/ingest_jamendo.py --limit 600
python scripts/export_seed.py      # rewrites data/seed/tracks.csv.gz
```

Then commit the new seed.

### Set JWT_SECRET, or users get logged out

If `JWT_SECRET` is empty, `security.jwt_secret()` mints a random key per
process. A free-tier service sleeps after about 15 minutes idle, so every
cold start invalidates every token already issued and the client starts
getting 401s on requests that worked minutes earlier. `/health` reports
`jwt_secret_set` so you can check without reading the logs.

### Keep accounts across restarts: a hosted Postgres

The free Render disk is wiped on **every redeploy and every wake from
sleep** (the service sleeps after about 15 minutes with no traffic). With
the default SQLite file, that deletes every account, hobby, playlist and
like. The symptom is exactly this: a returning visitor gets token errors,
cannot sign in, and has to register again.

The fix is to keep the data outside the container. `app/db.py` speaks
Postgres whenever `DATABASE_URL` is a Postgres URL; nothing else changes,
and the full test suite passes on both engines.

1. Create a free database at [neon.tech](https://neon.tech). No card is
   needed and the free tier does not expire.
2. Copy its connection string. It looks like
   `postgresql://USER:PASSWORD@HOST.neon.tech/neondb?sslmode=require`.
3. **Deploy this code first.** Older code only understands SQLite and will
   refuse to start if handed a Postgres URL.
4. In Render, open the service, then **Environment**, and set
   `DATABASE_URL` to that string. Saving redeploys the service.
5. On first boot the API creates the tables and loads the 4,764-track
   catalogue into Postgres. Later boots skip that and start faster.

Check it with `curl https://your-api.onrender.com/health`: `tracks` should
be 4764. Register once more (the old SQLite accounts are gone for good),
then redeploy or wait for the service to sleep, and sign in again with the
same account. It will still be there.

Run the suite against Postgres locally with a throwaway server:

```bash
docker run -d --name tunemate-pg -e POSTGRES_PASSWORD=test -p 55432:5432 postgres:16-alpine
TUNEMATE_TEST_POSTGRES_URL=postgresql://postgres:test@localhost:55432/postgres pytest -q
```

The test run drops that database's schema, so `conftest.py` refuses any
host other than localhost.

### The first visit after a quiet spell

A sleeping service takes up to a minute to answer, because the container
starts and loads two language models. The client now waits for `/health`
before doing anything and shows "Waking up the server" meanwhile, instead
of timing out. To avoid the wait altogether, point a free uptime monitor
(cron-job.org or UptimeRobot) at `/health` every 10 minutes.

## 4. Deploy the client

```bash
cd frontend
VITE_API_BASE=https://your-api.onrender.com npm run build
```

Upload `dist/` to any static host — Cloudflare Pages, Netlify, Vercel.
**It must be HTTPS**: service workers, and therefore notifications, do not
run on plain HTTP outside localhost.

Add the API's origin to `ALLOWED_ORIGINS` on the backend, or every request
fails CORS.

## 5. Keep the scheduler alive — the trap

Free tiers sleep an idle container after about 15 minutes. An in-process
scheduler dies with it and notifications stop **silently**, which is worse
than failing loudly.

Point a free cron service (cron-job.org, UptimeRobot) at the tick endpoint
every 5 minutes:

```
POST https://your-api.onrender.com/api/v1/internal/tick
Header: X-Tick-Secret: <INTERNAL_TICK_SECRET>
```

This does both jobs: it runs the scheduler and it keeps the container awake.

Two alternatives worth a sentence in the report, because examiners notice
when you have thought past the demo:

- **A paid always-on instance** (~$5–7/month) removes the problem entirely.
- **Client-side local notifications** work offline but drift out of sync
  when hobbies are edited on another device.

## 6. Install on a phone

Open the client URL in Chrome on Android, then *Add to Home screen*. The
app runs standalone and notifications arrive with the browser closed.

On iOS the app must be added to the home screen **before** notifications
can be requested at all, and background delivery is less reliable. State
this as a known limitation rather than fighting it (section 8).

## 7. Check it worked

```bash
curl https://your-api.onrender.com/health
curl -X POST https://your-api.onrender.com/api/v1/internal/tick \
     -H "X-Tick-Secret: <secret>"
```

`/health` should report the catalogue size and `models_loaded: true`. The
tick returns how many hobbies it checked, sent and suppressed — and why.

## Pre-submission checklist

- [ ] `/health` reachable on the public URL
- [ ] `/docs` loads and the analyze → confirm → playlist flow works from it
- [ ] The client is installed on a real phone
- [ ] A notification arrived at a scheduled time with the browser closed
- [ ] No secret is committed: `git log -p | grep -i "VAPID_PRIVATE\|JWT_SECRET"` finds nothing
- [ ] The held-out evaluation split is still sealed
