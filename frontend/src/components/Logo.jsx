import { useId } from "react";
import { LOGO } from "./logoGeometry.js";

/* The TuneMate mark: a record with its grooves, a tonearm, and a hand on
 * it, drawn in currentColor.
 *
 * The geometry comes from mobile/scripts/vinyl_logo.py, the same source as
 * the app icons and the launch intro, so every logo matches. The hand is
 * cut out of the grooves (an SVG mask) and outlined in the same line.
 *
 * `live` spins the record under the hand, slowly (sign-in, waking screen).
 * Below 48 px only every other groove is drawn, so it stays crisp.
 */
const [CX, CY] = LOGO.centre;

export default function Logo({ size = 28, live = false, className = "", title }) {
  const id = useId().replace(/:/g, "");
  const compact = size < 48;
  const keep = 100 - LOGO.gapDeg / 3.6;
  const [mr, m0, m1, mw] = LOGO.mark;
  const rad = (a) => (a * Math.PI) / 180;
  const markPath = `M${CX + mr * Math.cos(rad(m0))} ${CY + mr * Math.sin(rad(m0))}`
    + `A${mr} ${mr} 0 0 1 ${CX + mr * Math.cos(rad(m1))} ${CY + mr * Math.sin(rad(m1))}`;
  const [px, py, pr, pw] = LOGO.pivot;
  const [[ax, ay], [bx, by], aw] = LOGO.arm;
  const [hx, hy, hw, hh, hr] = LOGO.head;
  const outline = LOGO.outlineWidth * (compact ? 1.6 : 1);

  const capsules = (extra) => LOGO.hand.map(([[x1, y1], [x2, y2], w], i) => (
    <line key={i} x1={x1} y1={y1} x2={x2} y2={y2} strokeWidth={w + extra} />
  ));

  return (
    <svg viewBox="0 0 400 400" width={size} height={size}
         className={`logo ${live ? "logo-live" : ""} ${className}`}
         fill="none" stroke="currentColor"
         role={title ? "img" : undefined} aria-label={title}
         aria-hidden={title ? undefined : true}>
      <defs>
        <mask id={`${id}-cut`} maskUnits="userSpaceOnUse" x="0" y="0" width="400" height="400">
          <rect width="400" height="400" fill="#fff" stroke="none" />
          <g stroke="#000" strokeLinecap="round">{capsules(0)}</g>
        </mask>
        <clipPath id={`${id}-disc`}>
          <circle cx={CX} cy={CY} r={LOGO.outer[0] + 2} />
        </clipPath>
      </defs>

      <g mask={`url(#${id}-cut)`}>
        <g className="logo-disc">
          <circle cx={CX} cy={CY} r={LOGO.outer[0]} strokeWidth={LOGO.outer[1] * (compact ? 1.4 : 1)} />
          {LOGO.grooves.map((r, i) => ((!compact || i % 2 === 0) && (
            <circle key={r} cx={CX} cy={CY} r={r} pathLength="100"
                    strokeWidth={LOGO.grooveWidth * (compact ? 1.9 : 1)}
                    strokeDasharray={`${keep} ${100 - keep}`}
                    transform={`rotate(${LOGO.gaps[i] + LOGO.gapDeg / 2} ${CX} ${CY})`} />
          )))}
          <circle cx={CX} cy={CY} r={LOGO.label[0]} strokeWidth={LOGO.label[1] * (compact ? 1.5 : 1)} />
          <path d={markPath} strokeWidth={mw} strokeLinecap="round" />
          <circle cx={CX} cy={CY} r={LOGO.spindle} fill="currentColor" stroke="none" />
        </g>
      </g>

      <g clipPath={`url(#${id}-disc)`} mask={`url(#${id}-cut)`} strokeLinecap="round">
        {capsules(2 * outline)}
      </g>

      <g strokeLinecap="round">
        <circle cx={px} cy={py} r={pr} strokeWidth={pw * (compact ? 1.4 : 1)} />
        <line x1={ax} y1={ay} x2={bx} y2={by} strokeWidth={aw * (compact ? 1.4 : 1)} />
        <rect x={hx} y={hy} width={hw} height={hh} rx={hr}
              fill="var(--logo-accent, #a78bfa)" stroke="none" />
      </g>
    </svg>
  );
}
