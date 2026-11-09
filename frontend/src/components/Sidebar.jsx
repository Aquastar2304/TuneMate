import { usePlayer } from "../player/PlayerProvider.jsx";

/* Left navigation on desktop, a tab bar on phones.
 *
 * The two experiences are kept visibly apart, as section 2 asks: Discover
 * is the shared catalogue, while "For your hobbies" is what the language
 * pipeline built from the routine the listener described.
 */

const DISCOVER = [
  { id: "home",    icon: "\u2302", label: "Home" },
  { id: "explore", icon: "\u266B", label: "Explore Music" },
  { id: "browse",  icon: "\u25A6", label: "Browse Categories" },
];

const PERSONAL = [
  { id: "ai", icon: "\u2726", label: "AI Recommendations" },
];

const LIBRARY = [
  { id: "library", icon: "\u25A4", label: "Your Library" },
  { id: "liked",   icon: "\u2665", label: "Liked Songs" },
];

function Item({ item, active, onGo, count }) {
  return (
    <button
      className={`nav-item ${active ? "active" : ""}`}
      onClick={() => onGo(item.id)}
      aria-current={active ? "page" : undefined}
    >
      <span className="ico" aria-hidden="true">{item.icon}</span>
      <span>{item.label}</span>
      {count !== undefined && count > 0 && (
        <span className="count">{count}</span>
      )}
    </button>
  );
}

export default function Sidebar({ route, onGo, playlists, onCreate }) {
  const { likedCount } = usePlayer();

  return (
    <nav className="nav" aria-label="Main">
      <div className="brand">
        <span className="mark" aria-hidden="true">&#9835;</span>
        <span>TuneMate</span>
      </div>

      <div className="nav-group">
        {DISCOVER.map((item) => (
          <Item key={item.id} item={item} onGo={onGo}
                active={route.name === item.id} />
        ))}
      </div>

      <div className="nav-group">
        <p className="nav-label">For your hobbies</p>
        {PERSONAL.map((item) => (
          <Item key={item.id} item={item} onGo={onGo}
                active={route.name === item.id || route.name === "hobby"} />
        ))}
      </div>

      <div className="nav-group">
        <p className="nav-label">Your library</p>
        {LIBRARY.map((item) => (
          <Item key={item.id} item={item} onGo={onGo}
                active={route.name === item.id}
                count={item.id === "liked" ? likedCount : undefined} />
        ))}
        <button className="nav-item" onClick={onCreate}>
          <span className="ico" aria-hidden="true">&#43;</span>
          <span>Create Playlist</span>
        </button>
      </div>

      {playlists.length > 0 && (
        <div className="nav-group nav-scroll">
          <p className="nav-label">Playlists</p>
          {playlists.map((playlist) => (
            <button
              key={playlist.id}
              className={`nav-item ${route.name === "playlist"
                && route.id === playlist.id ? "active" : ""}`}
              onClick={() => onGo("playlist", playlist.id)}
              title={playlist.name}
            >
              <span className="ico" aria-hidden="true">&#9834;</span>
              <span>{playlist.name}</span>
            </button>
          ))}
        </div>
      )}
    </nav>
  );
}

/* The phone version: five destinations, thumb-reachable. */
export function TabBar({ route, onGo }) {
  const tabs = [
    { id: "home",    icon: "\u2302", label: "Home" },
    { id: "explore", icon: "\u266B", label: "Explore" },
    { id: "browse",  icon: "\u25A6", label: "Browse" },
    { id: "ai",      icon: "\u2726", label: "For you" },
    { id: "library", icon: "\u25A4", label: "Library" },
  ];
  return (
    <nav className="tabbar" aria-label="Sections">
      {tabs.map((tab) => (
        <button
          key={tab.id}
          className={route.name === tab.id ? "active" : ""}
          onClick={() => onGo(tab.id)}
          aria-current={route.name === tab.id ? "page" : undefined}
        >
          <span className="ico" aria-hidden="true">{tab.icon}</span>
          {tab.label}
        </button>
      ))}
    </nav>
  );
}
