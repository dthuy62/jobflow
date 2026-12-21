import type { UserId } from "./identity.js";
import { tidyLocation, tidyTitle } from "./job-text.js";
import { compileMatcher } from "./matcher.js";
import { SourceError, type JobIndex, type JobSource, type MatchRow, type MatchStore } from "./ports.js";

/** The contract's FEED_MAX_MATCHES; a test keeps them equal. */
export const MAX_MATCHES_PER_USER = 500;
/** More than any real board lists; a board over it is refused rather than stored and matched. */
export const MAX_POSTINGS_PER_BOARD = 10_000;
const JOB_BATCH = 500;
/** Bounds one run of job matching well inside the queue's expiry; what is left waits for the next run. */
const DUE_BATCHES_PER_RUN = 20;

export interface FeedDeps {
  readonly index: JobIndex;
  readonly store: MatchStore;
}

type Ranked = MatchRow & { readonly firstSeenUs: number };

/** Best first; equal scores keep the newest job, then the higher id, the order the feed and the cap use. */
const byRank = (a: Ranked, b: Ranked) => b.score - a.score || b.firstSeenUs - a.firstSeenUs || (a.jobId < b.jobId ? 1 : a.jobId > b.jobId ? -1 : 0);

/** Matches one user's saved preferences against every open job, and replaces their matches. True when it wrote them. */
export async function matchUser({ index, store }: FeedDeps, userId: UserId): Promise<boolean> {
  const saved = await store.preferences(userId);
  // A job queued for preferences that are already matched has nothing to do.
  if (!saved || saved.matched) return false;
  let best: Ranked[] = [];
  // Invalid stored preferences match nothing, and the version is still recorded so the sweep stops.
  if (saved.preferences) {
    const match = compileMatcher(saved.preferences);
    for (let afterId: string | null = null; ; ) {
      const batch = await index.openJobs(afterId, JOB_BATCH);
      for (const job of batch) {
        const found = match(job);
        if (found) best.push({ jobId: job.id, firstSeenUs: job.firstSeenUs, ...found });
      }
      // Bounded memory: never more than twice the cap held.
      if (best.length > 2 * MAX_MATCHES_PER_USER) best = best.sort(byRank).slice(0, MAX_MATCHES_PER_USER);
      if (batch.length < JOB_BATCH) break;
      afterId = (batch.at(-1) as { id: string }).id;
    }
  }
  return store.replaceMatches(userId, saved.version, saved, best.sort(byRank).slice(0, MAX_MATCHES_PER_USER));
}

/**
 * Matches the jobs scans marked (new, edited or reopened) against every user, then clears their
 * marks. A run that fails leaves the marks, so the next run matches the same jobs. Returns how many it matched.
 */
export async function matchDueJobs({ index, store }: FeedDeps): Promise<number> {
  let matched = 0;
  for (let run = 0; run < DUE_BATCHES_PER_RUN; run++) {
    const due = await index.dueJobs(JOB_BATCH);
    if (due.length === 0) break;
    // shortcut: loads every user's preferences at once; page through users when there are tens of thousands.
    const users = await store.allPreferences();
    const rows: (MatchRow & { userId: UserId })[] = [];
    for (const { userId, preferences } of users) {
      const match = compileMatcher(preferences);
      for (const { job } of due) {
        const found = match(job);
        if (found) rows.push({ userId, jobId: job.id, ...found });
      }
    }
    await store.writeJobMatches(
      due.map(({ job }) => job.id),
      users,
      rows,
      MAX_MATCHES_PER_USER
    );
    await index.markMatched(due);
    matched += due.length;
    if (due.length < JOB_BATCH) break;
  }
  return matched;
}

export interface ScanResult {
  readonly seen: number;
  readonly toMatch: number;
  readonly skipped: number;
}

/** Reads one company's board into the index, marking what changed to be matched. A failed read changes nothing. */
export async function scanCompany(
  deps: FeedDeps & { readonly sources: Readonly<Record<string, JobSource>> },
  companyId: string,
  signal: AbortSignal
): Promise<ScanResult | undefined> {
  const company = await deps.index.company(companyId);
  if (!company) return undefined;
  const source = deps.sources[company.source];
  // A source switched off, such as a development-only one in production, lists nothing: its jobs close.
  if (!source) return { seen: 0, ...(await deps.index.recordScan(company.id, [])) };
  const { jobs, dropped } = await source.fetchJobs(company.slug, company.name, signal);
  if (jobs.length + dropped > MAX_POSTINGS_PER_BOARD) {
    throw new SourceError("TOO_MANY_POSTINGS", `The board lists ${jobs.length + dropped} postings, over ${MAX_POSTINGS_PER_BOARD}.`);
  }
  // A board that lists postings none of which can be read has changed shape: closing all its jobs would be wrong.
  if (jobs.length === 0 && dropped > 0) throw new SourceError("UNREADABLE", `None of the ${dropped} postings could be read.`);
  const tidy = jobs.map((job) => ({ ...job, title: tidyTitle(job.title), location: tidyLocation(job.location) }));
  const { toMatch, skipped } = await deps.index.recordScan(company.id, tidy);
  return { seen: jobs.length + dropped, toMatch, skipped: skipped + dropped };
}
