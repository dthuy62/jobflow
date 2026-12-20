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
/** FCM's error codes for a token that will never work again: uninstalled, expired, or of another Firebase project. */
const DEAD_TOKEN_CODES = new Set(["UNREGISTERED", "SENDER_ID_MISMATCH"]);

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
      const codes = error.success ? (error.data.error.details ?? []).map(({ errorCode }) => errorCode) : [];
      // Our payload is validated, so INVALID_ARGUMENT can only be about the token.
      if (response.status === 404 || codes.some((code) => code && DEAD_TOKEN_CODES.has(code)) || (response.status === 400 && error.success && error.data.error.status === "INVALID_ARGUMENT")) {
        return "invalid-token";
      }
      throw new Error(`FCM answered ${response.status}`);
    }
  };
}
