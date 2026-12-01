import { describe, expect, it } from "vitest";
import { isRealArt, songArt, withArt } from "./art.js";
import { mixCovers } from "./components/MixParts.jsx";

const svgOf = (url) => decodeURIComponent(url.replace("data:image/svg+xml,", ""));

describe("drawn artwork", () => {
  it("is music artwork, never letters", () => {
    for (let id = 1; id <= 40; id += 1) {
      const svg = svgOf(songArt({ id, styles: ["folk"] }));
      expect(svg).toMatch(/^<svg /);
      expect(svg).not.toMatch(/<text/);
    }
  });

  it("is the same for one song every time, and varies between songs", () => {
    expect(songArt({ id: 7 })).toBe(songArt({ id: 7 }));
    const looks = new Set(Array.from({ length: 30 }, (_, i) => songArt({ id: i + 1 })));
    expect(looks.size).toBe(30);
  });

  it("is added to every track in an answer that has no cover, and only those", () => {
    const answer = {
      collections: [{ tracks: [
        { id: 1, title: "A", audio_url: "https://a/1.mp3", cover_url: null },
        { id: 2, title: "B", audio_url: "https://a/2.mp3", cover_url: "https://img/2.jpg" },
      ] }],
      top_tracks: [{ track: { id: 3, title: "C", audio_url: null } }],
    };
    withArt(answer);
    expect(answer.collections[0].tracks[0].cover_url).toMatch(/^data:image\/svg\+xml/);
    expect(answer.collections[0].tracks[1].cover_url).toBe("https://img/2.jpg");
    expect(answer.top_tracks[0].track.cover_url).toMatch(/^data:image\/svg\+xml/);
  });
});

describe("mix covers", () => {
  const t = (id, cover) => ({ id, title: `S${id}`, cover_url: cover });

  it("use the songs' real artwork, four as a mosaic", () => {
    const mix = { key: "daily_mix", tracks: [1, 2, 3, 4, 5].map((i) => t(i, `https://img/${i}.jpg`)) };
    const covers = mixCovers(mix);
    expect(covers).toHaveLength(4);
    expect(covers.every(isRealArt)).toBe(true);
  });

  it("use one real cover full size when there are fewer than four", () => {
    const mix = { key: "deep_focus", tracks: [t(1, songArt({ id: 1 })), t(2, "https://img/2.jpg")] };
    expect(mixCovers(mix)).toEqual(["https://img/2.jpg"]);
  });

  it("follow the songs in the order shown", () => {
    const tracks = [5, 3, 9, 1, 7].map((i) => t(i, `https://img/${i}.jpg`));
    expect(mixCovers({ key: "daily_mix", tracks })).toEqual(
      ["https://img/5.jpg", "https://img/3.jpg", "https://img/9.jpg", "https://img/1.jpg"]);
  });

  it("fall back to drawn artwork only when no song has real artwork", () => {
    const mix = { key: "x", tracks: [t(1, songArt({ id: 1 }))] };
    expect(isRealArt(mixCovers(mix)[0])).toBe(false);
  });
});
