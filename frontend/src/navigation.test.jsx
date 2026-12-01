import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { act, cleanup, fireEvent, render, renderHook, screen, waitFor } from "@testing-library/react";
import { useState } from "react";
import { useEntryState, useHashRoute, useHistoryOverlay } from "./navigation.js";
import useEdgeSwipe from "./useEdgeSwipe.js";

/* The scenarios from the brief, on the real browser history API (jsdom).
 * The app uses back() for every kind of back: Android's system Back, the
 * edge swipe and its own buttons; the browser's Back moves history itself. */

const pause = (ms = 350) => new Promise((r) => setTimeout(r, ms));   // > BACK_GAP between gestures

function setup() {
  return renderHook(() => {
    const [route, go, back, direction] = useHashRoute();
    const [playerOpen, setPlayerOpen] = useState(false);
    const [openPlayer, closePlayer] = useHistoryOverlay("player", playerOpen, setPlayerOpen);
    return { route, go, back, direction, playerOpen, openPlayer, closePlayer };
  });
}
const name = (result) => result.current.route.name;

// Each test is a fresh session, and starts after the previous test's last
// back has passed the "one gesture, one back" window.
beforeEach(async () => { window.history.replaceState(null, "", "/"); await pause(350); });
afterEach(cleanup);

describe("going back through screens", () => {
  it("Home → Profile → Liked Songs → Back → Profile → Back → Home", async () => {
    const { result } = setup();
    expect(name(result)).toBe("home");
    act(() => result.current.go("profile"));
    await waitFor(() => expect(name(result)).toBe("profile"));
    act(() => result.current.go("liked"));
    await waitFor(() => expect(name(result)).toBe("liked"));

    let handled;
    act(() => { handled = result.current.back(); });
    expect(handled).toBe(true);
    await waitFor(() => expect(name(result)).toBe("profile"));
    expect(result.current.direction).toBe("back");
    await pause();
    act(() => { handled = result.current.back(); });
    await waitFor(() => expect(name(result)).toBe("home"));
    await pause();
    // On Home with nothing behind it: "nowhere to go" (the Android app then
    // goes to the background); never earlier.
    act(() => { handled = result.current.back(); });
    expect(handled).toBe(false);
  });

  it("Home → Browse → Regional → Language → Back ×3 → Home", async () => {
    const { result } = setup();
    for (const [n, id, extra] of [["browse"], ["regional"], ["regional", "", "hi"]]) {
      act(() => result.current.go(n, id, extra));
      await waitFor(() => expect(window.location.hash).toContain(n));
    }
    await waitFor(() => expect(result.current.route).toMatchObject({ name: "regional", extra: "hi" }));
    const seen = [];
    for (let i = 0; i < 3; i += 1) {
      act(() => { result.current.back(); });
      await pause();
      seen.push(`${name(result)}${result.current.route.extra ? `/${result.current.route.extra}` : ""}`);
    }
    expect(seen).toEqual(["regional", "browse", "home"]);
  });

  it("one gesture reported twice (system back + edge swipe) goes back only once", async () => {
    const { result } = setup();
    act(() => result.current.go("profile"));
    await waitFor(() => expect(name(result)).toBe("profile"));
    act(() => result.current.go("liked"));
    await waitFor(() => expect(name(result)).toBe("liked"));
    act(() => { result.current.back(); result.current.back(); });
    await pause();
    expect(name(result)).toBe("profile");
  });

  it("opened straight onto an inner screen, Back goes to Home, then reports nowhere to go", async () => {
    window.history.replaceState(null, "", "/#/playlist/3");
    const { result } = setup();
    expect(name(result)).toBe("playlist");
    act(() => { result.current.back(); });
    expect(name(result)).toBe("home");
    await pause();
    let handled;
    act(() => { handled = result.current.back(); });
    expect(handled).toBe(false);
  });

  it("does not add an entry for the screen already shown", async () => {
    const { result } = setup();
    act(() => result.current.go("profile"));
    await waitFor(() => expect(name(result)).toBe("profile"));
    const length = window.history.length;
    act(() => result.current.go("profile"));
    await pause(50);
    expect(window.history.length).toBe(length);
  });
});

describe("the full-screen player", () => {
  it("Liked Songs → player → Back → Liked Songs, the player closed", async () => {
    const { result } = setup();
    act(() => result.current.go("liked"));
    await waitFor(() => expect(name(result)).toBe("liked"));
    act(() => result.current.openPlayer());
    expect(result.current.playerOpen).toBe(true);
    act(() => { result.current.back(); });
    await waitFor(() => expect(result.current.playerOpen).toBe(false));
    expect(name(result)).toBe("liked");
    await pause();
    act(() => { result.current.back(); });                    // and then on to Home
    await waitFor(() => expect(name(result)).toBe("home"));
  });

  it("closing it with its own button leaves no entry behind", async () => {
    const { result } = setup();
    act(() => result.current.go("mix", "reco:daily_mix"));
    await waitFor(() => expect(name(result)).toBe("mix"));
    act(() => result.current.openPlayer());
    act(() => result.current.closePlayer());
    await waitFor(() => expect(result.current.playerOpen).toBe(false));
    await pause();
    act(() => { result.current.back(); });
    await waitFor(() => expect(name(result)).toBe("home"));     // not back into the player
  });
});

describe("popups", () => {
  it("Back closes an open popup first, without leaving the screen", async () => {
    const { result } = setup();
    act(() => result.current.go("profile"));
    await waitFor(() => expect(name(result)).toBe("profile"));
    const scrim = document.createElement("div");
    scrim.className = "scrim";
    let closed = false;
    scrim.addEventListener("click", () => { closed = true; scrim.remove(); });
    document.body.appendChild(scrim);
    act(() => { result.current.back(); });
    expect(closed).toBe(true);
    await pause();
    expect(name(result)).toBe("profile");
  });
});

describe("page state per history entry", () => {
  function Filter() {
    const [value, setValue] = useEntryState("lang", "all");
    return <button onClick={() => setValue("hi")}>{value}</button>;
  }

  it("a choice made on a page is there again when coming back to it", () => {
    window.history.replaceState({ idx: 4 }, "", "/#/browse");
    const first = render(<Filter />);
    fireEvent.click(screen.getByRole("button", { name: "all" }));
    expect(screen.getByRole("button", { name: "hi" })).toBeTruthy();
    first.unmount();
    render(<Filter />);                                          // the page is rebuilt on return
    expect(screen.getByRole("button", { name: "hi" })).toBeTruthy();
  });

  it("another entry starts fresh", () => {
    window.history.replaceState({ idx: 5 }, "", "/#/browse");
    render(<Filter />);
    expect(screen.getByRole("button", { name: "all" })).toBeTruthy();
  });
});

describe("the edge swipe", () => {
  function swipe(target, fromX, toX) {
    const touch = (x) => ({ clientX: x, clientY: 300, target });
    fireEvent.touchStart(target, { touches: [touch(fromX)] });
    for (let x = fromX + 15; x <= toX; x += 15) fireEvent.touchMove(target, { touches: [touch(x)] });
    fireEvent.touchEnd(target, { touches: [] });
  }
  function Swipe({ onBack, children }) {
    useEdgeSwipe(onBack);
    return children;
  }

  it("a rightward swipe from the left edge goes back", () => {
    let backs = 0;
    render(<Swipe onBack={() => { backs += 1; }}><p>page</p></Swipe>);
    swipe(screen.getByText("page"), 10, 160);
    expect(backs).toBe(1);
  });

  it("a swipe starting away from the edge, or too short, does nothing", () => {
    let backs = 0;
    render(<Swipe onBack={() => { backs += 1; }}><p>page</p></Swipe>);
    swipe(screen.getByText("page"), 120, 300);
    swipe(screen.getByText("page"), 10, 40);
    expect(backs).toBe(0);
  });

  it("never fires on a slider, or on a row that can still scroll back", () => {
    let backs = 0;
    render(
      <Swipe onBack={() => { backs += 1; }}>
        <input type="range" aria-label="Seek" />
        <div className="hs-track" data-testid="row"><span>song</span></div>
      </Swipe>,
    );
    swipe(screen.getByLabelText("Seek"), 10, 160);
    const row = screen.getByTestId("row");
    Object.defineProperty(row, "scrollLeft", { value: 120, configurable: true });
    swipe(screen.getByText("song"), 10, 160);
    expect(backs).toBe(0);
  });

  it("works over a row that is already at its start", () => {
    let backs = 0;
    render(
      <Swipe onBack={() => { backs += 1; }}>
        <div className="hs-track"><span>song</span></div>
      </Swipe>,
    );
    swipe(screen.getByText("song"), 10, 160);
    expect(backs).toBe(1);
  });
});
