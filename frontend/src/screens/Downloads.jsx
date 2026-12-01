import { useEffect, useMemo, useState } from "react";
import { ArrowDownToLine, HardDrive, RefreshCw, Trash2, WifiOff } from "lucide-react";
import TrackList from "../components/TrackList.jsx";
import { Confirm, Empty, PlayBar } from "../components/Bits.jsx";
import { downloads, formatBytes, useDownloads } from "../offline/downloads.js";

/* Downloads (Phase 1b): the songs kept on this device.
 *
 * Also the whole app when there is no connection: everything here plays
 * from the saved files, so it works with the phone in flight mode.
 * Offline, likes and "add to playlist" are hidden: they need the server.
 */
export default function Downloads({ offline = false, onExplore, onRetry }) {
  const state = useDownloads();
  // A new list whenever something is saved or removed.
  const tracks = useMemo(() => downloads.list(), [state.saved]);  // eslint-disable-line react-hooks/exhaustive-deps
  const [asking, setAsking] = useState(false);
  const [space, setSpace] = useState(null);
  const saving = state.progress.size;

  useEffect(() => {
    let live = true;
    navigator.storage?.estimate?.()
      .then((estimate) => { if (live) setSpace(estimate); })
      .catch(() => {});
    return () => { live = false; };
  }, [state.count]);

  const free = space?.quota ? Math.max(0, space.quota - (space.usage || 0)) : null;
  const context = { kind: "downloads", name: "Downloads" };

  return (
    <>
      <div className="hero">
        <span className="hero-art" aria-hidden="true"
              style={{ background: "linear-gradient(145deg, #0ea5e9, #6366f1)" }}>
          <ArrowDownToLine size={64} strokeWidth={1.6} />
        </span>
        <div className="hero-meta">
          <p className="eyebrow">{offline ? "Offline" : "Library"}</p>
          <h1>Downloads</h1>
          <p className="hero-sub">
            {state.count} {state.count === 1 ? "song" : "songs"} · {formatBytes(state.bytes)} on this device
          </p>
        </div>
      </div>

      {offline && (
        <div className="notice dl-offline" role="status">
          <WifiOff size={18} aria-hidden="true" />
          <span>You're offline. Your downloaded songs still play.</span>
          {onRetry && (
            <button className="btn ghost small" onClick={onRetry}>
              <RefreshCw size={14} /> Try again
            </button>
          )}
        </div>
      )}

      {saving > 0 && (
        <p className="dl-saving" role="status">
          Downloading {saving === 1 ? "1 song" : `${saving} songs`}…
        </p>
      )}

      {tracks.length === 0 ? (
        <Empty
          icon={<ArrowDownToLine size={34} strokeWidth={1.8} />}
          title={offline ? "Nothing downloaded on this device" : "No downloads yet"}
          action={!offline && onExplore && (
            <button className="btn" onClick={onExplore}>Explore music</button>
          )}
        >
          {offline
            ? "Connect to the internet to listen, and download songs to play them anywhere."
            : "Tap the download button on a song, or Download on a playlist, to listen without internet."}
        </Empty>
      ) : (
        <>
          <PlayBar tracks={tracks} context={context} download={false} />
          <TrackList tracks={tracks} context={context} readOnly={offline}
                     onRemove={(track) => downloads.remove(track.id).catch(() => {})}
                     removeTitle="Remove download" removeAlways />

          <div className="dl-foot">
            <span className="dl-space">
              <HardDrive size={15} aria-hidden="true" />
              {formatBytes(state.bytes)} used by downloads
              {free != null && ` · about ${formatBytes(free)} free for TuneMate`}
            </span>
            <button className="btn ghost small danger-text" onClick={() => setAsking(true)}>
              <Trash2 size={15} /> Remove all downloads
            </button>
          </div>
        </>
      )}

      {asking && (
        <Confirm
          title="Remove all downloads?"
          body={`${state.count} ${state.count === 1 ? "song" : "songs"} (${formatBytes(state.bytes)}) will be deleted from this device. You can download them again while online.`}
          confirmLabel="Remove all"
          onConfirm={() => { setAsking(false); downloads.removeAll().catch(() => {}); }}
          onCancel={() => setAsking(false)}
        />
      )}
    </>
  );
}
