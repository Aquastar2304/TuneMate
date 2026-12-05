import Logo from "./Logo.jsx";
import {
  ArrowDownToLine, AudioLines, BarChart3, Heart, Home, Library, ListMusic, MapPin, Mic, Plus, Sparkles,
} from "lucide-react";
import { usePlayer } from "../player/PlayerProvider.jsx";

/* Left navigation on desktop, a tab bar on phones. Discover is the shared
 * catalogue; "For your hobbies" is what the language pipeline built from
 * the routine the listener described. */

const DISCOVER = [
  { id: "home",    Icon: Home,       label: "Home" },
  { id: "record",  Icon: Mic,        label: "Record" },
  { id: "regional", Icon: MapPin,    label: "Regional" },
];
const PERSONAL = [
  { id: "ai", Icon: Sparkles, label: "AI Recommendations" },
  { id: "insights", Icon: BarChart3, label: "Listening insights" },
];
const LIBRARY = [
  { id: "library", Icon: Library, label: "Your Library" },
  { id: "liked",   Icon: Heart,   label: "Liked Songs" },
  { id: "downloads", Icon: ArrowDownToLine, label: "Downloads" },
  { id: "recordings", Icon: AudioLines, label: "Recorded Songs" },
];

function Item({ item, active, onGo, count }) {
  const { Icon } = item;
  return (
    <button className={`nav-item ${active ? "active" : ""}`}
            onClick={() => onGo(item.id)}
            aria-current={active ? "page" : undefined}>
      <span className="ico" aria-hidden="true">
        <Icon size={20} strokeWidth={active ? 2.4 : 2} />
      </span>
      <span>{item.label}</span>
      {count > 0 && <span className="count">{count}</span>}
    </button>
  );
}

export default function Sidebar({ route, onGo, playlists, onCreate }) {
  const { likedCount } = usePlayer();
  return (
    <nav className="nav" aria-label="Main">
      <div className="brand">
        <span className="mark" aria-hidden="true"><Logo size={19} /></span>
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
                active={route.name === item.id || (item.id === "ai" && route.name === "hobby")} />
        ))}
      </div>

      <div className="nav-group">
        <p className="nav-label">Your library</p>
        {LIBRARY.map((item) => (
          <Item key={item.id} item={item} onGo={onGo} active={route.name === item.id}
                count={item.id === "liked" ? likedCount : 0} />
        ))}
        <button className="nav-item" onClick={onCreate}>
          <span className="ico create" aria-hidden="true"><Plus size={18} strokeWidth={2.4} /></span>
          <span>Create Playlist</span>
        </button>
      </div>

      {playlists.length > 0 && (
        <div className="nav-group nav-scroll">
          <p className="nav-label">Playlists</p>
          {playlists.map((playlist) => (
            <button key={playlist.id}
                    className={`nav-item ${route.name === "playlist" && route.id === playlist.id ? "active" : ""}`}
                    onClick={() => onGo("playlist", playlist.id)} title={playlist.name}>
              {playlist.cover_url
                ? <img className="nav-thumb" src={playlist.cover_url} alt="" />
                : <span className="ico" aria-hidden="true"><ListMusic size={18} /></span>}
              <span>{playlist.name}</span>
            </button>
          ))}
        </div>
      )}
    </nav>
  );
}

/* The phone version: five destinations, thumb-reachable. Search is the
 * box at the top of every screen, so its place here went to Record. */
export function TabBar({ route, onGo }) {
  const tabs = [
    { id: "home",    Icon: Home,       label: "Home" },
    { id: "record",  Icon: Mic,        label: "Record" },
    { id: "regional", Icon: MapPin,    label: "Regional" },
    { id: "ai",      Icon: Sparkles,   label: "For you" },
    { id: "library", Icon: Library,    label: "Library" },
  ];
  return (
    <nav className="tabbar" aria-label="Sections">
      {tabs.map(({ id, Icon, label }) => {
        const active = route.name === id || (id === "ai" && route.name === "hobby")
          || (id === "library" && ["downloads", "recordings"].includes(route.name));
        return (
          <button key={id} className={active ? "active" : ""} onClick={() => onGo(id)}
                  aria-current={active ? "page" : undefined}>
            <span className="ico" aria-hidden="true">
              <Icon size={22} strokeWidth={active ? 2.4 : 1.9} />
            </span>
            {label}
          </button>
        );
      })}
    </nav>
  );
}
