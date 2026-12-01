import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";

// Titles also appear in the credits, so look inside the song list.
const songs = async () => within(await screen.findByRole("list", { name: "songs" }));

const playTracks = vi.fn();
vi.mock("../player/PlayerProvider.jsx", () => ({ usePlayer: () => ({ playTracks }) }));
// The real list needs the whole player; here it only has to show the rows.
vi.mock("../components/TrackList.jsx", () => ({
  default: ({ tracks }) => (
    <ol aria-label="songs">{tracks.map((t) => <li key={t.id}>{t.title}</li>)}</ol>
  ),
}));
vi.mock("../api.js", () => ({
  api: { reference: vi.fn(), regionalOverview: vi.fn(), regionalTracks: vi.fn() },
}));

import { api } from "../api.js";
import Regional from "./Regional.jsx";

const OVERVIEW = {
  country: "IN", total: 3,
  regions: [
    { code: "IN-KA", label: "Karnataka", type: "state", tracks: 2 },
    { code: "IN-KL", label: "Kerala", type: "state", tracks: 0 },
    { code: "IN-WB", label: "West Bengal", type: "state", tracks: 1 },
    { code: "IN-LD", label: "Lakshadweep", type: "union_territory", tracks: 0 },
  ],
  languages: [{ key: "kn", label: "Kannada", tracks: 2 }, { key: "bn", label: "Bengali", tracks: 1 }],
  styles: [{ key: "folk", label: "Folk", tracks: 2 }],
};

const song = (id, title, extra = {}) => ({
  id, title, artist: "Singer", audio_url: `https://a.invalid/${id}.mp3`, playable: true,
  languages: ["kn"], regions: ["IN-KA"], styles: ["folk"], cover_url: null,
  credit: `Singer, CC BY-SA 4.0, via Wikimedia Commons`,
  attribution_url: `https://commons.wikimedia.org/wiki/File:${id}.ogg`, source: "wikimedia", ...extra,
});

beforeEach(() => {
  playTracks.mockReset();
  api.reference.mockResolvedValue({ languages: [{ code: "kn", label: "Kannada", native: "ಕನ್ನಡ" }],
                                    regions: { IN: OVERVIEW.regions }, regional_styles: [] });
  api.regionalOverview.mockResolvedValue(OVERVIEW);
  api.regionalTracks.mockImplementation(async ({ region, language }) => {
    let tracks = [song(1, "Janapada Song"), song(2, "Devara Nama"),
                  song(3, "Baul Song", { languages: ["bn"], regions: ["IN-WB"] })];
    if (region) tracks = tracks.filter((t) => t.regions.includes(region));
    if (language) tracks = tracks.filter((t) => t.languages.includes(language));
    return { tracks, total: tracks.length, limit: 40, offset: 0 };
  });
});
afterEach(cleanup);

describe("Regional overview", () => {
  it("lists every state with its real count, including none", async () => {
    render(<Regional onGo={() => {}} />);
    expect(await screen.findByText("Sounds of India")).toBeTruthy();
    expect(screen.getByRole("button", { name: "Karnataka, 2 songs" })).toBeTruthy();
    expect(screen.getByRole("button", { name: "Kerala, no songs yet" })).toBeTruthy();
    // States with music come first.
    const names = screen.getAllByRole("button", { name: /songs|no songs yet/ })
      .map((b) => b.getAttribute("aria-label").split(",")[0]);
    expect(names.slice(0, 2)).toEqual(["Karnataka", "West Bengal"]);
  });

  it("opens a state when its tile is tapped", async () => {
    const onGo = vi.fn();
    render(<Regional onGo={onGo} />);
    fireEvent.click(await screen.findByRole("button", { name: "West Bengal, 1 songs" }));
    expect(onGo).toHaveBeenCalledWith("regional", "IN-WB");
  });

  it("filters songs by language", async () => {
    render(<Regional onGo={() => {}} />);
    await (await songs()).findByText("Janapada Song");
    fireEvent.click(screen.getByRole("button", { name: /Bengali/ }));
    await waitFor(() => expect(api.regionalTracks).toHaveBeenLastCalledWith(
      expect.objectContaining({ language: "bn" })));
    await waitFor(async () => {
      const list = await songs();
      expect(list.queryByText("Baul Song")).toBeTruthy();
      expect(list.queryByText("Janapada Song")).toBeNull();
    });
    // With a filter on, the state grid steps aside for the results.
    expect(screen.queryByText("States and union territories")).toBeNull();
  });

  it("search matches state names", async () => {
    render(<Regional onGo={() => {}} />);
    await screen.findByText("Sounds of India");
    fireEvent.change(screen.getByLabelText("Search regional music"), { target: { value: "kera" } });
    expect(await screen.findByRole("heading", { name: "States" })).toBeTruthy();
    expect(screen.getByRole("button", { name: "Kerala, no songs yet" })).toBeTruthy();
  });

  it("Play all plays the real tracks through the player", async () => {
    render(<Regional onGo={() => {}} />);
    await (await songs()).findByText("Janapada Song");
    fireEvent.click(screen.getByRole("button", { name: /Play all/ }));
    const [tracks, start, context] = playTracks.mock.calls[0];
    expect(tracks.map((t) => t.id)).toEqual([1, 2, 3]);
    expect(start).toBe(0);
    expect(context).toMatchObject({ kind: "regional", id: "IN" });
    expect(tracks[0].cover_url).toMatch(/^data:image\/svg\+xml/);   // generated, not blank
  });

  it("shows each song's credit and source link", async () => {
    render(<Regional onGo={() => {}} />);
    await (await songs()).findByText("Janapada Song");
    expect(screen.getByText("Credits and licences (3)")).toBeTruthy();
    const link = screen.getAllByRole("link", { name: /Source/ })[0];
    expect(link.getAttribute("href")).toMatch(/^https:\/\/commons\.wikimedia\.org\//);
  });
});

describe("a state page", () => {
  it("shows the state, its count and only its songs", async () => {
    render(<Regional regionCode="IN-KA" onGo={() => {}} />);
    expect(await screen.findByRole("heading", { name: /Karnataka/ })).toBeTruthy();
    expect(screen.getByText("2 openly licensed recordings")).toBeTruthy();
    const list = await songs();
    await list.findByText("Janapada Song");
    expect(list.queryByText("Baul Song")).toBeNull();
    expect(api.regionalTracks).toHaveBeenCalledWith(expect.objectContaining({ region: "IN-KA" }));
  });

  it("offers only the filters that find songs in this state", async () => {
    api.regionalOverview.mockImplementation(async (country, region) => (region === "IN-KA"
      ? { ...OVERVIEW, languages: [{ key: "kn", label: "Kannada", tracks: 2 }], styles: [] }
      : OVERVIEW));
    render(<Regional regionCode="IN-KA" onGo={() => {}} />);
    await waitFor(() => expect(api.regionalOverview).toHaveBeenCalledWith("IN", "IN-KA"));
    await waitFor(() => expect(screen.queryByRole("button", { name: /Bengali/ })).toBeNull());
    expect(screen.getByRole("button", { name: /Kannada/ })).toBeTruthy();
  });

  it("says plainly when a state has nothing yet", async () => {
    render(<Regional regionCode="IN-KL" onGo={() => {}} />);
    expect(await screen.findByText("No openly licensed recordings from here yet")).toBeTruthy();
    expect(await screen.findByText("No songs here yet")).toBeTruthy();
  });

  it("goes back to all of India", async () => {
    const onGo = vi.fn();
    render(<Regional regionCode="IN-KA" onGo={onGo} />);
    fireEvent.click(await screen.findByRole("button", { name: /All of India/ }));
    expect(onGo).toHaveBeenCalledWith("regional");
  });
});
