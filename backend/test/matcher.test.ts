import { FEED_MAX_MATCHES } from "@jobflow/contract";
import { describe, expect, it } from "vitest";
import { MAX_MATCHES_PER_USER } from "../src/core/feed.js";
import { matchUserKey } from "../src/core/jobs.js";
import { compileMatcher, seniorityOf, type MatchableJob, type MatchPreferences } from "../src/core/matcher.js";

const NONE: MatchPreferences = {
  roles: [],
  keywordsInclude: [],
  keywordsExclude: [],
  locations: [],
  remotePolicies: [],
  countries: [],
  minimumSalary: null,
  seniority: []
};

const JOB: MatchableJob = {
  title: "Staff Nurse, Pediatrics",
  descriptionText: "Care for children on the pediatrics ward. Night shifts.",
  location: "Hanoi, Vietnam",
  remotePolicy: "onsite",
  salary: { min: 30_000_000, max: 45_000_000, currency: "VND", period: "month" },
  acceptedCountries: ["VN"]
};

const match = (preferences: Partial<MatchPreferences>, job: Partial<MatchableJob> = {}) => compileMatcher({ ...NONE, ...preferences })({ ...JOB, ...job });

describe("the stage-1 matcher", () => {
  it("keeps the contract's cap", () => {
    expect(MAX_MATCHES_PER_USER).toBe(FEED_MAX_MATCHES);
  });

  it("queues a match once per version and hour, so a failed one runs again later", () => {
    const at = (iso: string) => matchUserKey("u", "v1", new Date(iso));
    expect(at("2026-12-15T10:05:00Z")).toBe(at("2026-12-15T10:59:00Z"));
    expect(at("2026-12-15T10:05:00Z")).not.toBe(at("2026-12-15T11:00:00Z"));
    expect(matchUserKey("u", "v1", new Date(0))).not.toBe(matchUserKey("u", "v2", new Date(0)));
  });

  it("matches nothing for a user who set nothing", () => {
    expect(match({})).toBeNull();
  });

  it("matches a role in the title, as a whole phrase in any case", () => {
    expect(match({ roles: ["staff nurse"] })).toEqual({ score: 100, reasons: [{ code: "role", values: ["staff nurse"] }] });
    expect(match({ roles: ["Nurse"] })?.score).toBe(100);
    expect(match({ roles: ["Nur"] })).toBeNull();
    expect(match({ roles: ["Java"] }, { title: "JavaScript Engineer" })).toBeNull();
  });

  it("matches a keyword in the title or the description", () => {
    expect(match({ keywordsInclude: ["night shifts", "ICU"] })?.reasons).toEqual([{ code: "keyword", values: ["night shifts"] }]);
    expect(match({ roles: ["Engineer"], keywordsInclude: ["pediatrics"] })?.reasons).toEqual([{ code: "keyword", values: ["pediatrics"] }]);
    expect(match({ roles: ["Engineer"], keywordsInclude: ["ICU"] })).toBeNull();
  });

  it("drops a job with an excluded word anywhere", () => {
    expect(match({ roles: ["Nurse"], keywordsExclude: ["night shifts"] })).toBeNull();
    expect(match({ roles: ["Nurse"], keywordsExclude: ["Senior"] })?.score).toBe(100);
  });

  it("filters by remote policy, and lets an unknown one through at half", () => {
    expect(match({ remotePolicies: ["remote"] })).toBeNull();
    expect(match({ roles: ["Nurse"], remotePolicies: ["onsite"] })?.reasons).toContainEqual({ code: "remote", values: ["onsite"] });
    // Role: two of two; remote unknown: half of one.
    expect(match({ roles: ["Nurse"], remotePolicies: ["remote"] }, { remotePolicy: "unknown" })?.score).toBe(83);
  });

  it("filters by place, and a remote job does not depend on it", () => {
    expect(match({ roles: ["Nurse"], locations: ["Hanoi"] })?.reasons).toContainEqual({ code: "location", values: ["Hanoi"] });
    expect(match({ roles: ["Nurse"], locations: ["Da Nang"] })).toBeNull();
    expect(match({ roles: ["Nurse"], locations: ["Da Nang"] }, { remotePolicy: "remote" })?.score).toBe(83);
    expect(match({ roles: ["Nurse"], locations: ["Da Nang"] }, { location: null })?.score).toBe(83);
  });

  it("filters by accepted countries when the job states them", () => {
    expect(match({ roles: ["Nurse"], countries: ["VN", "TH"] })?.reasons).toContainEqual({ code: "country", values: ["VN"] });
    expect(match({ roles: ["Nurse"], countries: ["US"] })).toBeNull();
    expect(match({ roles: ["Nurse"], countries: ["US"] }, { acceptedCountries: [] })?.score).toBe(83);
  });

  it("compares stated pay in the same currency, across periods", () => {
    const monthly = { amount: 40_000_000, currency: "VND", period: "month" } as const;
    expect(match({ minimumSalary: monthly })?.reasons).toEqual([{ code: "salary", values: [] }]);
    expect(match({ minimumSalary: { ...monthly, amount: 50_000_000 } })).toBeNull();
    expect(match({ minimumSalary: { amount: 500_000_000, currency: "VND", period: "year" } })?.score).toBe(100);
    expect(match({ minimumSalary: { amount: 600_000_000, currency: "VND", period: "year" } })).toBeNull();
    // Another currency, or no pay stated, is unknown: never a match alone.
    expect(match({ minimumSalary: { ...monthly, currency: "USD" } })).toBeNull();
    expect(match({ roles: ["Nurse"], minimumSalary: { ...monthly, currency: "USD" } })?.score).toBe(83);
    expect(match({ roles: ["Nurse"], minimumSalary: monthly }, { salary: null })?.score).toBe(83);
  });

  it("reads seniority from the title", () => {
    expect(seniorityOf("Senior Director, Sales")).toBe("executive");
    expect(seniorityOf("Principal Engineer")).toBe("lead");
    expect(seniorityOf("Sr. Accountant")).toBe("senior");
    expect(seniorityOf("Software Engineering Intern")).toBe("intern");
    expect(seniorityOf("Staff Nurse")).toBeNull();
    expect(seniorityOf("Mid-level Engineer")).toBe("mid");
    expect(seniorityOf("Intermediate Accountant")).toBe("mid");
    // A bare "mid" names a segment or a place, not a level.
    for (const title of ["Mid-Market Account Executive", "Mid-Atlantic Regional Manager", "Staff Nurse - Mid Yorkshire Hospitals"]) {
      expect(seniorityOf(title)).toBeNull();
    }
    expect(match({ roles: ["Engineer"], seniority: ["senior"] }, { title: "Senior Engineer" })?.reasons).toContainEqual({
      code: "seniority",
      values: ["senior"]
    });
    expect(match({ roles: ["Engineer"], seniority: ["junior"] }, { title: "Senior Engineer" })).toBeNull();
  });

  it("escapes what the user typed, so it is never a pattern", () => {
    expect(match({ roles: ["C++"] }, { title: "C++ Developer" })?.score).toBe(100);
    expect(match({ roles: [".*"] })).toBeNull();
  });

  it("scores the share of the criteria met", () => {
    const all: Partial<MatchPreferences> = {
      roles: ["Nurse"],
      locations: ["Hanoi"],
      remotePolicies: ["onsite"],
      countries: ["VN"],
      minimumSalary: { amount: 40_000_000, currency: "VND", period: "month" }
    };
    expect(match(all)?.score).toBe(100);
    expect(match(all)?.reasons.map(({ code }) => code)).toEqual(["role", "remote", "location", "country", "salary"]);
    // Six weights; salary unknown loses half of one.
    expect(match(all, { salary: null })?.score).toBe(92);
  });
});
