import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";

vi.mock("../api.js", () => ({
  api: {
    reference: vi.fn(),
    preferences: vi.fn(),
    savePreferences: vi.fn(),
    updateMe: vi.fn(),
  },
}));
vi.mock("../components/Logo.jsx", () => ({ default: () => null }));

import { api } from "../api.js";
import Onboarding from "./Onboarding.jsx";

const REFERENCE = {
  age_groups: [
    { key: "under_18", label: "Under 18" }, { key: "18_24", label: "18–24" },
    { key: "25_34", label: "25–34" },
  ],
  countries: [{ code: "IN", label: "India" }],
  regions: { IN: [
    { code: "IN-KA", label: "Karnataka", type: "state" },
    { code: "IN-KL", label: "Kerala", type: "state" },
    { code: "IN-TG", label: "Telangana", type: "state" },
  ] },
  languages: [
    { code: "kn", label: "Kannada", native: "ಕನ್ನಡ" },
    { code: "te", label: "Telugu", native: "తెలుగు" },
    { code: "en", label: "English", native: "English" },
  ],
  genres: [{ key: "folk", label: "Folk" }, { key: "indie", label: "Indie" }],
  regional_styles: [{ key: "devotional", label: "Devotional" }],
  listening_times: [{ key: "morning", label: "Morning" }, { key: "late_night", label: "Late night" }],
  listening_contexts: [{ key: "study", label: "Study" }],
  onboarding_steps: 4,
};

const BLANK = {
  age_group: null, country: null, region_code: null, city: null, languages: [], genres: [],
  artists: [], regional_styles: [], listening_times: [], listening_contexts: [],
  personalisation_on: true, personalisation_effective: true, personalisation_locked: null,
  onboarding_step: 0, onboarding_completed: false, listening: { plays: 0, seconds: 0, since: null },
};

const user = { id: 1, email: "a@b.c", display_name: "Asha Rao" };

beforeEach(() => {
  api.reference.mockResolvedValue(REFERENCE);
  api.preferences.mockResolvedValue(BLANK);
  api.savePreferences.mockImplementation(async (body) => ({
    ...BLANK, ...body, languages: body.languages || [],
    onboarding_completed: Boolean(body.complete),
  }));
  api.updateMe.mockImplementation(async (body) => ({ ...user, ...body }));
});
afterEach(cleanup);

const ready = () => screen.findByText("Step 1 of 3 · About you");

describe("first-run onboarding", () => {
  it("saves step one and moves on", async () => {
    render(<Onboarding user={user} />);
    await ready();
    expect(screen.getByRole("progressbar").getAttribute("aria-valuenow")).toBe("1");

    fireEvent.click(screen.getByRole("button", { name: /25–34/ }));
    fireEvent.change(screen.getByLabelText("Search State or union territory"),
                     { target: { value: "kar" } });
    expect(screen.queryByRole("option", { name: /Kerala/ })).toBeNull();     // filtered out
    fireEvent.click(screen.getByRole("option", { name: /Karnataka/ }));
    fireEvent.change(screen.getByLabelText("City"), { target: { value: " Mysuru " } });
    fireEvent.click(screen.getByRole("button", { name: "Next" }));

    await screen.findByText("Step 2 of 3 · Your music");
    expect(api.savePreferences).toHaveBeenCalledWith({
      age_group: "25_34", region_code: "IN-KA", city: "Mysuru", onboarding_step: 1,
    });
    expect(api.updateMe).not.toHaveBeenCalled();          // name unchanged
  });

  it("picks several languages through search, in order", async () => {
    api.preferences.mockResolvedValue({ ...BLANK, onboarding_step: 1 });
    render(<Onboarding user={user} />);
    await screen.findByText("Step 2 of 3 · Your music");
    const search = screen.getByLabelText("Search Languages");
    fireEvent.change(search, { target: { value: "tel" } });
    fireEvent.click(screen.getByRole("option", { name: /Telugu/ }));
    fireEvent.change(search, { target: { value: "ಕನ್ನ" } });                  // native script works
    fireEvent.click(screen.getByRole("option", { name: /Kannada/ }));
    fireEvent.click(screen.getByRole("button", { name: /Folk/ }));
    fireEvent.click(screen.getByRole("button", { name: "Next" }));
    await screen.findByText("Step 3 of 3 · When you listen");
    expect(api.savePreferences).toHaveBeenLastCalledWith(expect.objectContaining({
      languages: ["te", "kn"], genres: ["folk"], onboarding_step: 2,
    }));
  });

  it("resumes at the step it was left on, with the saved answers", async () => {
    api.preferences.mockResolvedValue({ ...BLANK, onboarding_step: 2,
                                        listening_times: ["morning"] });
    render(<Onboarding user={user} />);
    await screen.findByText("Step 3 of 3 · When you listen");
    expect(screen.getByRole("button", { name: /Morning/ }).getAttribute("aria-pressed")).toBe("true");
  });

  it("finishing marks it complete and shows the all-set screen", async () => {
    const onDone = vi.fn();
    api.preferences.mockResolvedValue({ ...BLANK, onboarding_step: 2 });
    render(<Onboarding user={user} onDone={onDone} />);
    await screen.findByText("Step 3 of 3 · When you listen");
    fireEvent.click(screen.getByRole("button", { name: /Late night/ }));
    fireEvent.click(screen.getByRole("button", { name: "Finish" }));
    await screen.findByText(/You’re all set, Asha/);
    expect(api.savePreferences).toHaveBeenLastCalledWith(expect.objectContaining({
      listening_times: ["late_night"], complete: true,
    }));
    fireEvent.click(screen.getByRole("button", { name: "Start listening" }));
    expect(onDone).toHaveBeenCalledWith(expect.objectContaining({ onboarding_completed: true }));
  });

  it("'Skip for now' finishes straight away without inventing answers", async () => {
    const onDone = vi.fn();
    render(<Onboarding user={user} onDone={onDone} />);
    await ready();
    fireEvent.click(screen.getByRole("button", { name: "Skip for now" }));
    await waitFor(() => expect(onDone).toHaveBeenCalled());
    expect(api.savePreferences).toHaveBeenCalledWith({ complete: true });
  });

  it("'Skip' on a step saves nothing from it but moves on", async () => {
    render(<Onboarding user={user} />);
    await ready();
    fireEvent.click(screen.getByRole("button", { name: /25–34/ }));
    fireEvent.click(screen.getByRole("button", { name: "Skip" }));
    await screen.findByText("Step 2 of 3 · Your music");
    expect(api.savePreferences).toHaveBeenCalledWith({ onboarding_step: 1 });
  });

  it("explains that under-18 listening is not recorded", async () => {
    render(<Onboarding user={user} />);
    await ready();
    expect(screen.queryByRole("note")).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: /Under 18/ }));
    expect(screen.getByRole("note").textContent).toMatch(/won’t record what you listen to/);
  });

  it("saves a changed name", async () => {
    render(<Onboarding user={user} />);
    await ready();
    fireEvent.change(screen.getByLabelText("Your name"), { target: { value: "Asha R" } });
    fireEvent.click(screen.getByRole("button", { name: "Next" }));
    await screen.findByText("Step 2 of 3 · Your music");
    expect(api.updateMe).toHaveBeenCalledWith({ display_name: "Asha R" });
  });

  it("shows the server's message and stays put when saving fails", async () => {
    api.savePreferences.mockRejectedValueOnce(new Error("Cannot reach the server."));
    render(<Onboarding user={user} />);
    await ready();
    fireEvent.click(screen.getByRole("button", { name: "Next" }));
    expect((await screen.findByRole("alert")).textContent).toMatch("Cannot reach the server.");
    expect(screen.getByText("Step 1 of 3 · About you")).toBeTruthy();
  });
});

describe("editing from Profile", () => {
  it("opens on the chosen section, saves only it, never re-marks progress", async () => {
    const onDone = vi.fn();
    api.preferences.mockResolvedValue({ ...BLANK, onboarding_completed: true,
                                        onboarding_step: 3, languages: ["en"] });
    render(<Onboarding user={user} mode="edit" startStep={1} onDone={onDone} />);
    await screen.findByRole("dialog", { name: "Music preferences" });
    expect(screen.queryByRole("progressbar")).toBeNull();
    expect(screen.queryByRole("button", { name: "Skip for now" })).toBeNull();
    fireEvent.click(await screen.findByRole("option", { name: /Kannada/ }));
    fireEvent.click(screen.getByRole("button", { name: "Save" }));
    await waitFor(() => expect(onDone).toHaveBeenCalled());
    const body = api.savePreferences.mock.calls[0][0];
    expect(body.languages).toEqual(["en", "kn"]);
    expect(body).not.toHaveProperty("onboarding_step");
    expect(body).not.toHaveProperty("complete");
  });
});
