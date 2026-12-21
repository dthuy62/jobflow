import { generateKeyPairSync } from "node:crypto";
import { decodeJwt } from "jose";
import { describe, expect, it } from "vitest";
import { mkdtempSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import path from "node:path";
import { createFcmPushSender, readServiceAccount, type ServiceAccount } from "../src/adapters/fcm-push-sender.js";
import { createLogPushSender } from "../src/adapters/log-push-sender.js";
import type { UserId } from "../src/core/identity.js";
import type { DeviceRepository, PushSender } from "../src/core/ports.js";
import { sendPush, type PushMessage } from "../src/core/push.js";

const USER = "00000000-0000-4000-8000-000000000001" as UserId;

function fakeDevices(tokens: string[]): DeviceRepository & { removed: string[] } {
  const removed: string[] = [];
  return {
    removed,
    remove: async () => undefined,
    upsert: async () => undefined,
    tokens: async () => tokens.filter((token) => !removed.includes(token)),
    removeToken: async (token) => {
      removed.push(token);
    }
  };
}

describe("sendPush", () => {
  const ready: PushMessage = { type: "feed_ready" };

  it("calls nothing for a user with no device", async () => {
    const sent: string[] = [];
    await sendPush({ devices: fakeDevices([]), sender: { send: async (token) => (sent.push(token), "sent") } }, USER, ready);
    expect(sent).toEqual([]);
  });

  it("removes a token FCM no longer accepts and still sends to the others", async () => {
    const devices = fakeDevices(["dead", "alive"]);
    const sent: string[] = [];
    const sender: PushSender = { send: async (token) => (token === "dead" ? "invalid-token" : (sent.push(token), "sent")) };
    await expect(sendPush({ devices, sender }, USER, ready)).resolves.toEqual({ sent: 1, removedTokens: 1 });
    expect(devices.removed).toEqual(["dead"]);
    expect(sent).toEqual(["alive"]);
  });

  it("tries every token before failing, so the queue retries a passing FCM error", async () => {
    const sent: string[] = [];
    const sender: PushSender = {
      send: async (token) => {
        if (token === "busy") throw new Error("FCM answered 503");
        sent.push(token);
        return "sent";
      }
    };
    await expect(sendPush({ devices: fakeDevices(["busy", "fine"]), sender }, USER, ready)).rejects.toThrow("FCM answered 503");
    expect(sent).toEqual(["fine"]);
  });
});

describe("FCM HTTP v1 sender", () => {
  const { privateKey } = generateKeyPairSync("rsa", { modulusLength: 2048 });
  const account: ServiceAccount = {
    project_id: "jobflow-dev",
    client_email: "push@jobflow-dev.iam.gserviceaccount.com",
    private_key: privateKey.export({ type: "pkcs8", format: "pem" }).toString(),
    token_uri: "https://oauth2.example.test/token"
  };

  function stubFetch(answer: (url: string) => Response) {
    const calls: { url: string; init: RequestInit }[] = [];
    const fetchImpl = (async (url: string | URL, init?: RequestInit) => {
      calls.push({ url: String(url), init: init ?? {} });
      if (String(url) === account.token_uri) return Response.json({ access_token: "access-1", expires_in: 3600 });
      return answer(String(url));
    }) as typeof fetch;
    return { calls, fetchImpl };
  }

  it("sends data-only messages, new matches at high priority and feed_ready at normal", async () => {
    const { calls, fetchImpl } = stubFetch(() => Response.json({ name: "projects/jobflow-dev/messages/1" }));
    const sender = createFcmPushSender({ serviceAccount: account, fetchImpl });
    expect(await sender.send("device-token", { type: "new_matches", count: 7 })).toBe("sent");
    expect(await sender.send("device-token", { type: "feed_ready" })).toBe("sent");

    const sends = calls.filter(({ url }) => url !== account.token_uri);
    expect(sends.map(({ url }) => url)).toEqual(Array(2).fill("https://fcm.googleapis.com/v1/projects/jobflow-dev/messages:send"));
    expect(JSON.parse(String(sends[0]?.init.body))).toEqual({
      message: { token: "device-token", data: { type: "new_matches", count: "7" }, android: { priority: "HIGH" } }
    });
    expect(JSON.parse(String(sends[1]?.init.body))).toEqual({
      message: { token: "device-token", data: { type: "feed_ready" }, android: { priority: "NORMAL" } }
    });
    expect(new Headers(sends[0]?.init.headers).get("authorization")).toBe("Bearer access-1");
  });

  it("gets one access token with the messaging scope and reuses it", async () => {
    const { calls, fetchImpl } = stubFetch(() => Response.json({}));
    const sender = createFcmPushSender({ serviceAccount: account, fetchImpl });
    await sender.send("a", { type: "feed_ready" });
    await sender.send("b", { type: "feed_ready" });
    const grants = calls.filter(({ url }) => url === account.token_uri);
    expect(grants).toHaveLength(1);
    const form = new URLSearchParams(String(grants[0]?.init.body));
    expect(form.get("grant_type")).toBe("urn:ietf:params:oauth:grant-type:jwt-bearer");
    const claims = decodeJwt(form.get("assertion") as string);
    expect(claims).toMatchObject({ iss: account.client_email, aud: account.token_uri, scope: "https://www.googleapis.com/auth/firebase.messaging" });
  });

  it.each([
    ["404 UNREGISTERED", 404, { error: { status: "NOT_FOUND", details: [{ errorCode: "UNREGISTERED" }] } }],
    ["400 INVALID_ARGUMENT", 400, { error: { status: "INVALID_ARGUMENT", details: [{ errorCode: "INVALID_ARGUMENT" }] } }]
  ])("reports a dead token on %s, the only codes Firebase says to delete on", async (_name, status, body) => {
    const { fetchImpl } = stubFetch(() => Response.json(body, { status }));
    expect(await createFcmPushSender({ serviceAccount: account, fetchImpl }).send("secret-token", { type: "feed_ready" })).toBe("invalid-token");
  });

  // A wrong project or a broken endpoint fails every send: treating it as a dead token would wipe every device.
  it.each([
    ["403 SENDER_ID_MISMATCH", 403, { error: { status: "PERMISSION_DENIED", details: [{ errorCode: "SENDER_ID_MISMATCH" }] } }, "403 PERMISSION_DENIED SENDER_ID_MISMATCH"],
    ["404 without UNREGISTERED", 404, { error: { status: "NOT_FOUND" } }, "404 NOT_FOUND"],
    ["404 that is not JSON", 404, "<html>", "404"],
    ["403 PERMISSION_DENIED", 403, { error: { status: "PERMISSION_DENIED" } }, "403 PERMISSION_DENIED"],
    ["429", 429, "busy", "429"],
    ["503", 503, { error: { status: "UNAVAILABLE" } }, "503 UNAVAILABLE"]
  ])("throws on %s, with FCM's codes and never the token, and keeps the token", async (_name, status, body, code) => {
    const { fetchImpl } = stubFetch(() => (typeof body === "string" ? new Response(body, { status }) : Response.json(body, { status })));
    const sending = createFcmPushSender({ serviceAccount: account, fetchImpl }).send("secret-token", { type: "feed_ready" });
    await expect(sending).rejects.toMatchObject({ message: `FCM answered ${status}`, code });
    await sending.catch((error: Error) => expect(JSON.stringify({ ...error, message: error.message })).not.toContain("secret-token"));
  });
});

describe("log-only sender", () => {
  it("logs the type and a fingerprint, never the token", async () => {
    const lines: Record<string, unknown>[] = [];
    const sender = createLogPushSender({ info: (details) => lines.push(details) });
    expect(await sender.send("secret-token", { type: "new_matches", count: 3 })).toBe("sent");
    expect(lines).toEqual([{ push: "new_matches", token: expect.stringMatching(/^[0-9a-f]{8}$/) }]);
    expect(JSON.stringify(lines)).not.toContain("secret-token");
  });
});

describe("readServiceAccount", () => {
  const write = (content: string) => {
    const file = path.join(mkdtempSync(path.join(tmpdir(), "fcm-")), "account.json");
    writeFileSync(file, content);
    return file;
  };

  it("never quotes the file in its error, which could hold the private key", () => {
    const broken = write('{"private_key": "-----BEGIN PRIVATE KEY-----SECRETPART');
    expect(() => readServiceAccount(broken)).toThrow("FCM_SERVICE_ACCOUNT_FILE cannot be read as JSON");
    try {
      readServiceAccount(broken);
    } catch (error) {
      expect(String(error)).not.toContain("SECRETPART");
    }
    expect(() => readServiceAccount(write('{"type": "service_account"}'))).toThrow("is not a service account");
  });
});
