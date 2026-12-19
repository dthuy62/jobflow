/**
 * Stage 1 of matching: hard filters and a score from the user's preferences, with no AI.
 * The rules are in docs/superpowers/specs/2026-12-15-feed-stage1-design.md.
 */

import { clean, fold, placeNames, roleParts } from "./vocabulary.js";

export type SalaryPeriod = "hour" | "day" | "week" | "month" | "year";
export type Seniority = "intern" | "junior" | "mid" | "senior" | "lead" | "executive";
export type MatchReasonCode = "role" | "keyword" | "location" | "remote" | "country" | "salary" | "seniority";

/** What the matcher reads of a user's preferences: the contract's PreferencesDto without `aim`. */
export interface MatchPreferences {
  readonly roles: readonly string[];
  readonly keywordsInclude: readonly string[];
  readonly keywordsExclude: readonly string[];
  readonly locations: readonly string[];
  readonly remotePolicies: readonly ("remote" | "hybrid" | "onsite")[];
  readonly countries: readonly string[];
  readonly minimumSalary: { readonly amount: number; readonly currency: string; readonly period: SalaryPeriod } | null;
  readonly seniority: readonly Seniority[];
}

export interface MatchableJob {
  readonly title: string;
  readonly descriptionText: string;
  readonly location: string | null;
  readonly remotePolicy: "remote" | "hybrid" | "onsite" | "unknown";
  readonly salary: {
    readonly min: number | null;
    readonly max: number | null;
    readonly currency: string | null;
    readonly period: SalaryPeriod | null;
  } | null;
  readonly acceptedCountries: readonly string[];
}

export interface MatchReason {
  readonly code: MatchReasonCode;
  readonly values: readonly string[];
}

export interface Match {
  /** 0 to 100. */
  readonly score: number;
  readonly reasons: readonly MatchReason[];
}

const MAX_REASON_VALUES = 10;
const HOURS_PER_YEAR: Record<SalaryPeriod, number> = { hour: 2080, day: 260, week: 52, month: 12, year: 1 };

/** Read from the title, most senior first, so "Senior Director" is an executive. "Staff" is left out: a staff nurse is not a lead. */
const SENIORITY_WORDS: readonly (readonly [Seniority, readonly string[]])[] = [
  ["executive", ["director", "head of", "vp", "vice president", "chief", "giam doc", "truong phong"]],
  ["lead", ["lead", "principal", "truong nhom"]],
  ["senior", ["senior", "sr"]],
  ["mid", ["mid-level", "mid level", "intermediate"]],
  ["junior", ["junior", "jr", "entry level", "graduate", "fresher", "moi tot nghiep"]],
  ["intern", ["intern", "internship", "trainee", "apprentice", "thuc tap", "thuc tap sinh"]]
];

/** A whole word or phrase, in any case, with or without marks, in any script: "java" does not match "javascript". Test it on folded text. */
function phrase(term: string): RegExp {
  const escaped = fold(term).trim().replace(/[.*+?^${}()|[\]\\]/g, "\\$&").replace(/\s+/g, "\\s+");
  return new RegExp(`(?<![\\p{L}\\p{N}])${escaped}(?![\\p{L}\\p{N}])`, "iu");
}

const SENIORITY_PATTERNS = SENIORITY_WORDS.map(([level, words]) => [level, words.map(phrase)] as const);

export function seniorityOf(title: string): Seniority | null {
  const folded = fold(title);
  for (const [level, patterns] of SENIORITY_PATTERNS) {
    if (patterns.some((pattern) => pattern.test(folded))) return level;
  }
  return null;
}

/** Each set preference gives one criterion; an unknown on the job's side earns half. */
type Outcome = { readonly kind: "hit"; readonly reason: MatchReason } | { readonly kind: "unknown" } | { readonly kind: "miss" };

const hit = (code: MatchReasonCode, values: readonly string[]): Outcome => ({ kind: "hit", reason: { code, values: values.slice(0, MAX_REASON_VALUES) } });
const UNKNOWN: Outcome = { kind: "unknown" };
const MISS: Outcome = { kind: "miss" };

function yearly(amount: number, period: SalaryPeriod): number {
  return amount * HOURS_PER_YEAR[period];
}

/** A job's text as the matcher reads it. Folded once per job: job matching runs every user over the same jobs. */
interface FoldedJob {
  readonly title: string;
  readonly description: string;
  readonly location: string | null;
}

const foldedJobs = new WeakMap<MatchableJob, FoldedJob>();

function folded(job: MatchableJob): FoldedJob {
  let text = foldedJobs.get(job);
  if (!text) {
    text = { title: fold(job.title), description: fold(job.descriptionText), location: job.location === null ? null : clean(job.location) };
    foldedJobs.set(job, text);
  }
  return text;
}

/** A role names a family of titles ("Android engineer" also finds "Lập trình viên Android"), or is one phrase. */
function roleTest(role: string): (title: string) => boolean {
  const whole = phrase(role);
  const parts = roleParts(role);
  if (parts === null) return (title) => whole.test(title);
  const rest = parts.rest ? phrase(parts.rest) : null;
  const family = parts.family.map(phrase);
  return (title) => whole.test(title) || ((rest === null || rest.test(title)) && family.some((member) => member.test(title)));
}

/** Compiles the preferences once, for matching many jobs. */
export function compileMatcher(preferences: MatchPreferences): (job: MatchableJob) => Match | null {
  const terms = (list: readonly string[]) => list.map((term) => ({ term, pattern: phrase(term) }));
  const roles = preferences.roles.map((term) => ({ term, test: roleTest(term) }));
  const include = terms(preferences.keywordsInclude);
  const exclude = terms(preferences.keywordsExclude);
  const locations = preferences.locations.map((term) => ({ term, patterns: placeNames(term).map(phrase) }));
  const { remotePolicies, countries, minimumSalary, seniority } = preferences;

  const what = (job: FoldedJob): Outcome[] => {
    if (roles.length === 0 && include.length === 0) return [];
    const roleHits = roles.filter(({ test }) => test(job.title)).map(({ term }) => term);
    const keywordHits = include.filter(({ pattern }) => pattern.test(job.title) || pattern.test(job.description)).map(({ term }) => term);
    if (roleHits.length === 0 && keywordHits.length === 0) return [MISS];
    // "What" weighs two: one hit for each of the two weights, role first.
    const outcomes = [...(roleHits.length > 0 ? [hit("role", roleHits)] : []), ...(keywordHits.length > 0 ? [hit("keyword", keywordHits)] : [])];
    return outcomes.length === 2 ? outcomes : [outcomes[0] as Outcome, outcomes[0] as Outcome];
  };

  const remote = (job: MatchableJob): Outcome[] => {
    if (remotePolicies.length === 0) return [];
    if (job.remotePolicy === "unknown") return [UNKNOWN];
    return [remotePolicies.includes(job.remotePolicy) ? hit("remote", [job.remotePolicy]) : MISS];
  };

  const location = (job: MatchableJob, place: string | null): Outcome[] => {
    if (locations.length === 0) return [];
    // Remote work does not depend on the place; `countries` still limits it.
    if (job.remotePolicy === "remote" || place === null) return [UNKNOWN];
    const found = locations.filter(({ patterns }) => patterns.some((pattern) => pattern.test(place))).map(({ term }) => term);
    return [found.length > 0 ? hit("location", found) : MISS];
  };

  const country = (job: MatchableJob): Outcome[] => {
    if (countries.length === 0) return [];
    if (job.acceptedCountries.length === 0) return [UNKNOWN];
    const shared = countries.filter((code) => job.acceptedCountries.includes(code));
    return [shared.length > 0 ? hit("country", shared) : MISS];
  };

  const salary = (job: MatchableJob): Outcome[] => {
    if (minimumSalary === null) return [];
    const pay = job.salary?.max ?? job.salary?.min ?? null;
    // Another currency, or no period, cannot be compared without guessing.
    if (pay === null || job.salary?.currency !== minimumSalary.currency || !job.salary.period) return [UNKNOWN];
    return [yearly(pay, job.salary.period) >= yearly(minimumSalary.amount, minimumSalary.period) ? hit("salary", []) : MISS];
  };

  const level = (job: MatchableJob): Outcome[] => {
    if (seniority.length === 0) return [];
    const found = seniorityOf(job.title);
    if (found === null) return [UNKNOWN];
    return [seniority.includes(found) ? hit("seniority", [found]) : MISS];
  };

  return (job) => {
    const text = folded(job);
    if (exclude.some(({ pattern }) => pattern.test(text.title) || pattern.test(text.description))) return null;
    const outcomes = [...what(text), ...remote(job), ...location(job, text.location), ...country(job), ...salary(job), ...level(job)];
    if (outcomes.some(({ kind }) => kind === "miss")) return null;
    const reasons: MatchReason[] = [];
    for (const outcome of outcomes) {
      if (outcome.kind === "hit" && !reasons.some(({ code }) => code === outcome.reason.code)) reasons.push(outcome.reason);
    }
    // A job that meets nothing the user asked for, only unknowns, is not a match.
    if (reasons.length === 0) return null;
    const earned = outcomes.reduce((sum, { kind }) => sum + (kind === "hit" ? 1 : 0.5), 0);
    return { score: Math.round((100 * earned) / outcomes.length), reasons };
  };
}
