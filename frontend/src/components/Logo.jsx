/* The TuneMate mark: two equaliser bars over a smile.
 *
 * One geometry everywhere: this component, the launch intro in index.html
 * and the app icons drawn by mobile/scripts/make_icons.py all use the same
 * shapes in the same 324 x 300 box. The smile is the band between two
 * circular arcs, closed with round caps. It draws in currentColor.
 *
 * `live` makes the bars move like an equaliser (the waking screen).
 */
export const LOGO_VIEWBOX = "0 0 324 300";
export const LOGO_SMILE =
  "M23 183A252.7 252.7 0 0 0 299 183A15.7 15.7 0 0 1 313 211"
  + "A183.1 183.1 0 0 1 9 211A15.7 15.7 0 0 1 23 183Z";

export default function Logo({ size = 28, live = false, className = "", title }) {
  return (
    <svg viewBox={LOGO_VIEWBOX} width={size} height={(size * 300) / 324}
         className={`logo ${live ? "logo-live" : ""} ${className}`}
         fill="currentColor"
         role={title ? "img" : undefined} aria-label={title}
         aria-hidden={title ? undefined : true}>
      <rect className="logo-bar b1" x="79" y="78" width="64" height="94" rx="18" />
      <rect className="logo-bar b2" x="172" y="10" width="64" height="162" rx="18" />
      <path className="logo-smile" d={LOGO_SMILE} />
    </svg>
  );
}
