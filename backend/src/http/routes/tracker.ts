import { OpaqueIdSchema, TimestampSchema, TrackerEntryDtoSchema, TrackerPageDtoSchema, TrackerUpdateRequestSchema } from "@jobflow/contract";
import type { FastifyInstance } from "fastify";
import { z } from "zod";
import type { TrackerCursor, TrackerRepository, TrackerRow } from "../../core/ports.js";
import { ApiError, parseRequest, stored } from "../errors.js";

const DEFAULT_LIMIT = 20;
const MAX_LIMIT = 100;

const JobParamsSchema = z.strictObject({ jobId: OpaqueIdSchema });
const DeleteQuerySchema = z.strictObject({ updatedAt: TimestampSchema });
const PageQuerySchema = z.object({
  cursor: OpaqueIdSchema.optional(),
  limit: z.coerce.number().int().min(1).max(MAX_LIMIT).default(DEFAULT_LIMIT)
});

/**
 * The cursor is the last row's sort key as hex JSON, like the feed's.
 * Micros have at most 17 digits: every such value casts to a timestamptz (about 1200 BC to 5138 AD). Stored times fit: writes clamp to now(), and the contract's earliest year, 0000, is 17 digits. More digits can overflow in PostgreSQL.
 */
const CursorSchema = z.tuple([z.string().regex(/^-?\d{1,17}$/), z.uuid()]);

const encodeCursor = ({ updatedAtMicros, jobId }: TrackerCursor): string => Buffer.from(JSON.stringify([updatedAtMicros, jobId])).toString("hex");

function decodeCursor(cursor: string): TrackerCursor {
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
  return { updatedAtMicros: parsed.data[0], jobId: parsed.data[1] };
}

const toEntry = ({ job, status, updatedAt }: TrackerRow) => TrackerEntryDtoSchema.parse({ job, status, updatedAt: updatedAt.toISOString() });

export function registerTrackerRoutes(scope: FastifyInstance, tracker: TrackerRepository): void {
  scope.put("/jobs/:jobId/tracker", async (request, reply) => {
    const { jobId } = parseRequest(JobParamsSchema, request.params);
    const { status, updatedAt } = parseRequest(TrackerUpdateRequestSchema, request.body);
    const row = await stored(request, "tracker", () => tracker.mark(request.auth.userId, jobId, status, new Date(updatedAt)));
    if (row === undefined) throw new ApiError(404, "NOT_FOUND", "Not found.");
    return row === null ? reply.status(204).send() : toEntry(row);
  });

  scope.delete("/jobs/:jobId/tracker", async (request, reply) => {
    const { jobId } = parseRequest(JobParamsSchema, request.params);
    const { updatedAt } = parseRequest(DeleteQuerySchema, request.query);
    const row = await stored(request, "tracker", () => tracker.mark(request.auth.userId, jobId, null, new Date(updatedAt)));
    if (row === undefined) throw new ApiError(404, "NOT_FOUND", "Not found.");
    return reply.status(204).send();
  });

  scope.get("/tracker", async (request) => {
    const { cursor, limit } = parseRequest(PageQuerySchema, request.query);
    const after = cursor === undefined ? null : decodeCursor(cursor);
    // One extra row says whether there is a next page.
    const rows = await stored(request, "tracker", () => tracker.page(request.auth.userId, after, limit + 1));
    const page = rows.slice(0, limit);
    const last = page.at(-1);
    return TrackerPageDtoSchema.parse({ items: page.map(toEntry), nextCursor: rows.length > limit && last ? encodeCursor(last.cursor) : null });
  });
}
