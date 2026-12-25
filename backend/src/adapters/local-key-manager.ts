import { createHash } from "node:crypto";
import { gcmOpen, gcmSeal } from "../core/cv.js";
import type { KeyManager } from "../core/ports.js";

const NONCE_BYTES = 12;

/**
 * Development and tests only: the wrapping key comes from the environment, which is where a key should not live.
 * Production gets a cloud key service behind the same port.
 */
export function createLocalKeyManager(secret: string): KeyManager {
  const wrappingKey = createHash("sha256").update(secret).digest();
  return {
    async wrap(key, userId) {
      const { nonce, ciphertext } = gcmSeal(wrappingKey, userId, key);
      return Buffer.concat([nonce, ciphertext]);
    },
    async unwrap(wrapped, userId) {
      return gcmOpen(wrappingKey, userId, wrapped.subarray(0, NONCE_BYTES), wrapped.subarray(NONCE_BYTES));
    }
  };
}

const noKeyService = async (): Promise<never> => {
  throw new Error("No key service is configured, so a CV can be neither stored nor read.");
};

/** Production, until its key service is chosen: every CV read and write fails, and nothing is stored unprotected. */
export const missingKeyManager: KeyManager = { wrap: noKeyService, unwrap: noKeyService };
