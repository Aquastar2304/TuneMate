import { useEffect, useState } from "react";
import { BarChart3, Bell, BellRing, CheckCheck, ListMusic, Sparkles, UserRound } from "lucide-react";
import { api } from "../api.js";
import { Empty, Loading } from "../components/Bits.jsx";

/* Notifications: what TuneMate has to tell you, newest first.
 *
 * Every row was written by the server when it happened (mixes made, a
 * reminder sent, a monthly recap ready, an account change). Tapping one
 * marks it read and opens where it points. Unread ones are marked and
 * counted on the bell in the top bar.
 */

const ICONS = { mixes: Sparkles, daily: ListMusic, reminder: BellRing, recap: BarChart3,
                playlist: ListMusic, account: UserRound };

function when(text) {
  const date = new Date(String(text).replace(" ", "T") + "Z");
  if (Number.isNaN(date.getTime())) return "";
  const minutes = Math.round((Date.now() - date.getTime()) / 60000);
  if (minutes < 1) return "Just now";
  if (minutes < 60) return `${minutes} min ago`;
  const hours = Math.round(minutes / 60);
  if (hours < 24) return `${hours} h ago`;
  return date.toLocaleDateString(undefined, { day: "numeric", month: "short" });
}

export default function Notifications({ onGo, onUnread = () => {} }) {
  const [data, setData] = useState(null);
  const [problem, setProblem] = useState(null);

  useEffect(() => {
    api.notifications()
      .then((body) => { setData(body); onUnread(body.unread); })
      .catch((error) => setProblem(error.message));
  }, []);   // eslint-disable-line react-hooks/exhaustive-deps

  const open = async (n) => {
    if (!n.read_at) {
      setData((d) => ({ unread: Math.max(0, d.unread - 1),
                        items: d.items.map((x) => (x.id === n.id ? { ...x, read_at: "now" } : x)) }));
      api.readNotification(n.id).then((r) => onUnread(r.unread)).catch(() => {});
    }
    if (n.link) onGo(n.link);
  };

  const readAll = async () => {
    setData((d) => ({ unread: 0, items: d.items.map((x) => ({ ...x, read_at: x.read_at || "now" })) }));
    onUnread(0);
    api.readAllNotifications().catch(() => {});
  };

  return (
    <>
      <div className="page-head nt-head">
        <div>
          <p className="eyebrow">Notifications</p>
          <h1>What's new</h1>
        </div>
        {data?.unread > 0 && (
          <button className="btn ghost small" onClick={readAll}>
            <CheckCheck size={16} /> Mark all read
          </button>
        )}
      </div>

      {problem && <div className="notice warn">{problem}</div>}
      {!data && !problem && <Loading label="Loading notifications" />}
      {data && data.items.length === 0 && (
        <Empty icon={<Bell size={34} strokeWidth={1.8} />} title="Nothing yet">
          New mixes, reminders and your monthly recap will show up here.
        </Empty>
      )}
      {data && data.items.length > 0 && (
        <ul className="nt-list">
          {data.items.map((n) => {
            const Icon = ICONS[n.kind] || Bell;
            return (
              <li key={n.id}>
                <button className={`nt-item ${n.read_at ? "" : "unread"}`} onClick={() => open(n)}>
                  <span className="nt-icon" aria-hidden="true"><Icon size={18} /></span>
                  <span className="nt-text">
                    <strong>{n.title}</strong>
                    {n.body && <small>{n.body}</small>}
                  </span>
                  <span className="nt-when">{when(n.created_at)}</span>
                  {!n.read_at && <span className="nt-dot" aria-label="Unread" />}
                </button>
              </li>
            );
          })}
        </ul>
      )}
    </>
  );
}
