import { FeedPageDtoSchema, JobDtoSchema, OpaqueIdSchema, type FeedItemDto } from "@jobflow/contract";
import type { FastifyInstance } from "fastify";
import { z } from "zod";
import type { MatchReason } from "../../core/matcher.js";
import type { FeedCursor, FeedReader, FeedRow } from "../../core/ports.js";
import { ApiError, parseRequest, stored } from "../errors.js";

const DEFAULT_LIMIT = 20;
const MAX_LIMIT = 100;
const REASON_MAX_CHARS = 200;

const FeedQuerySchema = z.object({
  cursor: OpaqueIdSchema.optional(),
  limit: z.coerce.number().int().min(1).max(MAX_LIMIT).default(DEFAULT_LIMIT),
  markSeen: z
    .enum(["true", "false"])
    .default("false")
    .transform((value) => value === "true")
});
const JobParamsSchema = z.strictObject({ jobId: OpaqueIdSchema });

/** The cursor is the last row's sort key as hex JSON, which keeps to the contract's id characters. 16 digits of microseconds reach 2286, within what PostgreSQL can cast. */
const CursorSchema = z.tuple([z.number().int().min(0).max(100), z.string().regex(/^-?\d{1,16}$/), z.uuid()]);

export function encodeCursor({ score, firstSeenMicros, jobId }: FeedCursor): string {
  return Buffer.from(JSON.stringify([score, firstSeenMicros, jobId])).toString("hex");
}

function decodeCursor(cursor: string): FeedCursor {
  const invalid = () => new ApiError(400, "VALIDATION_ERROR", "The request is not valid.", { fields: ["cursor"] });
  if (!/^(?:[0-9a-f]{2})+$/.test(cursor)) throw invalid();
  let value: unknown;
  try {
    value = JSON.parse(Buffer.from(cursor, "hex").toString("utf8"));
  } catch {
    throw invalid();
  }
  const parsed = CursorSchema.safeParse(value);
  if (!parsed.success) throw invalid();
  const [score, firstSeenMicros, jobId] = parsed.data;
  return { score, firstSeenMicros, jobId };
}

const REMOTE_WORDS: Readonly<Record<string, string>> = { remote: "Remote", hybrid: "Hybrid", onsite: "On-site" };

/** English for builds that predate `matchReasons`. */
function sentence({ code, values }: MatchReason): string {
  const list = values.join(", ");
  const text = {
    role: `Matches your role: ${list}`,
    keyword: `Mentions ${list}`,
    location: `In ${list}`,
    remote: REMOTE_WORDS[values[0] ?? ""] ?? "Work policy matches",
    country: `Open to ${list}`,
    salary: "Salary meets your minimum",
    seniority: `${list.charAt(0).toUpperCase()}${list.slice(1)} level`
  }[code];
  return text.slice(0, REASON_MAX_CHARS);
}

const toItem = (row: FeedRow): FeedItemDto =>
  ({
    job: row.job,
    reasons: row.reasons.map(sentence),
    matchReasons: row.reasons,
    matchScore: row.score,
    // Phase 3 fills these, from evaluations and the tracker.
    evaluation: null,
    trackerStatus: null,
    matchedAt: row.matchedAt.toISOString()
  }) as FeedItemDto;

export function registerFeedRoutes(scope: FastifyInstance, feed: FeedReader): void {
  scope.get("/feed", async (request) => {
    const { cursor, limit, markSeen } = parseRequest(FeedQuerySchema, request.query);
    const after = cursor === undefined ? null : decodeCursor(cursor);
    const userId = request.auth.userId;
    // One extra row says whether there is a next page.
    const [rows, status] = await stored(request, "feed", () => Promise.all([feed.page(userId, after, limit + 1), feed.status(userId, after === null, markSeen)]));
    const page = rows.slice(0, limit);
    const last = page.at(-1);
    return FeedPageDtoSchema.parse({
      items: page.map(toItem),
      nextCursor: rows.length > limit && last ? encodeCursor(last.cursor) : null,
      state: status.matching ? "matching" : "ready",
      overview: status.overview && { ...status.overview, lastScanAt: status.overview.lastScanAt?.toISOString() ?? null }
    });
  });

  scope.get("/jobs/:jobId", async (request) => {
    const { jobId } = parseRequest(JobParamsSchema, request.params);
    const job = await stored(request, "feed", () => feed.job(jobId));
    if (!job) throw new ApiError(404, "NOT_FOUND", "Not found.");
    return JobDtoSchema.parse(job);
  });
}
