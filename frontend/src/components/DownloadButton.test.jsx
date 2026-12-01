import { afterEach, describe, expect, it, vi } from "vitest";
import { act, cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { DownloadAllButton, DownloadButton } from "./DownloadButton.jsx";
import { createDownloads, memoryStore } from "../offline/downloads.js";

/* A store whose downloads finish only when the test says so. */
function slowSource() {
  const gates = [];
  const fetchImpl = vi.fn((url) => new Promise((resolve, reject) => {
    gates.push({ url, open: () => resolve({
      ok: true, headers: new Map([["content-type", "audio/mpeg"], ["content-length", "4"]]),
      blob: async () => new Blob([new Uint8Array(4)]),
    }), fail: () => reject(new TypeError("Failed to fetch")) });
  }));
  const source = createDownloads({
    store: memoryStore(), fetchImpl, persist: vi.fn(),
    objectUrl: () => "blob:x", revokeUrl: vi.fn(),
  });
  return { source, gates };
}

const song = (id, extra = {}) => ({ id, title: `Song ${id}`, artist: "A", audio_url: `https://a.invalid/${id}.mp3`,
  cover_url: null, downloadable: true, playable: true, ...extra });

afterEach(cleanup);

describe("one song", () => {
  it("is not offered when the server does not allow it", async () => {
    const { source } = slowSource();
    await source.ready("1");
    render(<DownloadButton track={song(1, { downloadable: false })} source={source} />);
    expect(screen.queryByRole("button")).toBeNull();
  });

  it("downloads, shows progress, then offers removal", async () => {
    const { source, gates } = slowSource();
    await source.ready("1");
    render(<DownloadButton track={song(1)} source={source} />);
    fireEvent.click(screen.getByRole("button", { name: "Download Song 1" }));
    expect(await screen.findByRole("button", { name: /Downloading Song 1.*Cancel/ })).toBeTruthy();
    await waitFor(() => expect(gates.length).toBe(1));
    await act(async () => { gates[0].open(); });
    const done = await screen.findByRole("button", { name: "Downloaded. Remove the download of Song 1" });
    expect(done.getAttribute("aria-pressed")).toBe("true");
    fireEvent.click(done);
    expect(await screen.findByRole("button", { name: "Download Song 1" })).toBeTruthy();
    expect(source.isSaved(1)).toBe(false);
  });

  it("says when a download failed and lets it be tried again", async () => {
    const { source, gates } = slowSource();
    await source.ready("1");
    render(<DownloadButton track={song(1)} source={source} />);
    fireEvent.click(screen.getByRole("button", { name: "Download Song 1" }));
    await waitFor(() => expect(gates.length).toBe(1));
    await act(async () => { gates[0].fail(); });
    expect(await screen.findByRole("button", { name: /failed.*Try again/ })).toBeTruthy();
  });
});

describe("a whole list", () => {
  it("counts what can't be downloaded and finishes as Downloaded", async () => {
    const { source, gates } = slowSource();
    await source.ready("1");
    render(<DownloadAllButton tracks={[song(1), song(2), song(3, { downloadable: false })]} source={source} />);
    expect(screen.getByText("1 can't be downloaded (artist's choice)")).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: /Download/ }));
    expect(await screen.findByRole("button", { name: /Downloading 0 of 2/ })).toBeTruthy();
    for (let i = 0; i < 2; i += 1) {
      await waitFor(() => expect(gates.length).toBe(i + 1));
      await act(async () => { gates[i].open(); });
    }
    expect(await screen.findByRole("button", { name: /Downloaded/ })).toBeTruthy();
  });

  it("is left out when nothing in the list can be downloaded", async () => {
    const { source } = slowSource();
    await source.ready("1");
    const { container } = render(<DownloadAllButton tracks={[song(1, { downloadable: false })]} source={source} />);
    expect(container.textContent).toBe("");
  });
});
