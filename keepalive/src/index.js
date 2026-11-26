/* Keeps the TuneMate API awake, and runs its reminder check.
 *
 * Render's free plan puts the server to sleep after 15 minutes without a
 * request. This Cloudflare Worker runs every 5 minutes (wrangler.toml):
 *
 *  - it calls /health, so the server never goes quiet long enough to sleep;
 *  - with TICK_SECRET set (wrangler secret put TICK_SECRET, the same value
 *    as INTERNAL_TICK_SECRET on Render), it also calls /internal/tick, the
 *    server's pass that sends hobby reminders to browsers by web push.
 *
 * The Android app does not need the tick: it schedules its own reminders
 * on the phone (frontend/src/reminders.js).
 */
const API = "https://tunemate-oeko.onrender.com";

async function hit(path, init = {}) {
  const started = Date.now();
  try {
    const response = await fetch(API + path, {
      ...init,
      headers: { "user-agent": "TuneMate-keepalive", ...(init.headers || {}) },
      cf: { cacheTtl: 0 },
    });
    return `${path} ${response.status} in ${Date.now() - started} ms`;
  } catch (error) {
    return `${path} failed: ${error.message}`;
  }
}

async function run(env) {
  const results = [await hit("/health")];
  if (env.TICK_SECRET) {
    results.push(await hit("/api/v1/internal/tick", {
      method: "POST", headers: { "X-Tick-Secret": env.TICK_SECRET },
    }));
  } else {
    results.push("tick skipped: TICK_SECRET not set");
  }
  return results;
}

export default {
  async scheduled(event, env, ctx) {
    ctx.waitUntil(run(env).then((r) => console.log("keep-alive", r.join(" | "))));
  },
  // Opening the Worker's URL runs one pass by hand and shows the result.
  async fetch(request, env) {
    return new Response(`TuneMate keep-alive:\n${(await run(env)).join("\n")}\n`,
      { headers: { "content-type": "text/plain" } });
  },
};
