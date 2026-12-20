import { parseArgs } from "node:util";
import type { Pool } from "pg";
import { z } from "zod";
import { pushSend, type JobQueue } from "../core/jobs.js";
import type { PushMessage } from "../core/push.js";

const USAGE = "Usage: npm run push:test [-- --type new_matches|feed_ready] [--count 1-999999] [--user <user id>]";
const ArgsSchema = z.strictObject({
  type: z.enum(["new_matches", "feed_ready"]).default("new_matches"),
  count: z.coerce.number().int().min(1).max(999_999).default(3),
  user: z.uuid().optional()
});
const SendResultSchema = z.object({ sent: z.number().int(), removedTokens: z.number().int() });

export interface PushTestArgs {
  readonly message: PushMessage;
  readonly userId?: string;
}

/** Throws the usage for anything it does not take, so a typo never sends a default push. */
export function parsePushTestArgs(argv: readonly string[]): PushTestArgs {
  try {
    const { values } = parseArgs({ args: [...argv], options: { type: { type: "string" }, count: { type: "string" }, user: { type: "string" } }, strict: true });
    const { type, count, user } = ArgsSchema.parse(values);
    return { message: type === "feed_ready" ? { type } : { type, count }, ...(user ? { userId: user } : {}) };
  } catch {
    throw new Error(USAGE);
  }
}

const plural = (n: number, word: string) => `${n} ${word}${n === 1 ? "" : "s"}`;

/**
 * Development only (the CLI checks): queues the real push.send for one user, by default the one whose device
 * registered last, then waits for the worker. Polling is fine here: a person runs it once and waits a few seconds.
 */
export async function runPushTest(
  deps: { readonly pool: Pick<Pool, "query">; readonly queue: Pick<JobQueue, "enqueue" | "status"> },
  args: PushTestArgs,
  { pollMs = 500, timeoutMs = 20_000 }: { pollMs?: number; timeoutMs?: number } = {}
): Promise<{ ok: boolean; line: string }> {
  let userId = args.userId;
  if (userId === undefined) {
    const { rows } = await deps.pool.query<{ user_id: string }>("SELECT user_id FROM devices ORDER BY updated_at DESC LIMIT 1");
    userId = rows[0]?.user_id;
    if (userId === undefined) return { ok: false, line: "No device is registered. Open the dev app and sign in first." };
  } else {
    const { rows } = await deps.pool.query<{ devices: number }>("SELECT count(*)::int AS devices FROM devices WHERE user_id = $1", [userId]);
    if (!rows[0]?.devices) return { ok: false, line: `User ${userId.slice(0, 8)}… has no registered device. Open the dev app and sign in first.` };
  }

  const id = await deps.queue.enqueue(pushSend, { userId, message: args.message });
  if (id === undefined) throw new Error("The push was dropped as a repeat.");
  const what = args.message.type === "new_matches" ? `new_matches (${args.message.count})` : args.message.type;
  const deadline = Date.now() + timeoutMs;
  for (;;) {
    const status = await deps.queue.status(pushSend, id);
    if (status?.state === "done") {
      const result = SendResultSchema.safeParse(status.output);
      const { sent, removedTokens } = result.success ? result.data : { sent: 0, removedTokens: 0 };
      const dropped = removedTokens > 0 ? `, and dropped ${plural(removedTokens, "token")} FCM no longer accepts. Open the app to register again.` : "";
      return { ok: sent > 0, line: `Sent ${what} to ${plural(sent, "device")} of user ${userId.slice(0, 8)}…${dropped}` };
    }
    if (status?.state === "failed") return { ok: false, line: `Failed: ${status.error ?? "unknown"}. See docker compose logs worker.` };
    if (Date.now() >= deadline) {
      // A failure being retried takes about a minute to turn final, so its code is already the answer.
      if (status?.error) return { ok: false, line: `FCM keeps answering ${status.error}; the worker is retrying. Job ${id}.` };
      return { ok: false, line: `Still ${status?.state ?? "queued"} after ${Math.round(timeoutMs / 1000)} s. Is the worker running? Job ${id}.` };
    }
    await new Promise((resolve) => setTimeout(resolve, pollMs));
  }
}
