import { beforeEach } from "vitest";

// Each test starts with a fresh session: pages remember choices per history
// entry in sessionStorage (navigation.js), and one test's choices must not
// leak into the next.
beforeEach(() => {
  try { sessionStorage.clear(); } catch { /* not available */ }
  // Nor the "reopen on the last screen" memory (navigation.js).
  try { localStorage.removeItem("tm-last-route"); } catch { /* not available */ }
  window.history.replaceState(null, "", "/");
});
