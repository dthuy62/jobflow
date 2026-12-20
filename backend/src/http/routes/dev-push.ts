import { DevPushRequestSchema, type DevPushDto } from "@jobflow/contract";
import type { FastifyInstance } from "fastify";
import { z } from "zod";
import { pushSend, type JobQueue, type JobStatus } from "../../core/jobs.js";
import { ApiError, parseRequest, stored } from "../errors.js";

const PushParamsSchema = z.strictObject({ pushId: z.uuid() });
const SendResultSchema = z.object({ sent: z.number().int().nonnegative(), removedTokens: z.number().int().nonnegative() });
const STATES = { queued: "queued", running: "sending", done: "sent", failed: "failed" } as const;

function dto(id: string, status: Pick<JobStatus<unknown>, "state" | "output" | "error">): DevPushDto {
  const result = SendResultSchema.safeParse(status.output);
  return {
    id,
    state: STATES[status.state],
    sent: result.success ? result.data.sent : 0,
    removedTokens: result.success ? result.data.removedTokens : 0,
    error: status.error
  };
}

/**
 * Development only (see createServer): a test push to the caller's own devices. The user comes from the token, never
 * the body, and another user's push is a 404 like a missing one. The API only queues; the worker holds the FCM key.
 */
export function registerDevPushRoutes(scope: FastifyInstance, jobs: Pick<JobQueue, "enqueue" | "status">): void {
  scope.post("/dev/push", async (request, reply) => {
    const message = parseRequest(DevPushRequestSchema, request.body);
    const id = await stored(request, "dev push", () => jobs.enqueue(pushSend, { userId: request.auth.userId, message }));
    if (id === undefined) throw new Error("A push with no idempotency key was dropped as a repeat.");
    return reply.status(202).send(dto(id, { state: "queued", output: null, error: null }));
  });

  scope.get("/dev/push/:pushId", async (request) => {
    const { pushId } = parseRequest(PushParamsSchema, request.params);
    const status = await stored(request, "dev push", () => jobs.status(pushSend, pushId));
    if (!status || status.payload.userId !== request.auth.userId) throw new ApiError(404, "NOT_FOUND", "Not found.");
    return dto(pushId, status);
  });
}
