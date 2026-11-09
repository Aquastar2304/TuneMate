import { Card, Empty, Section } from "../components/Bits.jsx";
import { usePlayer } from "../player/PlayerProvider.jsx";

/* Your Library: the playlists the listener made, plus Liked Songs.
 *
 * Hobby playlists are not here. They live under AI Recommendations,
 * because the system owns those and rebuilds them; this page is only
 * what the listener keeps.
 */
export default function Library({ playlists, onOpen, onCreate, onLiked,
                                  onExplore }) {
  const { likedCount } = usePlayer();

  return (
    <>
      <div className="page-head">
        <p className="eyebrow">Library</p>
        <h1>Your library</h1>
        <p className="lede">
          Playlists you built yourself. Your hobby playlists are kept
          separately, under AI Recommendations, because those are rebuilt
          whenever your routine changes.
        </p>
      </div>

      <Section title="Saved">
        <div className="grid">
          <Card
            title="Liked Songs"
            subtitle={`${likedCount} ${likedCount === 1 ? "song" : "songs"}`}
            icon="&#9829;"
            onOpen={onLiked}
          />
          {playlists.map((playlist) => (
            <Card
              key={playlist.id}
              title={playlist.name}
              subtitle={`${playlist.track_count} ${
                playlist.track_count === 1 ? "song" : "songs"}`}
              cover={playlist.cover_url}
              icon="&#9835;"
              onOpen={() => onOpen(playlist.id)}
            />
          ))}
        </div>
      </Section>

      {playlists.length === 0 && (
        <Empty
          icon="&#43;"
          title="No playlists of your own yet"
          action={
            <div className="row" style={{ justifyContent: "center" }}>
              <button className="btn" onClick={onCreate}>Create playlist</button>
              <button className="btn ghost" onClick={onExplore}>
                Explore music
              </button>
            </div>
          }
        >
          Build one from scratch, or add songs to a new playlist straight
          from Explore Music.
        </Empty>
      )}
    </>
  );
}
