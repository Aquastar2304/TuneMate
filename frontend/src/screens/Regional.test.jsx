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
  it("shows only states that have songs, most music first, without counts", async () => {
    render(<Regional onGo={() => {}} />);
    expect(await screen.findByText("Sounds of India")).toBeTruthy();
    const row = screen.getByRole("group", { name: "States and union territories" });
    const names = within(row).getAllByRole("button").map((b) => b.textContent);
    expect(names).toEqual(["Karnataka", "West Bengal"]);                // Kerala has none: hidden
    expect(screen.queryByText(/no songs|songs ·|of 36|openly licensed recordings/i)).toBeNull();
  });

  it("opens a state when its tile is tapped", async () => {
    const onGo = vi.fn();
    render(<Regional onGo={onGo} />);
    fireEvent.click(await screen.findByRole("button", { name: "West Bengal" }));
    expect(onGo).toHaveBeenCalledWith("regional", "IN-WB");
  });

  it("opens a language as its own screen, so Back returns here", async () => {
    const onGo = vi.fn();
    render(<Regional onGo={onGo} />);
    await (await songs()).findByText("Janapada Song");
    fireEvent.click(screen.getByRole("button", { name: /Bengali/ }));
    expect(onGo).toHaveBeenCalledWith("regional", "", "bn");
  });

  it("a language screen shows only that language", async () => {
    render(<Regional initialLanguage="bn" onGo={() => {}} />);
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
    fireEvent.change(screen.getByLabelText("Search regional music"), { target: { value: "beng" } });
    expect(await screen.findByRole("heading", { name: "States" })).toBeTruthy();
    expect(within(screen.getByRole("group", { name: "States" })).getByRole("button", { name: "West Bengal" })).toBeTruthy();
    // A state with no songs never appears, even when its name matches.
    fireEvent.change(screen.getByLabelText("Search regional music"), { target: { value: "kera" } });
    await waitFor(() => expect(screen.queryByRole("group", { name: "States" })).toBeNull());
  });

  it("Play all plays the real tracks through the player", async () => {
    render(<Regional onGo={() => {}} />);
    await (await songs()).findByText("Janapada Song");
    fireEvent.click(screen.getByRole("button", { name: /Play all/ }));
    const [tracks, start, context] = playTracks.mock.calls[0];
    // Plays exactly what is on screen, in the order shown (that order
    // changes every 4.5 hours: displayOrder.js).
    const shown = (await songs()).getAllByRole("listitem").map((li) => li.textContent);
    expect(tracks.map((t) => t.title)).toEqual(shown);
    expect(tracks.map((t) => t.id).sort()).toEqual([1, 2, 3]);
    expect(start).toBe(0);
    expect(context).toMatchObject({ kind: "regional", id: "IN" });
    expect(tracks[0].cover_url).toMatch(/^data:image\/svg\+xml/);   // generated, not blank
  });

  it("shows no credits section and no source links", async () => {
    render(<Regional onGo={() => {}} />);
    await (await songs()).findByText("Janapada Song");
    expect(screen.queryByText(/Credits and licences/)).toBeNull();
    expect(screen.queryAllByRole("link")).toEqual([]);
  });
});

describe("a state page", () => {
  it("shows the state, its count and only its songs", async () => {
    render(<Regional regionCode="IN-KA" onGo={() => {}} />);
    expect(await screen.findByRole("heading", { name: /Karnataka/ })).toBeTruthy();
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

  it("a state with no songs goes back to India instead of showing an empty page", async () => {
    const onGo = vi.fn();
    render(<Regional regionCode="IN-KL" onGo={onGo} />);
    await waitFor(() => expect(onGo).toHaveBeenCalledWith("regional"));
    expect(screen.queryByText(/no songs|no openly licensed/i)).toBeNull();
  });

  it("goes back to all of India", async () => {
    const onGo = vi.fn();
    render(<Regional regionCode="IN-KA" onGo={onGo} />);
    fireEvent.click(await screen.findByRole("button", { name: /All of India/ }));
    expect(onGo).toHaveBeenCalledWith("regional");
  });
});
