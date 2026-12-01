import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";

const playTracks = vi.fn();
vi.mock("../player/PlayerProvider.jsx", () => ({
  usePlayer: () => ({ playTracks, track: null, playing: false, shuffle: false, toggleShuffle: vi.fn(),
                      isLiked: () => false, toggleLike: vi.fn(), likedCount: 0 }),
}));
vi.mock("../api.js", async (importOriginal) => ({
  ...(await importOriginal()),
  api: { recommendations: vi.fn(), daily: vi.fn(), recommendationFeedback: vi.fn() },
}));

import { api } from "../api.js";
import { forgetMixes } from "../mixes.js";
import Mix from "./Mix.jsx";

const song = (id, reason, factors = []) => ({
  id, title: `Song ${id}`, artist: "Singer", audio_url: `https://a.invalid/${id}.mp3`, playable: true,
  cover_url: null, downloadable: false, languages: [], regions: [], styles: [],
  reason: { code: "language", text: reason }, factors,
});

const RECO = {
  for_date: "2026-12-01", personalised: true, locked_reason: null, needs: null,
  collections: [{
    key: "daily_mix", title: "Daily Mix", subtitle: "Made from everything you like", now: false,
    tracks: [
      song(1, "Because you enjoy Kannada music", [
        { code: "language", text: "Because you enjoy Kannada music", share: 0.6 },
        { code: "genre", text: "Because you like Folk", share: 0.4 }]),
      song(2, "Because you like Folk"),
    ],
  }],
};

beforeEach(() => {
  forgetMixes();
  api.recommendations.mockResolvedValue(RECO);
  api.daily.mockResolvedValue({ for_date: "2026-12-01", playlists: [] });
  api.recommendationFeedback.mockResolvedValue(null);
});
afterEach(cleanup);

describe("a mix", () => {
  it("shows every song with the reason it was picked", async () => {
    render(<Mix mixId="reco:daily_mix" onBack={() => {}} />);
    expect(await screen.findByRole("heading", { name: "Daily Mix" })).toBeTruthy();
    expect(screen.getByRole("button", { name: "Because you enjoy Kannada music. Why this song?" })).toBeTruthy();
    expect(screen.getByRole("button", { name: "Because you like Folk. Why this song?" })).toBeTruthy();
  });

  it("explains a song, with how much each part counted", async () => {
    render(<Mix mixId="reco:daily_mix" onBack={() => {}} />);
    fireEvent.click(await screen.findByRole("button", { name: /Kannada music. Why this song/ }));
    const sheet = screen.getByRole("dialog", { name: "Why Song 1?" });
    expect(within(sheet).getByText("Because you like Folk")).toBeTruthy();
    expect(within(sheet).getByRole("img", { name: "60 percent of the match" })).toBeTruthy();
    fireEvent.click(within(sheet).getByRole("button", { name: /More like this/ }));
    await waitFor(() => expect(api.recommendationFeedback).toHaveBeenCalledWith(1, "more_like_this"));
    expect(await within(sheet).findByText(/see more like this/)).toBeTruthy();
  });

  it("'Not for me' takes the song out at once and tells the server", async () => {
    render(<Mix mixId="reco:daily_mix" onBack={() => {}} />);
    fireEvent.click(await screen.findByRole("button", { name: "Not for me: Song 2" }));
    await waitFor(() => expect(screen.queryByText("Song 2")).toBeNull());
    expect(api.recommendationFeedback).toHaveBeenCalledWith(2, "not_interested");
    expect(screen.getByText("Song 1")).toBeTruthy();
  });

  it("says plainly when the mix isn't there today", async () => {
    const onBack = vi.fn();
    render(<Mix mixId="reco:throwback" onBack={onBack} />);
    expect(await screen.findByText("This mix isn't here today")).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "Back to Home" }));
    expect(onBack).toHaveBeenCalled();
  });

  it("Play all plays the mix with its name as the context", async () => {
    render(<Mix mixId="reco:daily_mix" onBack={() => {}} />);
    fireEvent.click(await screen.findByRole("button", { name: /Play all/ }));
    const [tracks, start, context] = playTracks.mock.calls[0];
    expect(tracks.map((t) => t.id)).toEqual([1, 2]);
    expect(start).toBe(0);
    expect(context).toMatchObject({ kind: "mix", id: "daily_mix", name: "Daily Mix" });
  });
});
