import { describe, expect, it } from "vitest";
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { isEnglishWithArt, isRegional, orderForDisplay, WINDOW_MS } from "./displayOrder.js";
import { greeting, messageFor, partOfDay } from "./messages.js";

const eng = (id) => ({ id, title: `E${id}`, source: "jamendo", languages: [], regions: [],
                       cover_url: `https://img/${id}.jpg`, audio_url: "x" });
const reg = (id) => ({ id, title: `R${id}`, source: "archive", languages: ["hi"], regions: [],
                       cover_url: "data:image/svg+xml,x", audio_url: "x" });
const ids = (list) => list.map((t) => t.id);
const at = (h, m = 0) => new Date(2026, 11, 2, h, m);

describe("greeting", () => {
  it("follows the local time of day", () => {
    expect(greeting(at(5))).toBe("Good morning");
    expect(greeting(at(11, 59))).toBe("Good morning");
    expect(greeting(at(12))).toBe("Good afternoon");
    expect(greeting(at(16, 59))).toBe("Good afternoon");
    expect(greeting(at(17))).toBe("Good evening");
    expect(greeting(at(20, 59))).toBe("Good evening");
    expect(greeting(at(21))).toBe("Good night");
    expect(greeting(at(0, 9))).toBe("Good night");
    expect(greeting(at(4, 59))).toBe("Good night");
  });
});

describe("section messages", () => {
  it("are short, never shared between sections, and steady within a window", () => {
    const t = at(19);
    const lines = ["madeForYou", "daily", "hobbies", "regional", "fresh"].map((s) => messageFor(s, t));
    expect(new Set(lines).size).toBe(lines.length);
    expect(lines.every((l) => l.length > 0 && l.length <= 50)).toBe(true);
    expect(messageFor("daily", t)).toBe(messageFor("daily", at(19, 30)));
  });

  it("change through the day", () => {
    const day = Array.from({ length: 24 }, (_, h) => messageFor("madeForYou", at(h)));
    expect(new Set(day).size).toBeGreaterThan(2);
    expect(partOfDay(at(22))).toBe("night");
  });
});

describe("display order of a discovery section", () => {
  const section = [...[1, 2, 3, 4, 5, 6].map(eng), ...[11, 12, 13, 14, 15, 16, 17, 18].map(reg)];
  const start = Math.floor(Date.UTC(2026, 11, 2) / WINDOW_MS) * WINDOW_MS;   // a window boundary

  it("keeps every song exactly once and does not touch the original list", () => {
    const before = ids(section);
    const out = orderForDisplay(section, "mix:daily_mix", { now: start });
    expect(ids(out).sort((a, b) => a - b)).toEqual([...before].sort((a, b) => a - b));
    expect(ids(section)).toEqual(before);
    expect(out[0]).toBe(section.find((t) => t.id === out[0].id));        // same objects: plays the right song
  });

  it("is the same all through a 4.5-hour window, and changes in later ones", () => {
    const a = ids(orderForDisplay(section, "mix:daily_mix", { now: start + 1000 }));
    const b = ids(orderForDisplay(section, "mix:daily_mix", { now: start + WINDOW_MS - 1000 }));
    expect(a).toEqual(b);
    const later = new Set(Array.from({ length: 6 }, (_, k) =>
      ids(orderForDisplay(section, "mix:daily_mix", { now: start + (k + 1) * WINDOW_MS })).join(",")));
    expect(later.size).toBeGreaterThan(1);
  });

  it("puts four English songs with real covers first", () => {
    const out = orderForDisplay(section, "daily:deep_focus", { now: start });
    expect(out.slice(0, 4).every(isEnglishWithArt)).toBe(true);
  });

  it("spreads regional songs through the rest instead of gathering them at the end", () => {
    const balanced = [...Array.from({ length: 12 }, (_, i) => eng(i + 1)), ...[21, 22, 23, 24, 25, 26].map(reg)];
    const out = orderForDisplay(balanced, "daily:deep_focus", { now: start }).slice(4);
    const flags = out.map(isRegional);
    expect(flags.slice(-4).every(Boolean)).toBe(false);                      // not all at the bottom
    expect(flags.indexOf(true)).toBeLessThanOrEqual(2);
  });

  it("never forces English songs into a section that has none", () => {
    const regionalOnly = [11, 12, 13, 14, 15].map(reg);
    const out = orderForDisplay(regionalOnly, "regional:IN-KA", { now: start });
    expect(ids(out).sort()).toEqual([11, 12, 13, 14, 15]);
  });

  it("does not open two sections with the same songs when it can avoid it", () => {
    const used = new Set();
    const first = orderForDisplay(section, "mix:a", { now: start, usedLeads: used }).slice(0, 4);
    const second = orderForDisplay(section, "mix:b", { now: start, usedLeads: used }).slice(0, 4);
    // Only six English songs exist: the second section gets the two unused ones first.
    expect(ids(second.slice(0, 2)).some((id) => ids(first).includes(id))).toBe(false);
  });
});

describe("sections whose order is the listener's", () => {
  it("never use the display shuffle", () => {
    for (const file of ["screens/LikedSongs.jsx", "screens/UserPlaylist.jsx", "screens/SharedPlaylist.jsx",
                        "screens/Search.jsx", "screens/Downloads.jsx"]) {
      const code = readFileSync(resolve(process.cwd(), "src", file), "utf8");
      expect(code.includes("orderForDisplay"), file).toBe(false);
    }
  });
});
