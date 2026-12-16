import { z } from "zod";
import { NameSchema, OpaqueIdSchema, TimestampSchema, named } from "./common.js";
import { EvaluationStageSchema } from "./evaluations.js";
import { JobSummaryDtoSchema } from "./jobs.js";
import { TrackerStatusSchema } from "./tracker.js";

/** At most this many matches are kept per user, best first. */
export const FEED_MAX_MATCHES = 500;

/** Which of the user's preferences a job meets. The app writes the sentence in its own language. */
export const MatchReasonCodeSchema = named(
  "MatchReasonCode",
  z.enum(["role", "keyword", "location", "remote", "country", "salary", "seniority"])
);

/**
 * `values` are what matched, in the user's own words or the contract's enum values: the role or
 * keywords for `role` and `keyword`, the place for `location`, the policy for `remote`, ISO codes
 * for `country`, the level for `seniority`. `salary` has none: the stated pay meets the minimum.
 */
const MatchReasonSchema = z.strictObject({
  code: MatchReasonCodeSchema,
  values: z.array(NameSchema).max(10)
});

/** The AI evaluation of this job for this user, when one exists. Phase 3 fills it. */
const FeedEvaluationSchema = z.strictObject({
  evaluationId: OpaqueIdSchema,
  stage: EvaluationStageSchema,
  /** Present when the stage is done. */
  score: z.number().min(0).max(100).nullable()
});

/** One job that matches the user, and why. Best match first, then newest. */
export const FeedItemDtoSchema = named(
  "FeedItemDto",
  z.strictObject({
    job: JobSummaryDtoSchema,
    /** English sentences, kept for older builds. New builds write their own from `matchReasons`. */
    reasons: z.array(NameSchema).min(1).max(10),
    matchReasons: z.array(MatchReasonSchema).min(1).max(10),
    /** How well the job meets the preferences the user set, 0 to 100. Rule-based, not AI. */
    matchScore: z.number().int().min(0).max(100),
    evaluation: FeedEvaluationSchema.nullable(),
    trackerStatus: TrackerStatusSchema.nullable(),
    matchedAt: TimestampSchema
  })
);

/**
 * `matching`: the user's latest preferences are not matched yet, so the items may be from the
 * ones before, or none. Ask again shortly. `ready`: the items are up to date; none means no match.
 */
export const FeedStateSchema = named("FeedState", z.enum(["ready", "matching"]));

const FeedOverviewSchema = z.strictObject({
  /** Matches since the first page was last fetched without `markSeen=false`. Such a fetch resets it. */
  newCount: z.number().int().nonnegative(),
  /** All of the user's matches on open jobs. */
  totalCount: z.number().int().nonnegative(),
  /** Open jobs in the shared index, which the matcher looked at. */
  jobsConsidered: z.number().int().nonnegative(),
  /** When the last job source scan finished; null before the first. */
  lastScanAt: TimestampSchema.nullable()
});

export const FeedPageDtoSchema = named(
  "FeedPageDto",
  z.strictObject({
    items: z.array(FeedItemDtoSchema),
    nextCursor: OpaqueIdSchema.nullable(),
    state: FeedStateSchema,
    /** On the first page only, the one without a cursor; null on later pages. */
    overview: FeedOverviewSchema.nullable()
  })
);

export type MatchReasonCode = z.infer<typeof MatchReasonCodeSchema>;
export type FeedItemDto = z.infer<typeof FeedItemDtoSchema>;
export type FeedState = z.infer<typeof FeedStateSchema>;
export type FeedPageDto = z.infer<typeof FeedPageDtoSchema>;
