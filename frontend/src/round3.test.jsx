import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { act, cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { useState } from "react";

vi.mock("./player/PlayerProvider.jsx", () => ({
  usePlayer: () => ({ playTracks: vi.fn(), track: null, playing: false, shuffle: false,
                      toggleShuffle: vi.fn(), isLiked: () => false, toggleLike: vi.fn(), likedCount: 0 }),
}));
vi.mock("./api.js", async (importOriginal) => ({
  ...(await importOriginal()),
  api: {
    genres: vi.fn(async () => []), regionalOverview: vi.fn(async () => ({ languages: [], regions: [], styles: [] })),
    regionalTracks: vi.fn(), reference: vi.fn(async () => ({ languages: [] })),
    browse: vi.fn(), searchAll: vi.fn(async () => ({ genres: ["folk"], playlists: [{ id: 3, name: "Road trip" }] })),
    notifications: vi.fn(), readNotification: vi.fn(async () => ({ unread: 0 })),
    readAllNotifications: vi.fn(async () => ({ unread: 0 })),
  },
}));

import { api } from "./api.js";
import { Overlay } from "./components/Bits.jsx";
import { DownloadButton } from "./components/DownloadButton.jsx";
import { useHashRoute } from "./navigation.js";
import Notifications from "./screens/Notifications.jsx";
import SearchResults from "./screens/Search.jsx";

const pause = (ms = 350) => new Promise((r) => setTimeout(r, ms));
beforeEach(async () => { window.history.replaceState(null, "", "/"); await pause(); });
afterEach(cleanup);

describe("Back with a popup open (found on Android)", () => {
  function Screen({ dismissable }) {
    const [, , back] = useHashRoute();
    const [open, setOpen] = useState(true);
    window.__back = back;
    return open ? (
      <Overlay onDismiss={dismissable ? () => setOpen(false) : null}>
        <div className="scrim" role="dialog" aria-label="Turn on reminders">
          <button>Not now</button>
        </div>
      </Overlay>
    ) : <p>page</p>;
  }

  it("closes the popup and stays on the screen", async () => {
    render(<Screen dismissable />);
    let handled;
    act(() => { handled = window.__back(); });
    expect(handled).toBe(true);
    expect(screen.queryByRole("dialog")).toBeNull();
    expect(screen.getByText("page")).toBeTruthy();
  });

  it("a popup that can't be dismissed uses Back up: it never leaves the app", () => {
    render(<Screen dismissable={false} />);
    let handled;
    act(() => { handled = window.__back(); });
    expect(handled).toBe(true);                       // so Android does not go to the background
    expect(screen.getByRole("dialog")).toBeTruthy();
  });
});

describe("Search", () => {
  it("shows Browse while the box is empty", async () => {
    render(<SearchResults query="" />);
    expect(await screen.findByRole("heading", { name: "Categories" })).toBeTruthy();
    expect(api.browse).not.toHaveBeenCalled();
  });

  it("shows real results, with matching playlists and genres, once something is typed", async () => {
    api.browse.mockResolvedValue({ total: 1, tracks: [{ id: 9, title: "Folk Song", artist: "A", playable: true,
      audio_url: "https://a.invalid/9.mp3", cover_url: null, languages: [], regions: [], styles: [] }] });
    const onOpenPlaylist = vi.fn();
    render(<SearchResults query="folk" onOpenPlaylist={onOpenPlaylist} />);
    expect(await screen.findByRole("heading", { name: "Results for “folk”" })).toBeTruthy();
    expect(api.browse).toHaveBeenCalledWith(expect.objectContaining({ q: "folk" }));
    fireEvent.click(await screen.findByRole("button", { name: /Road trip/ }));
    expect(onOpenPlaylist).toHaveBeenCalledWith(3);
  });
});

describe("Notifications", () => {
  const items = [
    { id: 2, kind: "daily", title: "Your daily mixes are ready", body: "10 playlists",
      link: "#/mix/daily:deep_focus", created_at: "2026-12-02 01:00:00", read_at: null },
    { id: 1, kind: "account", title: "Welcome to TuneMate", body: null, link: "#/",
      created_at: "2026-12-01 10:00:00", read_at: "2026-12-01 10:05:00" },
  ];

  it("lists them, marks one read when opened, and goes where it points", async () => {
    api.notifications.mockResolvedValue({ unread: 1, items });
    const onGo = vi.fn();
    const onUnread = vi.fn();
    render(<Notifications onGo={onGo} onUnread={onUnread} />);
    fireEvent.click(await screen.findByRole("button", { name: /Your daily mixes are ready/ }));
    expect(api.readNotification).toHaveBeenCalledWith(2);
    expect(onGo).toHaveBeenCalledWith("#/mix/daily:deep_focus");
    await waitFor(() => expect(onUnread).toHaveBeenLastCalledWith(0));
  });

  it("says so when there are none", async () => {
    api.notifications.mockResolvedValue({ unread: 0, items: [] });
    render(<Notifications onGo={() => {}} />);
    expect(await screen.findByText("Nothing yet")).toBeTruthy();
  });
});

describe("downloads that are not allowed", () => {
  it("explain why where there is room, instead of failing", async () => {
    const track = { id: 5, title: "Song", audio_url: "https://a.invalid/5.mp3", downloadable: false,
                    download_reason: "The artist hasn't allowed downloads of this song" };
    render(<DownloadButton track={track} showUnavailable />);
    fireEvent.click(screen.getByRole("button", { name: /Download not available/ }));
    expect((await screen.findByRole("status")).textContent)
      .toBe("The artist hasn't allowed downloads of this song");
  });

  it("show nothing in a list row", () => {
    const { container } = render(<DownloadButton track={{ id: 5, audio_url: "x", downloadable: false }} />);
    expect(container.textContent).toBe("");
  });
});

describe("Profile > Reminders", () => {
  it("lists real reminders with their times and a switch each, never an update notice", async () => {
    const { Reminders } = await import("./screens/Profile.jsx");
    api.patchHobby = vi.fn(async () => ({}));
    const onHobbiesChange = vi.fn(async () => {});
    const hobbies = [
      { id: 1, activity: "Running", start_time: "06:00", days: ["MON", "TUE", "WED", "THU", "FRI"], notifications_on: true },
      { id: 2, activity: "Reading", start_time: null, days: ["DAILY"], notifications_on: true },
    ];
    render(<Reminders hobbies={hobbies} pushState="update-app" toast={() => {}} onGo={() => {}}
                      onHobbiesChange={onHobbiesChange} />);
    expect(screen.queryByText(/update/i)).toBeNull();
    expect(screen.getByText("Running")).toBeTruthy();
    expect(screen.getByText(/Weekdays/)).toBeTruthy();
    expect(screen.queryByText("Reading")).toBeNull();           // no time, so no reminder
    fireEvent.click(screen.getByRole("switch", { name: "Reminder for Running" }));
    await waitFor(() => expect(onHobbiesChange).toHaveBeenCalled());
    expect(api.patchHobby).toHaveBeenCalledWith(1, { notifications_on: false });
  });

  it("says when there are none", async () => {
    const { Reminders } = await import("./screens/Profile.jsx");
    render(<Reminders hobbies={[]} pushState="granted" toast={() => {}} onGo={() => {}} />);
    expect(screen.getByText("No reminders yet")).toBeTruthy();
  });
});
