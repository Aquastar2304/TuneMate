import { useState } from "react";
import { Sparkles } from "lucide-react";
import TrackList from "../components/TrackList.jsx";
import { Empty, Loading, PlayBar } from "../components/Bits.jsx";
import { MixCover, WhySheet } from "../components/MixParts.jsx";
import { findMix, notForMe, useMixes } from "../mixes.js";

/* One "Made Just For You" collection or daily playlist.
 *
 * Every song says why it is there; tapping that opens "Why this song?".
 * "Not for me" takes a song out of every list, for good.
 */
export default function Mix({ mixId, onBack, onAddTo }) {
  const state = useMixes();
  const mix = findMix(state, mixId);
  const [why, setWhy] = useState(null);
  const daily = String(mixId).startsWith("daily:");

  if (!mix) {
    if (state.loading || !state.loaded) return <Loading label="Loading your mix" />;
    return (
      <Empty icon={<Sparkles size={34} strokeWidth={1.8} />} title="This mix isn't here today"
             action={<button className="btn" onClick={onBack}>Back to Home</button>}>
        Mixes are made fresh each day. Today's are on Home.
      </Empty>
    );
  }

  const context = { kind: "mix", id: mix.key, name: mix.title };
  return (
    <>
      <div className="hero">
        <MixCover mix={mix} className="hero-art" />
        <div className="hero-meta">
          <p className="eyebrow">{daily ? "Daily playlist" : "Made just for you"}</p>
          <h1>{mix.title}</h1>
          <p className="hero-sub">{mix.subtitle} · {mix.tracks.length} songs · made today</p>
        </div>
      </div>

      <PlayBar tracks={mix.tracks} context={context} />
      <TrackList tracks={mix.tracks} context={context} onAddTo={onAddTo}
                 noteFor={(t) => t.reason ? { text: t.reason.text, onClick: () => setWhy(t) } : null}
                 onNotForMe={(t) => notForMe(t.id).catch(() => {})} />
      <p className="mix-foot">
        Tap a reason to see why a song was picked. "Not for me" removes it from every mix, for good.
      </p>

      {why && <WhySheet track={why} onClose={() => setWhy(null)} />}
    </>
  );
}
