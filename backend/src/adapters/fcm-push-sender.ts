import { PushMessageSchema } from "@jobflow/contract";
import { importPKCS8, SignJWT } from "jose";
import { readFileSync } from "node:fs";
import { z } from "zod";
import type { PushSender } from "../core/ports.js";
import type { PushMessage } from "../core/push.js";

const SCOPE = "https://www.googleapis.com/auth/firebase.messaging";
const TIMEOUT_MS = 10_000;
/** A token is renewed this long before Google says it expires. */
const RENEW_EARLY_MS = 60_000;
/**
 * The answers Firebase says mean a dead token (manage-tokens guide): UNREGISTERED, and INVALID_ARGUMENT for a payload
 * that is valid, as ours is. Everything else, SENDER_ID_MISMATCH (a service account of another project) and a 404
 * without UNREGISTERED included, fails every send alike: deleting on it would wipe every device.
 */
const DEAD_TOKEN_CODES = new Set(["UNREGISTERED", "INVALID_ARGUMENT"]);
/** FCM's codes are upper-case words; anything else is not logged. */
const FCM_CODE = /^[A-Z_]{1,40}$/;

export const ServiceAccountSchema = z.object({
  project_id: z.string().regex(/^[a-z0-9-]{1,64}$/),
  client_email: z.email(),
  private_key: z.string().min(1),
  token_uri: z.url()
});

export type ServiceAccount = z.infer<typeof ServiceAccountSchema>;

/** Reads the service account JSON. The error names the setting, never the file's content. */
export function readServiceAccount(file: string): ServiceAccount {
  let json: unknown;
  try {
    json = JSON.parse(readFileSync(file, "utf8"));
  } catch {
    // JSON.parse quotes the text near an error, which here could be the private key.
    throw new Error("Invalid configuration: FCM_SERVICE_ACCOUNT_FILE cannot be read as JSON");
  }
  const parsed = ServiceAccountSchema.safeParse(json);
  if (!parsed.success) throw new Error("Invalid configuration: FCM_SERVICE_ACCOUNT_FILE is not a service account");
  return parsed.data;
}

const TokenResponseSchema = z.object({ access_token: z.string().min(1), expires_in: z.number().positive() });
const ErrorResponseSchema = z.object({
  error: z.object({ status: z.string().optional(), details: z.array(z.object({ errorCode: z.string().optional() }).loose()).optional() }).loose()
});

/** The contract's message: data only, every value text. */
function data(message: PushMessage): Record<string, string> {
  return PushMessageSchema.parse(message.type === "new_matches" ? { type: message.type, count: String(message.count) } : message);
}

/**
 * FCM HTTP v1. The access token comes from the service account by the OAuth JWT bearer grant, signed here with jose
 * rather than through another Google library, and is reused until shortly before it expires.
 */
export function createFcmPushSender({
  serviceAccount,
  fetchImpl = fetch,
  now = Date.now
}: {
  readonly serviceAccount: ServiceAccount;
  readonly fetchImpl?: typeof fetch;
  readonly now?: () => number;
}): PushSender {
  const endpoint = `https://fcm.googleapis.com/v1/projects/${serviceAccount.project_id}/messages:send`;
  let cached: { readonly token: string; readonly renewAt: number } | undefined;

  async function accessToken(): Promise<string> {
    if (cached && now() < cached.renewAt) return cached.token;
    const issuedAt = Math.floor(now() / 1000);
    const assertion = await new SignJWT({ scope: SCOPE })
      .setProtectedHeader({ alg: "RS256", typ: "JWT" })
      .setIssuer(serviceAccount.client_email)
      .setAudience(serviceAccount.token_uri)
      .setIssuedAt(issuedAt)
      .setExpirationTime(issuedAt + 3600)
      .sign(await importPKCS8(serviceAccount.private_key, "RS256"));
    const response = await fetchImpl(serviceAccount.token_uri, {
      method: "POST",
      headers: { "content-type": "application/x-www-form-urlencoded" },
      body: new URLSearchParams({ grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer", assertion }),
      signal: AbortSignal.timeout(TIMEOUT_MS)
    });
    if (!response.ok) throw new Error(`FCM token grant answered ${response.status}`);
    const { access_token, expires_in } = TokenResponseSchema.parse(await response.json());
    cached = { token: access_token, renewAt: now() + expires_in * 1000 - RENEW_EARLY_MS };
    return access_token;
  }

  return {
    async send(token, message) {
      const response = await fetchImpl(endpoint, {
        method: "POST",
        headers: { authorization: `Bearer ${await accessToken()}`, "content-type": "application/json" },
        body: JSON.stringify({ message: { token, data: data(message), android: { priority: message.type === "new_matches" ? "HIGH" : "NORMAL" } } }),
        signal: AbortSignal.timeout(TIMEOUT_MS)
      });
      if (response.ok) return "sent";
      if (response.status === 401) cached = undefined;
      const error = ErrorResponseSchema.safeParse(await response.json().catch(() => undefined));
      const status = error.success ? error.data.error.status : undefined;
      const codes = error.success ? (error.data.error.details ?? []).flatMap(({ errorCode }) => (errorCode ? [errorCode] : [])) : [];
      if (codes.some((code) => DEAD_TOKEN_CODES.has(code)) || (response.status === 400 && status === "INVALID_ARGUMENT")) return "invalid-token";
      // `code` is what the job failure log keeps: the HTTP status and FCM's codes, never the token.
      const code = [String(response.status), status, ...codes].filter((part): part is string => !!part && (part === String(response.status) || FCM_CODE.test(part)));
      throw Object.assign(new Error(`FCM answered ${response.status}`), { code: [...new Set(code)].join(" ") });
    }
  };
}
