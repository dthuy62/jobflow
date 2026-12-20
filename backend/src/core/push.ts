import { z } from "zod";
import type { UserId } from "./identity.js";
import type { DeviceRepository, PushSender } from "./ports.js";

/** What the server tells a device. The FCM adapter writes it as the contract's push message. */
export const PushMessagePayload = z.discriminatedUnion("type", [
  z.strictObject({ type: z.literal("feed_ready") }),
  z.strictObject({ type: z.literal("new_matches"), count: z.number().int().positive() })
]);

export type PushMessage = z.infer<typeof PushMessagePayload>;

/**
 * Sends to every device of the user. A token FCM no longer accepts is forgotten. A passing failure on one token does
 * not stop the others; it is thrown at the end, so the queue retries (and devices already reached get it twice, which
 * a sync or a replacing alert makes harmless).
 */
export async function sendPush(deps: { readonly devices: DeviceRepository; readonly sender: PushSender }, userId: UserId, message: PushMessage): Promise<void> {
  let failure: unknown;
  for (const token of await deps.devices.tokens(userId)) {
    try {
      if ((await deps.sender.send(token, message)) === "invalid-token") await deps.devices.removeToken(token);
    } catch (error) {
      failure ??= error;
    }
  }
  if (failure !== undefined) throw failure;
}
