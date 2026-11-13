/* Keeps the TuneMate API awake.
 *
 * Render's free plan puts the server to sleep after 15 minutes without a
 * request, and the next visitor waits up to a minute for it to start. This
 * Cloudflare Worker runs on a schedule (wrangler.toml) and calls /health
 * every 10 minutes, so the server never goes quiet long enough to sleep.
 * /health touches no database, so the ping costs nothing else.
 */
const HEALTH = "https://tunemate-oeko.onrender.com/health";

async function ping() {
  const started = Date.now();
  try {
    const response = await fetch(HEALTH, {
      headers: { "user-agent": "TuneMate-keepalive" },
      cf: { cacheTtl: 0 },
    });
    return `${response.status} in ${Date.now() - started} ms`;
  } catch (error) {
    return `failed: ${error.message}`;
  }
}

export default {
  async scheduled(event, env, ctx) {
    ctx.waitUntil(ping().then((result) => console.log("keep-alive", result)));
  },
  // Opening the Worker's URL runs one ping by hand and shows the result.
  async fetch() {
    return new Response(`TuneMate keep-alive: ${await ping()}\n`,
      { headers: { "content-type": "text/plain" } });
  },
};
