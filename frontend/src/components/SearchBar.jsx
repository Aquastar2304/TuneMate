import { useEffect, useRef, useState } from "react";
import { Search, X } from "lucide-react";

/* The one search box, in the top bar on every screen.
 *
 * Tapping it opens Search, which shows Browse while the box is empty.
 * Typing shows results there as you go (after a short pause, and without
 * adding a history entry per letter, so Back leaves Search in one step).
 * Clearing it goes back to Browse. Enter hides the phone's keyboard so the
 * results are not covered.
 */
export default function SearchBar({ value = "", active = false, onOpen, onQuery }) {
  const [term, setTerm] = useState(value);
  const input = useRef(null);
  const typed = useRef(false);

  // Follow the address: Back to another page empties the box; returning to
  // a search shows its words again.
  useEffect(() => { if (!typed.current) setTerm(active ? value : ""); }, [value, active]);

  useEffect(() => {
    if (!typed.current) return undefined;
    const timer = setTimeout(() => { typed.current = false; onQuery(term.trim()); }, 260);
    return () => clearTimeout(timer);
  }, [term]);   // eslint-disable-line react-hooks/exhaustive-deps

  return (
    <div className="search-wrap">
      <form role="search" onSubmit={(e) => { e.preventDefault(); input.current?.blur(); }}>
        <span className="glass" aria-hidden="true"><Search size={16} /></span>
        <input
          ref={input}
          className="search-input"
          type="search"
          enterKeyHint="search"
          value={term}
          placeholder="Songs, artists or genres"
          aria-label="Search music"
          onFocus={() => { if (!active) onOpen(); }}
          onChange={(e) => { typed.current = true; setTerm(e.target.value); }}
        />
        {term && (
          <button type="button" className="search-clear" aria-label="Clear search"
                  onClick={() => { typed.current = false; setTerm(""); onQuery(""); input.current?.focus(); }}>
            <X size={15} />
          </button>
        )}
      </form>
    </div>
  );
}
