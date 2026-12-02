import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";

const playTracks = vi.fn();
vi.mock("../player/PlayerProvider.jsx", () => ({ usePlayer: () => ({ playTracks, likedCount: 0 }) }));
vi.mock("../api.js", () => ({
  api: { genres: vi.fn(), regionalOverview: vi.fn(), regionalTracks: vi.fn(), reference: vi.fn() },
}));

import { api } from "../api.js";
import Browse from "./Browse.jsx";
import Sidebar, { TabBar } from "../components/Sidebar.jsx";

const song = (id, title) => ({ id, title, artist: "Singer", playable: true,
  audio_url: `https://a.invalid/${id}.mp3`, cover_url: `https://img.invalid/${id}.jpg` });

beforeEach(() => {
  api.genres.mockResolvedValue([{ genre: "folk", track_count: 12 }]);
  api.reference.mockResolvedValue({ languages: [{ code: "hi", label: "Hindi", native: "हिन्दी" }] });
  api.regionalOverview.mockResolvedValue({
    country: "IN", total: 3, regions: [], styles: [],
    languages: [{ key: "hi", label: "Hindi", tracks: 2 }, { key: "ta", label: "Tamil", tracks: 1 }],
  });
  api.regionalTracks.mockImplementation(async ({ language }) => ({
    tracks: language === "ta" ? [song(3, "Oppari")] : [song(1, "Bhajan"), song(2, "Kirtan")],
    total: 2, limit: 20, offset: 0,
  }));
});
afterEach(cleanup);

describe("Browse > Regional", () => {
  it("offers each language with songs and shows real songs for it", async () => {
    render(<Browse onOpenGenre={() => {}} onOpenMood={() => {}} />);
    const langs = await screen.findByRole("group", { name: "Regional languages" });
    expect(within(langs).getAllByRole("button").map((b) => b.textContent)).toEqual(["Hindiहिन्दी", "Tamil"]);
    const row = await screen.findByRole("group", { name: "Hindi songs" });
    expect(within(row).getByRole("button", { name: "Play Bhajan by Singer" })).toBeTruthy();
    // No song counts anywhere on the page.
    expect(screen.queryByText(/\d+ (songs|tracks)/)).toBeNull();
  });

  it("switches language, plays a song, and opens the full list", async () => {
    const onRegionalLanguage = vi.fn();
    render(<Browse onOpenGenre={() => {}} onOpenMood={() => {}} onRegionalLanguage={onRegionalLanguage} />);
    fireEvent.click(await screen.findByRole("button", { name: "Tamil" }));
    const row = await screen.findByRole("group", { name: "Tamil songs" });
    fireEvent.click(within(row).getByRole("button", { name: "Play Oppari by Singer" }));
    expect(playTracks.mock.calls[0][0].map((t) => t.id)).toEqual([3]);
    fireEvent.click(screen.getByRole("button", { name: /See all/ }));
    expect(onRegionalLanguage).toHaveBeenCalledWith("ta");
  });

  it("is left out when there is no regional music", async () => {
    api.regionalOverview.mockResolvedValue({ country: "IN", total: 0, regions: [], styles: [], languages: [] });
    render(<Browse onOpenGenre={() => {}} onOpenMood={() => {}} />);
    await waitFor(() => expect(screen.queryByText("Loading regional music")).toBeNull());
    expect(screen.queryByRole("group", { name: "Regional languages" })).toBeNull();
  });
});

describe("navigation", () => {
  it("has no Explore or Browse item; Search is the way in", () => {
    render(<><Sidebar route={{ name: "home" }} onGo={() => {}} playlists={[]} onCreate={() => {}} />
             <TabBar route={{ name: "home" }} onGo={() => {}} /></>);
    expect(screen.queryByRole("button", { name: /Explore/ })).toBeNull();
    expect(screen.queryByRole("button", { name: /Browse/ })).toBeNull();
    expect(screen.getAllByRole("button", { name: /Search/ }).length).toBe(2);
  });
});
