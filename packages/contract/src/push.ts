import { z } from "zod";
import { named } from "./common.js";

/**
 * FCM data messages from the server. Every value is text, as FCM data requires, and none holds personal data or job
 * content: the app reads the rest from the API. An app ignores a type it does not know, so new types can ship first.
 */
export const PUSH_MESSAGE_TYPES = ["feed_ready", "new_matches"] as const;

export const PushMessageSchema = named(
  "PushMessage",
  z.discriminatedUnion("type", [
    /** The user's latest preferences are matched: sync the feed. Shows nothing. */
    z.strictObject({ type: z.literal("feed_ready") }),
    /** After a scheduled scan: `count` matches the user has not seen yet, the feed's newCount. Shown as an alert. */
    z.strictObject({ type: z.literal("new_matches"), count: z.string().regex(/^[1-9]\d{0,5}$/) })
  ])
);

export type PushMessage = z.infer<typeof PushMessageSchema>;
