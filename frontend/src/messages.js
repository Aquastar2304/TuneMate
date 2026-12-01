import { hashString, windowIndex } from "./displayOrder.js";

/* The greeting and the short lines under personal sections.
 *
 * Everything uses the device's local time. The greeting follows the part
 * of the day; a section's line is picked from that section's own list for
 * the part of the day, and changes with the same 4.5-hour window the song
 * order uses, so it stays put between reloads and changes through the day.
 * Each section has its own list, so two sections never show the same line.
 */

/** 5:00–11:59 morning, 12:00–16:59 afternoon, 17:00–20:59 evening, 21:00–4:59 night. */
export function partOfDay(date = new Date()) {
  const h = date.getHours();
  if (h >= 5 && h < 12) return "morning";
  if (h >= 12 && h < 17) return "afternoon";
  if (h >= 17 && h < 21) return "evening";
  return "night";
}

const GREETINGS = {
  morning: "Good morning", afternoon: "Good afternoon", evening: "Good evening", night: "Good night",
};
export const greeting = (date = new Date()) => GREETINGS[partOfDay(date)];

const LINES = {
  madeForYou: {
    any: ["Made for your mood today", "Music for your kind of day", "Your favourite vibes, refreshed",
          "Chosen with you in mind"],
    morning: ["A bright start, made for you"],
    afternoon: ["Something for your afternoon"],
    evening: ["A little something for your evening"],
    night: ["Late-night picks, just for you"],
  },
  daily: {
    any: ["Your daily soundtrack", "Fresh mixes for today", "Today's mixes, ready when you are"],
    morning: ["Mixes to start your morning"],
    afternoon: ["Mixes to carry you through the day"],
    evening: ["Mixes to wind down with"],
    night: ["Quiet mixes for tonight"],
  },
  hobbies: {
    any: ["Soundtracks for your routine", "Music for what you love doing", "Made around your day"],
    morning: ["Get your day moving"],
    evening: ["Music for your evening plans"],
  },
  regional: {
    any: ["Discover something new today", "Sounds from across India", "Voices from every corner of India"],
    evening: ["Folk and devotional songs for the evening"],
    night: ["Gentle sounds from across India"],
  },
  regionalPage: {
    any: ["Discover the music, culture and sounds of India.",
          "Folk, classical and devotional music from across the country.",
          "Songs and stories from India's states."],
  },
  browseRegional: {
    any: ["Indian music, by language", "Find songs in your language", "Music from every language"],
  },
  fresh: {
    any: ["Just added", "New in the catalogue", "Fresh arrivals"],
  },
};

/** This section's line for now. */
export function messageFor(section, date = new Date()) {
  const lists = LINES[section];
  if (!lists) return "";
  const part = partOfDay(date);
  const pool = [...(lists[part] || []), ...lists.any];
  return pool[hashString(`${windowIndex(date.getTime())}:${part}:${section}`) % pool.length];
}
