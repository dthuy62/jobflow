import type { UserId } from "./identity.js";
import { compileMatcher } from "./matcher.js";
import type { JobIndex, JobSource, MatchRow, MatchStore } from "./ports.js";

/** The contract's FEED_MAX_MATCHES; a test keeps them equal. */
export const MAX_MATCHES_PER_USER = 500;
const JOB_BATCH = 500;

export interface FeedDeps {
  readonly index: JobIndex;
  readonly store: MatchStore;
}

const byScore = (a: MatchRow, b: MatchRow) => b.score - a.score;

/** Matches one user's saved preferences against every open job, and replaces their matches. */
export async function matchUser({ index, store }: FeedDeps, userId: UserId): Promise<void> {
  const saved = await store.preferences(userId);
  // A job queued for preferences that are already matched has nothing to do.
  if (!saved || saved.matched) return;
  let best: MatchRow[] = [];
  // Invalid stored preferences match nothing, and the version is still recorded so the sweep stops.
  if (saved.preferences) {
    const match = compileMatcher(saved.preferences);
    for (let afterId: string | null = null; ; ) {
      const batch = await index.openJobs(afterId, JOB_BATCH);
      for (const job of batch) {
        const found = match(job);
        if (found) best.push({ jobId: job.id, ...found });
      }
      // Bounded memory: never more than twice the cap held.
      if (best.length > 2 * MAX_MATCHES_PER_USER) best = best.sort(byScore).slice(0, MAX_MATCHES_PER_USER);
      if (batch.length < JOB_BATCH) break;
      afterId = (batch.at(-1) as { id: string }).id;
    }
  }
  await store.replaceMatches(userId, saved.version, saved.readAt, best.sort(byScore).slice(0, MAX_MATCHES_PER_USER));
}

/** Matches jobs new to the index against every user. */
export async function matchNewJobs({ index, store }: FeedDeps, jobIds: readonly string[]): Promise<void> {
  if (jobIds.length === 0) return;
  const jobs = await index.openJobsById(jobIds);
  // shortcut: loads every user's preferences at once; page through users when there are tens of thousands.
  const users = await store.allPreferences();
  const rows: (MatchRow & { userId: UserId; version: string })[] = [];
  for (const { userId, version, preferences } of users) {
    const match = compileMatcher(preferences);
    for (const job of jobs) {
      const found = match(job);
      if (found) rows.push({ userId, version, jobId: job.id, ...found });
    }
  }
  await store.addMatches(rows, MAX_MATCHES_PER_USER);
}

export interface ScanResult {
  readonly seen: number;
  readonly newJobs: number;
  readonly skipped: number;
}

/** Reads one company's board, updates the index, and matches the new jobs. A failed read changes nothing. */
export async function scanCompany(
  deps: FeedDeps & { readonly sources: Readonly<Record<string, JobSource>> },
  companyId: string,
  signal: AbortSignal
): Promise<ScanResult | undefined> {
  const company = await deps.index.company(companyId);
  if (!company) return undefined;
  const source = deps.sources[company.source];
  if (!source) throw new Error(`No job source for ${company.source}.`);
  const { jobs, dropped } = await source.fetchJobs(company.slug, company.name, signal);
  // A board that lists postings none of which can be read has changed shape: closing all its jobs would be wrong.
  if (jobs.length === 0 && dropped > 0) throw new Error(`None of the ${dropped} postings could be read.`);
  const { newJobIds, skipped } = await deps.index.recordScan(company.id, jobs);
  await matchNewJobs(deps, newJobIds);
  return { seen: jobs.length + dropped, newJobs: newJobIds.length, skipped: skipped + dropped };
}
