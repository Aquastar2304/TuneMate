import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";

vi.mock("../player/PlayerProvider.jsx", () => ({ usePlayer: () => ({ playTracks: vi.fn() }) }));
vi.mock("../api.js", () => ({
  api: { insights: vi.fn(), recap: vi.fn(), preferences: vi.fn() },
}));

import { api } from "../api.js";
import Insights, { listenTime } from "./Insights.jsx";

const track = { id: 5, title: "Janapada", artist: "Asha", playable: true, cover_url: null,
                audio_url: "https://a.invalid/5.mp3", regions: [], languages: [], styles: [] };
const hours = Array(24).fill(0);
hours[9] = 400;
hours[21] = 10;

const DATA = {
  period: "all", since: "2026-11-02 03:30:00", timezone: "Asia/Kolkata",
  totals: { seconds: 410, plays: 3, tracks: 2, artists: 2, completes: 2, skips: 1, days_active: 2 },
  top_tracks: [{ track, plays: 2, seconds: 400 }],
  top_artists: [{ name: "Asha", plays: 2, seconds: 400 }],
  genres: [{ key: "folk", label: "Folk", seconds: 400, share: 0.976 }],
  languages: [{ key: "kn", label: "Kannada", seconds: 400, share: 0.976 }],
  untagged_language_seconds: 10,
  regions: [], untagged_region_seconds: 410,
  hours, weekdays: [200, 210, 0, 0, 0, 0, 0],
  months: [{ month: "2026-11", seconds: 410, plays: 3 }],
  recap_months: ["2026-11"],
};

beforeEach(() => {
  api.insights.mockResolvedValue(DATA);
  api.preferences.mockResolvedValue({ personalisation_effective: true, personalisation_locked: null });
});
afterEach(cleanup);

describe("insights", () => {
  it("formats listening time the way people say it", () => {
    expect(listenTime(45)).toBe("45 s");
    expect(listenTime(410)).toBe("7 min");
    expect(listenTime(3 * 3600 + 20 * 60)).toBe("3 h 20 min");
    expect(listenTime(7200)).toBe("2 h");
  });

  it("shows the real numbers, from when counting started", async () => {
    render(<Insights onGo={() => {}} />);
    expect(await screen.findByText("7 min")).toBeTruthy();
    expect(screen.getByText(/Counted from/)).toBeTruthy();
    expect(screen.getByText("Janapada")).toBeTruthy();
    expect(screen.getByRole("img", { name: "Listening by hour of the day: most at 9 am, 7 min." })).toBeTruthy();
    // Untagged listening is reported, not guessed.
    expect(screen.getByText(/10 s of 7 min was music with no language recorded/)).toBeTruthy();
    expect(screen.getByText(/7 min of 7 min was music with no state recorded/)).toBeTruthy();
  });

  it("switches period", async () => {
    render(<Insights onGo={() => {}} />);
    await screen.findByText("7 min");
    fireEvent.click(screen.getByRole("tab", { name: "30 days" }));
    await waitFor(() => expect(api.insights).toHaveBeenLastCalledWith("30d"));
  });

  it("offers the month's recap", async () => {
    const onGo = vi.fn();
    render(<Insights onGo={onGo} />);
    fireEvent.click(await screen.findByRole("button", { name: /Your November in Music/ }));
    expect(onGo).toHaveBeenCalledWith("insights", "2026-11");
  });

  it("says so when nothing has been counted", async () => {
    api.insights.mockResolvedValue({ ...DATA, totals: { ...DATA.totals, plays: 0, seconds: 0 },
                                     top_tracks: [], recap_months: [] });
    render(<Insights onGo={() => {}} />);
    expect(await screen.findByText("Nothing counted yet")).toBeTruthy();
  });

  it("explains why nothing is counted for an under-18 account", async () => {
    api.preferences.mockResolvedValue({ personalisation_effective: false, personalisation_locked: "minor" });
    render(<Insights onGo={() => {}} />);
    expect(await screen.findByText(/isn't recorded for under-18 accounts/)).toBeTruthy();
  });
});

describe("the monthly recap", () => {
  it("tells the month's story", async () => {
    api.recap.mockResolvedValue({
      ...DATA, month: "2026-11", label: "November 2026", title: "Your November in Music",
      new_artists: ["Asha"], new_artist_count: 1, busiest_weekday: "Tuesday", peak_hour: 9,
      top_genre: "Folk", top_language: "Kannada", top_artist: "Asha", top_track_title: "Janapada",
    });
    render(<Insights month="2026-11" onGo={() => {}} />);
    expect(await screen.findByRole("heading", { name: "Your November in Music" })).toBeTruthy();
    expect(screen.getByText("Tuesday")).toBeTruthy();
    expect(screen.getByText("Kannada")).toBeTruthy();
    expect(screen.getByText("New to you: Asha")).toBeTruthy();
  });

  it("has no recap for a month without enough listening", async () => {
    api.recap.mockRejectedValue(Object.assign(new Error("Not enough"), { status: 404 }));
    const onGo = vi.fn();
    render(<Insights month="2026-10" onGo={onGo} />);
    expect(await screen.findByText("No recap for that month")).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "Back to insights" }));
    expect(onGo).toHaveBeenCalledWith("insights");
  });
});
