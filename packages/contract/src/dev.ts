import { z } from "zod";
import { named } from "./common.js";

/**
 * Development only: a test push to the caller's own devices, through the real queue, worker and FCM. The request
 * names no user, device or token, so it can reach no one else. The types are the real push messages.
 */
export const DevPushRequestSchema = named(
  "DevPushRequest",
  z.discriminatedUnion("type", [
    z.strictObject({ type: z.literal("feed_ready") }),
    z.strictObject({ type: z.literal("new_matches"), count: z.number().int().min(1).max(999_999) })
  ])
);

export type DevPushRequest = z.infer<typeof DevPushRequestSchema>;

/**
 * A test push as the queue last saw it. `error` is FCM's status and codes, or the failure's code; never a token. A
 * `queued` or `sending` push with an `error` failed and is being retried, which takes about a minute to turn `failed`.
 */
export const DevPushDtoSchema = named(
  "DevPushDto",
  z.strictObject({
    id: z.uuid(),
    state: z.enum(["queued", "sending", "sent", "failed"]),
    /** Devices FCM took it for. */
    sent: z.number().int().nonnegative(),
    /** Devices whose token FCM no longer accepts; they were forgotten. */
    removedTokens: z.number().int().nonnegative(),
    error: z.string().max(120).nullable()
  })
);

export type DevPushDto = z.infer<typeof DevPushDtoSchema>;
