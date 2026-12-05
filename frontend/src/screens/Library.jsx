import { Card, Empty, Section } from "../components/Bits.jsx";
import { ArrowDownToLine, AudioLines, Heart, Music, Plus } from "lucide-react";
import { useDownloadCount } from "../offline/downloads.js";
import { usePlayer } from "../player/PlayerProvider.jsx";

/* Your Library: the playlists the listener made, plus Liked Songs.
 *
 * Hobby playlists are not here. They live under AI Recommendations,
 * because the system owns those and rebuilds them; this page is only
 * what the listener keeps.
 */
export default function Library({ playlists, onOpen, onCreate, onLiked,
                                  onExplore, onDownloads, onRecordings }) {
  const { likedCount } = usePlayer();
  const savedCount = useDownloadCount();

  return (
    <>
      <div className="page-head">
        <p className="eyebrow">Library</p>
        <h1>Your library</h1>
      </div>

      <Section title="Saved">
        <div className="grid">
          <Card
            title="Liked Songs"
            subtitle={`${likedCount} ${likedCount === 1 ? "song" : "songs"}`}
            icon={<Heart size={34} strokeWidth={1.8} />}
            onOpen={onLiked}
          />
          {onDownloads && (
            <Card
              title="Downloads"
              subtitle={`${savedCount} ${savedCount === 1 ? "song" : "songs"} on this device`}
              icon={<ArrowDownToLine size={34} strokeWidth={1.8} />}
              onOpen={onDownloads}
            />
          )}
          {onRecordings && (
            <Card
              title="Recorded Songs"
              subtitle="Songs you recorded"
              icon={<AudioLines size={34} strokeWidth={1.8} />}
              onOpen={onRecordings}
            />
          )}
          {playlists.map((playlist) => (
            <Card
              key={playlist.id}
              title={playlist.name}
              subtitle={`${playlist.track_count} ${
                playlist.track_count === 1 ? "song" : "songs"}`}
              cover={playlist.cover_url}
              icon={<Music size={34} strokeWidth={1.8} />}
              onOpen={() => onOpen(playlist.id)}
            />
          ))}
        </div>
      </Section>

      {playlists.length === 0 && (
        <Empty
          icon={<Plus size={34} strokeWidth={1.8} />}
          title="No playlists of your own yet"
          action={
            <div className="row" style={{ justifyContent: "center" }}>
              <button className="btn" onClick={onCreate}>Create playlist</button>
              <button className="btn ghost" onClick={onExplore}>
                Browse music
              </button>
            </div>
          }
        >
          Create one and add songs.
        </Empty>
      )}
    </>
  );
}
