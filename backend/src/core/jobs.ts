import { z } from "zod";
import { PushMessagePayload, type PushMessage } from "./push.js";

export interface RetryPolicy {
  readonly limit: number;
  readonly delaySeconds: number;
  readonly backoff: boolean;
}

export const DEFAULT_RETRY: RetryPolicy = { limit: 3, delaySeconds: 5, backoff: true };
/** How long a job may run before it counts as failed and is retried. */
export const JOB_EXPIRE_SECONDS = 300;

export interface JobDefinition<T> {
  readonly name: string;
  /** Must fit what JSON can hold, because the payload is stored as JSON and parsed again when it runs. */
  readonly schema: z.ZodType<T>;
  readonly retry?: RetryPolicy;
  readonly expireSeconds?: number;
}

/** What a handler returns is kept as the job's output, for `JobQueue.status`. */
export type JobHandler<T> = (payload: T, signal: AbortSignal) => Promise<unknown>;

/** A job as the queue last saw it. `error` is the last failure's code, never its text. */
export interface JobStatus<T> {
  readonly state: "queued" | "running" | "done" | "failed";
  readonly payload: T;
  readonly output: unknown;
  readonly error: string | null;
}

export interface JobQueue {
  /**
   * Validates first, so a bad payload never reaches the queue. An `idempotencyKey` enqueues once
   * for as long as the job's row is kept, including after it failed. So a retry the user asks for
   * needs a new key, such as one with an attempt number, and a key can run again after retention.
   * Returns the job's id, or undefined when the key dropped a repeat.
   */
  enqueue<T>(job: JobDefinition<T>, payload: T, options?: { readonly idempotencyKey?: string }): Promise<string | undefined>;
  /** Undefined for an id the queue does not hold for this job, including one it no longer keeps. */
  status<T>(job: JobDefinition<T>, id: string): Promise<JobStatus<T> | undefined>;
}

export const systemHeartbeat: JobDefinition<Record<string, never>> = {
  name: "system.heartbeat",
  schema: z.strictObject({})
};

const Uuid = z.uuid();

/** Twice a day: queues one scan per company. */
export const scanAll: JobDefinition<Record<string, never>> = { name: "jobs.scan-all", schema: z.strictObject({}) };

/** Reads one company's job board into the index, marking new, edited and reopened jobs to be matched. */
export const scanCompanyJob: JobDefinition<{ companyId: string }> = {
  name: "jobs.scan-company",
  schema: z.strictObject({ companyId: Uuid }),
  // A board that is down is tried again at the next scan; retrying sooner only adds load on it.
  retry: { limit: 1, delaySeconds: 60, backoff: false }
};

/** Every minute: matches the jobs scans marked against every user. A failed run leaves the marks for the next one. */
export const matchDueJobsJob: JobDefinition<Record<string, never>> = { name: "feed.match-jobs", schema: z.strictObject({}) };

/** Every minute: queues a match for each user whose saved preferences are not matched yet. */
export const matchPending: JobDefinition<Record<string, never>> = { name: "feed.match-pending", schema: z.strictObject({}) };

/**
 * Enqueues once per user, version and hour: a job that failed for good is tried again the next
 * hour, where a key with no time in it would be ignored for as long as the queue keeps the failed row.
 */
export function matchUserKey(userId: string, version: string, now: Date): string {
  return `${userId}:${version}:${now.toISOString().slice(0, 13)}`;
}

/**
 * A save's match, once per user and minute whatever the version: saving in a loop cannot fill the queue. A later save
 * in the same minute is matched by the minute sweep, which keys by version.
 */
export function matchSoonKey(userId: string, now: Date): string {
  return `${userId}:soon:${now.toISOString().slice(0, 16)}`;
}

/** Matches one user's preferences, as saved at `version`, against every open job. */
export const matchUserJob: JobDefinition<{ userId: string; version: string }> = {
  name: "feed.match-user",
  schema: z.strictObject({ userId: Uuid, version: z.string().min(1).max(64) })
};

/** After each scan: alerts users with matches they have neither seen nor been told about. */
export const notifyNewMatches: JobDefinition<Record<string, never>> = { name: "feed.notify-new-matches", schema: z.strictObject({}) };

/** Sends one push to every device of a user. */
export const pushSend: JobDefinition<{ userId: string; message: PushMessage }> = {
  name: "push.send",
  schema: z.strictObject({ userId: Uuid, message: PushMessagePayload })
};

/** Once a day: deletes guests nobody has used for `GUEST_IDLE_DAYS`. */
export const removeIdleGuestsJob: JobDefinition<Record<string, never>> = { name: "users.remove-idle-guests", schema: z.strictObject({}) };
/** Long enough for a break in a job search (owner, 2026-12-23). */
export const GUEST_IDLE_DAYS = 90;

/** Every job the system runs. The migrate step creates their queues; nothing creates a queue at run time. */
export const ALL_JOBS: readonly JobDefinition<never>[] = [systemHeartbeat, scanAll, scanCompanyJob, matchDueJobsJob, matchPending, matchUserJob, notifyNewMatches, pushSend, removeIdleGuestsJob] as JobDefinition<never>[];
