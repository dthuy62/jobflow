import { FEED_MAX_MATCHES } from "@jobflow/contract";
import { describe, expect, it } from "vitest";
import { MAX_MATCHES_PER_USER } from "../src/core/feed.js";
import { matchSoonKey, matchUserKey } from "../src/core/jobs.js";
import { compileMatcher, seniorityOf, type MatchableJob, type MatchPreferences } from "../src/core/matcher.js";
import { countriesIn } from "../src/core/vocabulary.js";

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

  it("queues at most one match a minute per user from saves, whatever the version: saving in a loop cannot fill the queue", () => {
    expect(matchSoonKey("u", new Date("2026-12-15T10:05:01Z"))).toBe(matchSoonKey("u", new Date("2026-12-15T10:05:59Z")));
    expect(matchSoonKey("u", new Date("2026-12-15T10:05:59Z"))).not.toBe(matchSoonKey("u", new Date("2026-12-15T10:06:00Z")));
    expect(matchSoonKey("u", new Date(0))).not.toBe(matchSoonKey("w", new Date(0)));
    expect(matchSoonKey("u", new Date(0))).not.toBe(matchUserKey("u", "v1", new Date(0)));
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

  it("reads the countries a location names, and none when it names none", () => {
    expect(countriesIn("Da Nang, Da Nang, Vietnam")).toEqual(["VN"]);
    expect(countriesIn("Hà Nội, Việt Nam")).toEqual(["VN"]);
    expect(countriesIn("Remote - US")).toEqual(["US"]);
    expect(countriesIn("London, UK")).toEqual(["GB"]);
    expect(countriesIn("Hong Kong; Singapore; Taiwan").sort()).toEqual(["HK", "SG", "TW"]);
    expect(countriesIn("Remote (United States | Canada)").sort()).toEqual(["CA", "US"]);
    expect(countriesIn("Belfast, Northern Ireland")).toEqual(["GB"]);
    expect(countriesIn("Papua New Guinea")).toEqual(["PG"]);
    // A city, a region of the world, or a word that only looks like a code names no country.
    expect(countriesIn("San Francisco, CA | New York City, NY")).toEqual([]);
    expect(countriesIn("Remote, Global")).toEqual([]);
    expect(countriesIn("Join us in Paris")).toEqual([]);
    // US states that share a country's name.
    expect(countriesIn("Atlanta, Georgia")).toEqual([]);
    expect(countriesIn("Newark, New Jersey")).toEqual([]);
    expect(countriesIn("Albuquerque, New Mexico")).toEqual([]);
    expect(countriesIn("Mexico City, Mexico")).toEqual(["MX"]);
    // A wrong or partial country hides the job, so a list with one unknown place is unknown.
    expect(countriesIn("San Francisco, CA; London, UK")).toEqual([]);
    expect(countriesIn("Remote (US, CA)")).toEqual([]);
    expect(countriesIn("Sao Paulo / SP / Brazil")).toEqual([]);
    // US towns named after countries.
    expect(countriesIn("Jersey City, NJ")).toEqual([]);
    expect(countriesIn("Lebanon, NH")).toEqual([]);
    expect(countriesIn("Peru, IL")).toEqual([]);
    expect(countriesIn("New England")).toEqual([]);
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

describe("the stage-1 matcher in Vietnamese", () => {
  it("ignores marks and case, both ways", () => {
    expect(match({ roles: ["Điều dưỡng"] }, { title: "DIEU DUONG KHOA NHI" })?.score).toBe(100);
    expect(match({ roles: ["dieu duong"] }, { title: "Điều dưỡng khoa Nhi" })?.score).toBe(100);
    expect(match({ roles: ["Nurse"], keywordsExclude: ["ca đêm"] }, { descriptionText: "Làm CA ĐÊM" })).toBeNull();
    expect(match({ roles: ["Nurse"], keywordsInclude: ["hoà nhập"] }, { descriptionText: "môi trường hòa nhập" })?.reasons).toContainEqual({
      code: "keyword",
      values: ["hoà nhập"]
    });
  });

  it("reads a role as its family of titles, in either language", () => {
    for (const title of ["Senior Android Developer", "Lập trình viên Android", "Android Engineer (Kotlin)"]) {
      expect(match({ roles: ["Android engineer"] }, { title })?.score).toBe(100);
    }
    expect(match({ roles: ["Android engineer"] }, { title: "iOS Developer" })).toBeNull();
    for (const title of ["QA Engineer", "Senior SDET", "Nhân viên kiểm thử phần mềm"]) {
      expect(match({ roles: ["tester"] }, { title })?.reasons).toEqual([{ code: "role", values: ["tester"] }]);
    }
    // QA or QC alone is as often a factory's quality control.
    for (const title of ["QA/QC Manager", "Kỹ thuật viên kiểm soát chất lượng QC", "Lễ tân kiêm thủ quỹ"]) {
      expect(match({ roles: ["tester"] }, { title })).toBeNull();
    }
    expect(match({ roles: ["Kế toán"] }, { title: "Senior Accountant" })?.score).toBe(100);
    // "dev" is a whole word: DevOps is not a developer title.
    expect(match({ roles: ["Java developer"] }, { title: "Java DevOps Specialist" })).toBeNull();
  });

  it("finds a city by any of its names", () => {
    for (const location of ["Ho Chi Minh City, Vietnam", "HCMC", "TP.HCM", "Saigon", "Thành phố Hồ Chí Minh"]) {
      expect(match({ roles: ["Nurse"], locations: ["TP. Hồ Chí Minh"] }, { location })?.reasons).toContainEqual({ code: "location", values: ["TP. Hồ Chí Minh"] });
    }
    expect(match({ roles: ["Nurse"], locations: ["Hà Nội"] }, { location: "Hanoi" })?.score).toBe(100);
    // Typed with "City" or the country, a place is still its province.
    expect(match({ roles: ["Nurse"], locations: ["Ho Chi Minh City"] }, { location: "Hồ Chí Minh" })?.score).toBe(100);
    expect(match({ roles: ["Nurse"], locations: ["Hà Nội, Việt Nam"] }, { location: "Hanoi" })?.score).toBe(100);
    // Elsewhere, "City" is part of the name: Mexico City is not all of Mexico.
    expect(match({ roles: ["Nurse"], locations: ["Mexico City"] }, { location: "Guadalajara, Mexico" })).toBeNull();
    // The country and "Province" are never part of a name; "City" is not either, in a place said to be in Vietnam.
    expect(match({ roles: ["Nurse"], locations: ["Thu Duc City, Việt Nam"] }, { location: "Thủ Đức, Hồ Chí Minh" })?.score).toBe(100);
    expect(match({ roles: ["Nurse"], locations: ["Bangkok Province"] }, { location: "Bangkok, Thailand" })?.score).toBe(100);
    expect(match({ roles: ["Nurse"], locations: ["Hội An, Việt Nam"] }, { location: "Hoi An, Quang Nam" })?.score).toBe(100);
    expect(match({ roles: ["Nurse"], locations: ["Đà Nẵng"] }, { location: "Danang" })?.score).toBe(100);
    expect(match({ roles: ["Nurse"], locations: ["Hà Nội"] }, { location: "Ho Chi Minh City" })).toBeNull();
  });

  it("reads the provinces merged in July 2025", () => {
    // A former province finds itself and the province it is now part of, not the other provinces merged with it.
    expect(match({ roles: ["Nurse"], locations: ["Bình Dương"] }, { location: "Thu Dau Mot, Binh Duong" })?.score).toBe(100);
    expect(match({ roles: ["Nurse"], locations: ["Bình Dương"] }, { location: "Ho Chi Minh City" })?.score).toBe(100);
    expect(match({ roles: ["Nurse"], locations: ["Bình Dương"] }, { location: "Vung Tau" })).toBeNull();
    // The current province finds every province merged into it.
    expect(match({ roles: ["Nurse"], locations: ["Hồ Chí Minh"] }, { location: "Bình Dương" })?.score).toBe(100);
    // Anything else is the phrase the user typed.
    expect(match({ roles: ["Nurse"], locations: ["Singapore"] }, { location: "Singapore" })?.score).toBe(100);
  });

  it("folds marks on Latin letters only, so other scripts stay exact", () => {
    expect(match({ keywordsInclude: ["ガス"] }, { title: "カス 担当" })).toBeNull();
    expect(match({ keywordsInclude: ["ガス"] }, { title: "ガス 担当" })?.score).toBe(100);
  });

  it("reads Vietnamese seniority words", () => {
    expect(seniorityOf("Giám đốc kinh doanh")).toBe("executive");
    expect(seniorityOf("Trưởng nhóm kỹ thuật")).toBe("lead");
    expect(seniorityOf("Fresher Java Developer")).toBe("junior");
    expect(seniorityOf("Thực tập sinh Marketing")).toBe("intern");
  });
});
