import { z } from "zod";
import type { UserId } from "./identity.js";
import { matchUser, type FeedDeps } from "./feed.js";
import type { DeviceRepository, MatchStore, PushSender } from "./ports.js";

/** What the server tells a device. The FCM adapter writes it as the contract's push message. */
export const PushMessagePayload = z.discriminatedUnion("type", [
  z.strictObject({ type: z.literal("feed_ready") }),
  z.strictObject({ type: z.literal("new_matches"), count: z.number().int().positive() })
]);

export type PushMessage = z.infer<typeof PushMessagePayload>;

/**
 * Sends to every device of the user. A token FCM no longer accepts is forgotten. A passing failure on one token does
 * not stop the others; it is thrown at the end, so the queue retries (and devices already reached get it twice, which
 * a sync or a replacing alert makes harmless). Returns how many it sent and how many dead tokens it dropped.
 * shortcut: a dead token dropped on an attempt that then fails is not counted by the retry; fine for the dev report.
 */
export async function sendPush(
  deps: { readonly devices: DeviceRepository; readonly sender: PushSender },
  userId: UserId,
  message: PushMessage
): Promise<{ sent: number; removedTokens: number }> {
  let failure: unknown;
  const result = { sent: 0, removedTokens: 0 };
  for (const token of await deps.devices.tokens(userId)) {
    try {
      if ((await deps.sender.send(token, message)) === "invalid-token") {
        await deps.devices.removeToken(token);
        result.removedTokens += 1;
      } else result.sent += 1;
    } catch (error) {
      failure ??= error;
    }
  }
  if (failure !== undefined) throw failure;
  return result;
}

/**
 * Matches the user, then tells their devices about the version now saved, once it is matched: also on a retry after
 * the telling failed, and for a later save whose own job the queue dropped (saves share a key per minute). `tell`
 * must drop a repeat for the same version (an idempotency key).
 */
export async function matchUserAndTell(deps: FeedDeps, userId: UserId, tell: (version: string) => Promise<unknown>): Promise<void> {
  await matchUser(deps, userId);
  const saved = await deps.store.preferences(userId);
  if (saved?.matched) await tell(saved.version);
}

/**
 * Queues every due alert, then records them: a run that fails part-way is retried whole, and `queueAlert` must drop
 * a repeat (an idempotency key). Returns how many were queued.
 */
export async function notifyNewMatches(store: Pick<MatchStore, "newMatchAlerts" | "markAlerted">, queueAlert: (userId: UserId, count: number) => Promise<unknown>): Promise<number> {
  const { at, alerts } = await store.newMatchAlerts();
  for (const { userId, count } of alerts) await queueAlert(userId, count);
  await store.markAlerted(alerts.map(({ userId }) => userId), at);
  return alerts.length;
}
