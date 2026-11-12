/* The Android app's native player (mobile/.../NativePlayerPlugin.java).
 *
 * Inside the app, the page hands the current track and play state to a
 * native service that keeps music going in the background and shows the
 * media controls on the notification shade and the lock screen. Presses
 * there come back as "remote" actions. In a normal browser there is no
 * native side, so this returns null and nothing changes.
 *
 * Uses the bridge Capacitor injects into the page, so the website does
 * not need to bundle any Capacitor code.
 */
export function nativePlayer() {
  const cap = typeof window !== "undefined" ? window.Capacitor : null;
  if (!cap || !cap.nativePromise || !cap.addListener) return null;
  if (cap.isNativePlatform && !cap.isNativePlatform()) return null;
  return {
    update: (state) =>
      cap.nativePromise("NativePlayer", "update", state).catch(() => {}),
    onRemote: (handler) =>
      cap.addListener("NativePlayer", "remote", (data) => handler(data && data.action)),
  };
}
