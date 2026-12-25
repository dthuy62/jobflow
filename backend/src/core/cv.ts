import { createCipheriv, createDecipheriv, randomBytes } from "node:crypto";
import type { UserId } from "./identity.js";
import type { KeyManager, SealedCv } from "./ports.js";

const KEY_BYTES = 32;
const NONCE_BYTES = 12;
const TAG_BYTES = 16;

/** No text came out: a scan, a damaged file, or one the extractor gave up on. */
export class CvUnreadableError extends Error {
  constructor() {
    super("No text could be read from the file.");
    this.name = "CvUnreadableError";
  }
}

/** The extractor is busy or cannot be reached. Trying again later can work. `code` says which, for the log. */
export class ExtractorUnavailableError extends Error {
  constructor(readonly code: string) {
    super(`The extractor is unavailable: ${code}`);
    this.name = "ExtractorUnavailableError";
  }
}

/** AES-256-GCM with a fresh nonce. `boundTo` is checked on opening and not stored. The result ends with the tag. */
export function gcmSeal(key: Buffer, boundTo: string, plaintext: Buffer): { readonly nonce: Buffer; readonly ciphertext: Buffer } {
  const nonce = randomBytes(NONCE_BYTES);
  const cipher = createCipheriv("aes-256-gcm", key, nonce).setAAD(Buffer.from(boundTo));
  return { nonce, ciphertext: Buffer.concat([cipher.update(plaintext), cipher.final(), cipher.getAuthTag()]) };
}

/** Throws when a byte of the key, nonce, ciphertext or `boundTo` differs from what was sealed. */
export function gcmOpen(key: Buffer, boundTo: string, nonce: Buffer, ciphertext: Buffer): Buffer {
  const tagAt = ciphertext.length - TAG_BYTES;
  // The tag length is fixed, so a shortened tag is refused, not accepted as a weaker check.
  const decipher = createDecipheriv("aes-256-gcm", key, nonce, { authTagLength: TAG_BYTES })
    .setAAD(Buffer.from(boundTo))
    .setAuthTag(ciphertext.subarray(Math.max(tagAt, 0)));
  return Buffer.concat([decipher.update(ciphertext.subarray(0, Math.max(tagAt, 0))), decipher.final()]);
}

/**
 * Encrypts a CV for one user under a data key made for this write alone. A key used once has no nonce to repeat and
 * no usage limit to track. The user id is bound into both layers, so a row copied to another user does not open.
 */
export async function sealCv(keys: KeyManager, userId: UserId, markdown: string): Promise<SealedCv> {
  const key = randomBytes(KEY_BYTES);
  const { nonce, ciphertext } = gcmSeal(key, userId, Buffer.from(markdown, "utf8"));
  return { wrappedKey: await keys.wrap(key, userId), nonce, ciphertext };
}

export async function openCv(keys: KeyManager, userId: UserId, sealed: SealedCv): Promise<string> {
  const key = await keys.unwrap(sealed.wrappedKey, userId);
  return gcmOpen(key, userId, sealed.nonce, sealed.ciphertext).toString("utf8");
}

/**
 * What an extractor returned, made safe to show and store: no control characters but newline and tab, no trailing
 * spaces, at most one blank line in a row. The extractor reads hostile files, so its output is not trusted either.
 */
export function cleanCvText(text: string): string {
  return text
    .replace(/\r\n?/g, "\n")
    .replace(/[^\P{Cc}\n\t]/gu, "")
    // The lookbehind starts a match only at the head of a run. Without it, a long run that does not end its line is
    // retried from each of its spaces, and a file that makes pdftotext print one would stop the whole API.
    .replace(/(?<![ \t])[ \t]+$/gm, "")
    .replace(/\n{3,}/g, "\n\n")
    .trim();
}
