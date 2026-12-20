import { createHash } from "node:crypto";
import type { PushSender } from "../core/ports.js";

/** Development without a Firebase credential: says what would be sent, to which token by fingerprint only. */
export function createLogPushSender(logger: { info(details: Record<string, unknown>, message?: string): void }): PushSender {
  return {
    async send(token, message) {
      logger.info({ push: message.type, token: createHash("sha256").update(token).digest("hex").slice(0, 8) }, "push not sent: no FCM credential");
      return "sent";
    }
  };
}
