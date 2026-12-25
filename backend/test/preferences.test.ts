import { GuestResponseDtoSchema, PreferencesDtoSchema, SsoResponseDtoSchema, type PreferencesDto } from "@jobflow/contract";
import { readFileSync } from "node:fs";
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
import { asUser, createRealAuth, createTestServer, testConfig, testCv } from "./support/server.js";

const example = (name: string): PreferencesDto =>
  PreferencesDtoSchema.parse(JSON.parse(readFileSync(new URL(`../../contracts/examples/${name}.json`, import.meta.url), "utf8")));
const EMPTY = example("preferences.empty");
const SAVED = example("preferences.valid");
const URL_PATH = "/api/v1/me/preferences";

describe("/api/v1/me/preferences without a database", () => {
  it.each(["GET", "PUT"] as const)("%s answers 401 without a token", async (method) => {
    const { server } = await createTestServer();
    const response = await server.inject({ method, url: URL_PATH, payload: method === "PUT" ? SAVED : undefined });
    expect(response.statusCode).toBe(401);
    expect(response.json().error.code).toBe("UNAUTHORIZED");
    await server.close();
  });

  it("answers 503 when storage fails, and logs it", async () => {
    const failing = async () => {
      throw new Error("connection refused");
    };
    const { server, logs } = await createTestServer({ preferences: { find: failing, replace: failing } });
    for (const method of ["GET", "PUT"] as const) {
      const response = await server.inject({ method, url: URL_PATH, headers: asUser(), payload: method === "PUT" ? SAVED : undefined });
      expect(response.statusCode).toBe(503);
      expect(response.json().error.code).toBe("UNAVAILABLE");
    }
    expect(logs()).toContain("preferences storage failed");
    await server.close();
  });

  it("queues a match for the version just saved", async () => {
    const queued: [string, string][] = [];
    const { server } = await createTestServer({
      preferences: { find: async () => undefined, replace: async () => "2026-12-20 06:00:00.123456+00" },
      matchSoon: async (userId, version) => {
        queued.push([userId, version]);
      }
    });
    const response = await server.inject({ method: "PUT", url: URL_PATH, headers: asUser(), payload: SAVED });
    expect(response.statusCode).toBe(200);
    expect(queued).toEqual([["user-1", "2026-12-20 06:00:00.123456+00"]]);
    await server.close();
  });

  it("still saves when the match cannot be queued, and logs it: the minute sweep matches later", async () => {
    const { server, logs } = await createTestServer({
      preferences: { find: async () => undefined, replace: async () => "v1" },
      matchSoon: async () => {
        throw new Error("queue down");
      }
    });
    const response = await server.inject({ method: "PUT", url: URL_PATH, headers: asUser(), payload: SAVED });
    expect(response.statusCode).toBe(200);
    expect(logs()).toContain("match enqueue failed");
    await server.close();
  });
});

describe("/api/v1/me/preferences, with real PostgreSQL and the app role", () => {
  let database: TestDatabase;
  let pool: pg.Pool;
  let server: Awaited<ReturnType<typeof createServer>>;

  beforeAll(async () => {
    database = await withTestDatabase();
    await migrateUp(database.ownerUrl);
    pool = createPool(database.appUrl, () => undefined);
    server = await createServer({ config: testConfig, pool, auth: createRealAuth(pool), preferences: createPgPreferencesRepository(pool), feed: createPgFeedReader(pool), devices: createPgDeviceRepository(pool), tracker: createPgTrackerRepository(pool), cv: testCv(pool), matchSoon: async () => undefined });
  });
  afterAll(async () => {
    await server.close();
    await pool.end();
    await database.drop();
  });

  const bearer = (accessToken: string) => ({ authorization: `Bearer ${accessToken}` });
  let guests = 0;
  // Each guest from its own address, under the per-IP guest limit.
  const newGuest = async () =>
    GuestResponseDtoSchema.parse((await server.inject({ method: "POST", url: "/api/v1/auth/guest", remoteAddress: `10.0.0.${++guests}` })).json());
  const signIn = async (subject: string, guestRefreshToken?: string) =>
    SsoResponseDtoSchema.parse(
      (await server.inject({ method: "POST", url: "/api/v1/auth/sso", payload: { idToken: `id-${subject}`, ...(guestRefreshToken ? { guestRefreshToken } : {}) } })).json()
    );
  const get = (accessToken: string) => server.inject({ url: URL_PATH, headers: bearer(accessToken) });
  const put = (accessToken: string, payload: unknown) => server.inject({ method: "PUT", url: URL_PATH, headers: bearer(accessToken), payload: payload as object });

  it("a new guest gets the empty preferences, not 404", async () => {
    const { tokens } = await newGuest();
    const response = await get(tokens.accessToken);
    expect(response.statusCode).toBe(200);
    expect(response.json()).toEqual(EMPTY);
  });

  it("PUT stores what GET then returns, for a guest and a member", async () => {
    for (const { tokens } of [await newGuest(), await signIn("prefs-member")]) {
      const saved = await put(tokens.accessToken, SAVED);
      expect(saved.statusCode).toBe(200);
      expect(saved.json()).toEqual(SAVED);
      expect((await get(tokens.accessToken)).json()).toEqual(SAVED);
    }
  });

  it("PUT replaces the whole document, and null clears", async () => {
    const { tokens } = await newGuest();
    await put(tokens.accessToken, SAVED);
    const next = { ...EMPTY, roles: ["Barista"] };
    expect((await put(tokens.accessToken, next)).statusCode).toBe(200);
    expect((await get(tokens.accessToken)).json()).toEqual(next);
  });

  it.each([
    ["a missing field", (({ aim: _aim, ...rest }) => rest)(SAVED), "aim"],
    ["an unknown field", { ...SAVED, userId: "someone-else" }, undefined],
    ["a lowercase country", { ...SAVED, countries: ["vn"] }, "countries.0"],
    ["a negative salary", { ...SAVED, minimumSalary: { amount: -1, currency: "VND", period: "month" } }, "minimumSalary.amount"],
    ["an unknown remote policy", { ...SAVED, remotePolicies: ["anywhere"] }, "remotePolicies.0"]
  ])("PUT refuses %s with 400 and stores nothing", async (_name, payload, field) => {
    const { tokens } = await newGuest();
    const response = await put(tokens.accessToken, payload);
    expect(response.statusCode).toBe(400);
    expect(response.json().error.code).toBe("VALIDATION_ERROR");
    if (field) expect(response.json().error.details.fields).toContain(field);
    expect((await get(tokens.accessToken)).json()).toEqual(EMPTY);
  });

  it("one user never sees or changes another's preferences", async () => {
    const owner = await newGuest();
    const other = await newGuest();
    await put(owner.tokens.accessToken, SAVED);
    expect((await get(other.tokens.accessToken)).json()).toEqual(EMPTY);
    await put(other.tokens.accessToken, { ...EMPTY, roles: ["Other"] });
    expect((await get(owner.tokens.accessToken)).json()).toEqual(SAVED);
  });

  describe("on sign-in with a guest's refresh token", () => {
    it("moves the guest's preferences to a member who has none", async () => {
      const guest = await newGuest();
      await put(guest.tokens.accessToken, SAVED);
      const member = await signIn("prefs-new-member", guest.tokens.refreshToken);
      expect(member.guestMerged).toBe(true);
      expect((await get(member.tokens.accessToken)).json()).toEqual(SAVED);
      const left = await pool.query("select count(*)::int as n from preferences where user_id = $1", [guest.account.userId]);
      expect(left.rows[0].n).toBe(0);
    });

    it("keeps the member's, and the guest's only fill the member's empty fields", async () => {
      const mine = { ...EMPTY, roles: ["Head chef"], minimumSalary: { amount: 5000, currency: "EUR", period: "month" as const } };
      const first = await signIn("prefs-returning");
      await put(first.tokens.accessToken, mine);
      const guest = await newGuest();
      await put(guest.tokens.accessToken, SAVED);

      const member = await signIn("prefs-returning", guest.tokens.refreshToken);
      expect(member.guestMerged).toBe(true);
      expect((await get(member.tokens.accessToken)).json()).toEqual({ ...SAVED, roles: mine.roles, minimumSalary: mine.minimumSalary });
    });

    it("leaves a member's preferences alone when the guest saved none", async () => {
      const first = await signIn("prefs-guest-had-none");
      await put(first.tokens.accessToken, SAVED);
      const guest = await newGuest();
      const member = await signIn("prefs-guest-had-none", guest.tokens.refreshToken);
      expect(member.guestMerged).toBe(true);
      expect((await get(member.tokens.accessToken)).json()).toEqual(SAVED);
    });
  });
});
