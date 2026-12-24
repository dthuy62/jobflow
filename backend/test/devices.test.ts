import { DEVICE_MAX_PER_USER, GuestResponseDtoSchema, SsoResponseDtoSchema } from "@jobflow/contract";
import pg from "pg";
import { afterAll, beforeAll, describe, expect, it } from "vitest";
import { createPgTrackerRepository } from "../src/adapters/pg-tracker-repository.js";
import { createPgDeviceRepository } from "../src/adapters/pg-device-repository.js";
import { createPgFeedReader } from "../src/adapters/pg-feed-reader.js";
import { createPgPreferencesRepository } from "../src/adapters/pg-preferences-repository.js";
import { migrateUp } from "../src/db/migrate.js";
import { createPool } from "../src/db/pool.js";
import { createServer } from "../src/server.js";
import { withTestDatabase, type TestDatabase } from "./support/database.js";
import { createRealAuth, createTestServer, testConfig, testCv } from "./support/server.js";

const path = (installationId: string) => `/api/v1/me/devices/${installationId}`;

describe("/api/v1/me/devices without a database", () => {
  it.each(["PUT", "DELETE"] as const)("%s answers 401 without a token", async (method) => {
    const { server } = await createTestServer();
    const response = await server.inject({ method, url: path("install-1"), payload: method === "PUT" ? { fcmToken: "t" } : undefined });
    expect(response.statusCode).toBe(401);
    await server.close();
  });
});

describe("/api/v1/me/devices, with real PostgreSQL and the app role", () => {
  let database: TestDatabase;
  let pool: pg.Pool;
  let server: Awaited<ReturnType<typeof createServer>>;
  const devices = () => createPgDeviceRepository(pool);

  beforeAll(async () => {
    database = await withTestDatabase();
    await migrateUp(database.ownerUrl);
    pool = createPool(database.appUrl, () => undefined);
    server = await createServer({
      config: testConfig,
      pool,
      auth: createRealAuth(pool),
      preferences: createPgPreferencesRepository(pool),
      feed: createPgFeedReader(pool),
      devices: devices(),
      tracker: createPgTrackerRepository(pool), cv: testCv(pool),
      matchSoon: async () => undefined
    });
  });
  afterAll(async () => {
    await server.close();
    await pool.end();
    await database.drop();
  });

  let guests = 0;
  const newGuest = async () =>
    GuestResponseDtoSchema.parse((await server.inject({ method: "POST", url: "/api/v1/auth/guest", remoteAddress: `10.0.1.${++guests}` })).json());
  const signIn = async (subject: string) =>
    SsoResponseDtoSchema.parse((await server.inject({ method: "POST", url: "/api/v1/auth/sso", payload: { idToken: `id-${subject}` } })).json());
  const userIdOf = (session: { account: { userId: string } }) => session.account.userId as never;
  const put = (accessToken: string, installationId: string, payload: unknown) =>
    server.inject({ method: "PUT", url: path(installationId), headers: { authorization: `Bearer ${accessToken}` }, payload: payload as object });
  const del = (accessToken: string, installationId: string) =>
    server.inject({ method: "DELETE", url: path(installationId), headers: { authorization: `Bearer ${accessToken}` } });

  it("PUT registers the token, and the same installation again replaces it", async () => {
    const guest = await newGuest();
    expect((await put(guest.tokens.accessToken, "install-a", { fcmToken: "token-1" })).statusCode).toBe(204);
    expect(await devices().tokens(userIdOf(guest))).toEqual(["token-1"]);
    expect((await put(guest.tokens.accessToken, "install-a", { fcmToken: "token-2" })).statusCode).toBe(204);
    expect(await devices().tokens(userIdOf(guest))).toEqual(["token-2"]);
  });

  it(`keeps at most ${DEVICE_MAX_PER_USER} devices, dropping the oldest`, async () => {
    const guest = await newGuest();
    for (let i = 0; i <= DEVICE_MAX_PER_USER; i++) {
      expect((await put(guest.tokens.accessToken, `install-${i}`, { fcmToken: `cap-token-${i}` })).statusCode).toBe(204);
    }
    const tokens = await devices().tokens(userIdOf(guest));
    expect(tokens).toHaveLength(DEVICE_MAX_PER_USER);
    expect(tokens).not.toContain("cap-token-0");
    expect(tokens).toContain(`cap-token-${DEVICE_MAX_PER_USER}`);
  });

  it("a token registered for another user leaves the first user's row, so a phone that changes user is pushed for the new one only", async () => {
    const guest = await newGuest();
    const member = await signIn("devices-member");
    await put(guest.tokens.accessToken, "phone", { fcmToken: "shared-token" });
    await put(member.tokens.accessToken, "phone", { fcmToken: "shared-token" });
    expect(await devices().tokens(userIdOf(guest))).toEqual([]);
    expect(await devices().tokens(userIdOf(member))).toEqual(["shared-token"]);
  });

  it("DELETE removes only the caller's row, and answers 204 when there is none", async () => {
    const first = await newGuest();
    const second = await newGuest();
    await put(first.tokens.accessToken, "same-id", { fcmToken: "first-token" });
    await put(second.tokens.accessToken, "same-id", { fcmToken: "second-token" });
    expect((await del(first.tokens.accessToken, "same-id")).statusCode).toBe(204);
    expect(await devices().tokens(userIdOf(first))).toEqual([]);
    expect(await devices().tokens(userIdOf(second))).toEqual(["second-token"]);
    expect((await del(first.tokens.accessToken, "same-id")).statusCode).toBe(204);
  });

  it.each([
    ["no token", {}],
    ["a token with spaces", { fcmToken: "a b" }],
    ["an extra field", { fcmToken: "t", userId: "someone" }]
  ])("PUT refuses %s with 400", async (_name, payload) => {
    const guest = await newGuest();
    const response = await put(guest.tokens.accessToken, "install-x", payload);
    expect(response.statusCode).toBe(400);
    expect(response.json().error.code).toBe("VALIDATION_ERROR");
  });

  it("refuses an installation id that is not an opaque id", async () => {
    const guest = await newGuest();
    expect((await put(guest.tokens.accessToken, "-bad", { fcmToken: "t" })).statusCode).toBe(400);
  });
});
