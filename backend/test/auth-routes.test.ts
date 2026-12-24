import { createPgTrackerRepository } from "../src/adapters/pg-tracker-repository.js";
import { createPgDeviceRepository } from "../src/adapters/pg-device-repository.js";
import { createPgFeedReader } from "../src/adapters/pg-feed-reader.js";
import { createPgPreferencesRepository } from "../src/adapters/pg-preferences-repository.js";
import { ErrorResponseDtoSchema, GuestResponseDtoSchema, MeDtoSchema, SessionTokensDtoSchema, SsoResponseDtoSchema } from "@jobflow/contract";
import type { InjectOptions } from "fastify";
import { SignJWT } from "jose";
import pg from "pg";
import { afterAll, beforeAll, describe, expect, it } from "vitest";
import { ACCESS_TOKEN_AUDIENCE, ACCESS_TOKEN_ISSUER } from "../src/adapters/jwt-access-tokens.js";
import { createPgCvStore } from "../src/adapters/pg-cv-store.js";
import { guestMergeSteps, type GuestMergeStep } from "../src/adapters/pg-user-repository.js";
import { createPgUserRepository } from "../src/adapters/pg-user-repository.js";
import { hashRefreshToken } from "../src/core/auth-service.js";
import { sealCv } from "../src/core/cv.js";
import { removeIdleGuests } from "../src/core/guests.js";
import { InvalidTokenError, type UserId } from "../src/core/identity.js";
import { migrateUp } from "../src/db/migrate.js";
import { createPool } from "../src/db/pool.js";
import { createServer } from "../src/server.js";
import { GUEST_LIMIT_PER_MINUTE } from "../src/http/rate-limits.js";
import { withTestDatabase, type TestDatabase } from "./support/database.js";
import { createRealAuth, createTestServer, testConfig, testCv, testKeys } from "./support/server.js";

type Server = Awaited<ReturnType<typeof createServer>>;
type Tokens = { accessToken: string; refreshToken: string; expiresIn: number };

describe("the auth routes, with real PostgreSQL and the app role", () => {
  let database: TestDatabase;
  let pool: pg.Pool;
  let server: Server;

  beforeAll(async () => {
    database = await withTestDatabase();
    await migrateUp(database.ownerUrl);
    pool = createPool(database.appUrl, () => undefined);
    server = await serverWith();
  });
  afterAll(async () => {
    await server.close();
    await pool.end();
    await database.drop();
  });

  const serverWith = (steps: readonly GuestMergeStep[] = guestMergeSteps(testKeys)) =>
    createServer({ config: testConfig, pool, auth: createRealAuth(pool, { steps }), preferences: createPgPreferencesRepository(pool), feed: createPgFeedReader(pool), devices: createPgDeviceRepository(pool), tracker: createPgTrackerRepository(pool), cv: testCv(pool), matchSoon: async () => undefined });

  // Each call from its own address, so the per-address limits never decide a test that is not about them.
  let address = 0;
  const call = (options: InjectOptions, target = server) => {
    address += 1;
    return target.inject({ remoteAddress: `10.${(address >> 16) & 255}.${(address >> 8) & 255}.${address & 255}`, ...options });
  };
  const bearer = (tokens: Pick<Tokens, "accessToken">) => ({ authorization: `Bearer ${tokens.accessToken}` });

  const newGuest = async () => {
    const response = await call({ method: "POST", url: "/api/v1/auth/guest" });
    expect(response.statusCode).toBe(200);
    return GuestResponseDtoSchema.parse(response.json());
  };
  const sso = (body: object, target = server) => call({ method: "POST", url: "/api/v1/auth/sso", payload: body }, target);
  const signIn = async (subject: string, guestRefreshToken?: string) => {
    const response = await sso({ idToken: `id-${subject}`, ...(guestRefreshToken === undefined ? {} : { guestRefreshToken }) });
    expect(response.statusCode, response.body).toBe(200);
    return SsoResponseDtoSchema.parse(response.json());
  };
  const refresh = (refreshToken: string) => call({ method: "POST", url: "/api/v1/auth/refresh", payload: { refreshToken } });
  const refreshed = async (refreshToken: string) => {
    const response = await refresh(refreshToken);
    expect(response.statusCode, response.body).toBe(200);
    return SessionTokensDtoSchema.parse(response.json());
  };
  const me = (tokens: Pick<Tokens, "accessToken">) => call({ url: "/api/v1/me", headers: bearer(tokens) });
  const logout = (tokens: Pick<Tokens, "accessToken">, body: unknown) =>
    call({ method: "POST", url: "/api/v1/auth/logout", headers: bearer(tokens), payload: body as object });

  const codeOf = (response: { json(): unknown }) => ErrorResponseDtoSchema.parse(response.json()).error.code;
  const userRow = async (userId: string) =>
    (await pool.query("select id, auth_subject, deleted_at, merged_into, xmin::text as version from users where id = $1", [userId])).rows[0];
  const sessionOf = async (tokens: Pick<Tokens, "refreshToken">) =>
    (
      await pool.query("select id, revoked_at, revoked_reason from sessions where refresh_token_hash = $1", [hashRefreshToken(tokens.refreshToken)])
    ).rows[0];
  const seedDevice = (userId: string, installationId: string) =>
    pool.query("insert into devices (user_id, installation_id, fcm_token) values ($1, $2, 'synthetic-fcm')", [userId, installationId]);
  const devicesOf = async (userId: string) =>
    (await pool.query("select installation_id from devices where user_id = $1 order by 1", [userId])).rows.map((row) => row.installation_id);

  describe("POST /auth/guest", () => {
    it("creates a guest with a session: a 15-minute access token that works, and a refresh token", async () => {
      const { tokens, account } = await newGuest();
      expect(account.isAnonymous).toBe(true);
      expect(tokens.expiresIn).toBe(900);
      expect(tokens.refreshToken).toMatch(/^[A-Za-z0-9_-]{43}$/);
      expect(MeDtoSchema.parse((await me(tokens)).json())).toEqual(account);
      expect((await userRow(account.userId)).auth_subject).toBeNull();
    });

    it("needs no token, and makes a new guest on each call", async () => {
      const first = await newGuest();
      const second = await newGuest();
      expect(first.account.userId).not.toBe(second.account.userId);
    });

    it("stores only the refresh token's hash", async () => {
      const { tokens } = await newGuest();
      const stored = (await pool.query("select encode(refresh_token_hash, 'hex') as hash from sessions")).rows.map((row) => row.hash as string);
      expect(stored).toContain(hashRefreshToken(tokens.refreshToken).toString("hex"));
      const dump = JSON.stringify((await pool.query("select * from sessions")).rows);
      expect(dump).not.toContain(tokens.refreshToken);
    });

    it(`allows ${GUEST_LIMIT_PER_MINUTE} a minute per address, and other addresses go on`, async () => {
      const fromOne = () => server.inject({ method: "POST", url: "/api/v1/auth/guest", remoteAddress: "192.0.2.10" });
      for (let index = 0; index < GUEST_LIMIT_PER_MINUTE; index += 1) expect((await fromOne()).statusCode).toBe(200);
      const limited = await fromOne();
      expect(limited.statusCode).toBe(429);
      expect(codeOf(limited)).toBe("RATE_LIMITED");
      expect((await server.inject({ method: "POST", url: "/api/v1/auth/guest", remoteAddress: "192.0.2.11" })).statusCode).toBe(200);
      // Only guests count: the same address still refreshes.
      const { tokens } = await newGuest();
      expect((await server.inject({ method: "POST", url: "/api/v1/auth/refresh", remoteAddress: "192.0.2.10", payload: { refreshToken: tokens.refreshToken } })).statusCode).toBe(200);
    });
  });

  describe("POST /auth/refresh", () => {
    it("gives a new access token for the same session and user, and the same refresh token", async () => {
      const { tokens, account } = await newGuest();
      const next = await refreshed(tokens.refreshToken);
      expect(next.refreshToken).toBe(tokens.refreshToken);
      expect(next.expiresIn).toBe(900);
      expect(MeDtoSchema.parse((await me(next)).json()).userId).toBe(account.userId);
    });

    it("works again and again, also in parallel, because nothing is rotated", async () => {
      const { tokens } = await newGuest();
      for (let attempt = 0; attempt < 3; attempt += 1) await refreshed(tokens.refreshToken);
      const responses = await Promise.all([1, 2, 3].map(() => refresh(tokens.refreshToken)));
      expect(responses.map((response) => response.statusCode)).toEqual([200, 200, 200]);
      expect((await sessionOf(tokens)).revoked_at).toBeNull();
    });

    it("gives each session its own token: another session of the user is unaffected", async () => {
      const phone = await signIn("two-phones");
      const tablet = await signIn("two-phones");
      expect(phone.tokens.refreshToken).not.toBe(tablet.tokens.refreshToken);
      await logout(phone.tokens, { installationId: "phone" });
      expect((await refresh(phone.tokens.refreshToken)).statusCode).toBe(401);
      expect(await refreshed(tablet.tokens.refreshToken)).toBeDefined();
    });

    it.each([
      ["unknown", "x".repeat(43)],
      ["empty", ""],
      ["very long", "x".repeat(10_000)]
    ])("an %s token gets 401", async (_name, token) => {
      const response = await refresh(token);
      expect(response.statusCode).toBe(401);
      expect(codeOf(response)).toBe("UNAUTHORIZED");
    });

    it("a token of a logged-out session gets 401", async () => {
      const { tokens } = await signIn("logged-out");
      expect((await logout(tokens, { installationId: "phone" })).statusCode).toBe(204);
      expect((await refresh(tokens.refreshToken)).statusCode).toBe(401);
      expect((await sessionOf(tokens)).revoked_reason).toBe("logout");
    });

    it("a deleted user's token gets 401", async () => {
      const { tokens, account } = await signIn("refresh-deleted");
      await pool.query("update users set deleted_at = now() where id = $1", [account.userId]);
      expect((await refresh(tokens.refreshToken)).statusCode).toBe(401);
    });

    it.each([
      ["no token", {}],
      ["a token that is not a string", { refreshToken: 1 }],
      ["an extra field", { refreshToken: "x", userId: "user_2" }]
    ])("answers 400 to %s", async (_name, body) => {
      const response = await call({ method: "POST", url: "/api/v1/auth/refresh", payload: body });
      expect(response.statusCode).toBe(400);
      expect(codeOf(response)).toBe("VALIDATION_ERROR");
    });
  });

  describe("the auth hook", () => {
    const forge = (claims: { sub: string; sid: string }, secret = testConfig.jwtSigningKeys[0]?.secret ?? "") =>
      new SignJWT({ sid: claims.sid })
        .setProtectedHeader({ alg: "HS256", kid: "test-1" })
        .setIssuer(ACCESS_TOKEN_ISSUER)
        .setAudience(ACCESS_TOKEN_AUDIENCE)
        .setSubject(claims.sub)
        .setIssuedAt()
        .setExpirationTime("15m")
        .sign(new TextEncoder().encode(secret));

    it("refuses a token that pairs one user with another user's session", async () => {
      const victim = await signIn("hook-victim");
      const attacker = await signIn("hook-attacker");
      const token = await forge({ sub: attacker.account.userId, sid: (await sessionOf(victim.tokens)).id });
      expect((await me({ accessToken: token })).statusCode).toBe(401);
      const reverse = await forge({ sub: victim.account.userId, sid: (await sessionOf(attacker.tokens)).id });
      expect((await me({ accessToken: reverse })).statusCode).toBe(401);
    });

    it("refuses a token signed with a key it does not hold", async () => {
      const { tokens, account } = await signIn("hook-key");
      const token = await forge({ sub: account.userId, sid: (await sessionOf(tokens)).id }, "dev-only-some-other-secret-0123456789abcdef");
      expect((await me({ accessToken: token })).statusCode).toBe(401);
    });

    it("gives every user only their own account", async () => {
      const one = await newGuest();
      const two = await signIn("hook-two");
      expect(MeDtoSchema.parse((await me(one.tokens)).json()).userId).toBe(one.account.userId);
      expect(MeDtoSchema.parse((await me(two.tokens)).json()).userId).toBe(two.account.userId);
    });

    it("reads the session and the user in one query", async () => {
      const { tokens } = await newGuest();
      const queries: string[] = [];
      const counting = { query: (async (sql: string, args: unknown[]) => (queries.push(sql), pool.query(sql, args as never[]))) as never, connect: pool.connect.bind(pool) };
      const counted = await createServer({ config: testConfig, pool, auth: createRealAuth(counting), preferences: createPgPreferencesRepository(pool), feed: createPgFeedReader(pool), devices: createPgDeviceRepository(pool), tracker: createPgTrackerRepository(pool), cv: testCv(pool), matchSoon: async () => undefined });
      expect((await call({ url: "/api/v1/me", headers: bearer(tokens) }, counted)).statusCode).toBe(200);
      await counted.close();
      expect(queries).toHaveLength(1);
    });
  });

  describe("POST /auth/sso", () => {
    it("creates the member on the first sign-in and finds it after, each time with its own session", async () => {
      const first = await signIn("member-new");
      expect(first.account.isAnonymous).toBe(false);
      expect(first.guestMerged).toBe(false);
      const second = await signIn("member-new");
      expect(second.account).toEqual(first.account);
      expect((await sessionOf(second.tokens)).id).not.toBe((await sessionOf(first.tokens)).id);
      expect((await me(first.tokens)).statusCode).toBe(200);
      expect((await me(second.tokens)).statusCode).toBe(200);
      expect((await userRow(first.account.userId)).auth_subject).toBe("member-new");
    });

    it("writes nothing to the member's row when it signs in again", async () => {
      const { account } = await signIn("member-quiet");
      const { version } = await userRow(account.userId);
      await signIn("member-quiet");
      expect((await userRow(account.userId)).version).toBe(version);
    });

    it("refuses an anonymous ID token with 403, and creates no one", async () => {
      const response = await sso({ idToken: "id-anon-someone" });
      expect(response.statusCode).toBe(403);
      expect(codeOf(response)).toBe("SIGN_IN_REQUIRED");
      expect((await pool.query("select 1 from users where auth_subject = 'anon-someone'")).rowCount).toBe(0);
    });

    it("refuses an invalid ID token with 401, and leaves the guest as it was", async () => {
      const guest = await newGuest();
      const response = await sso({ idToken: "garbage", guestRefreshToken: guest.tokens.refreshToken });
      expect(response.statusCode).toBe(401);
      expect(codeOf(response)).toBe("UNAUTHORIZED");
      expect((await me(guest.tokens)).statusCode).toBe(200);
      expect((await userRow(guest.account.userId)).deleted_at).toBeNull();
    });

    it("answers 503 AUTH_UNAVAILABLE when the ID token cannot be checked, and the guest stays", async () => {
      const guest = await newGuest();
      const response = await sso({ idToken: "id-outage", guestRefreshToken: guest.tokens.refreshToken });
      expect(response.statusCode).toBe(503);
      expect(codeOf(response)).toBe("AUTH_UNAVAILABLE");
      expect((await me(guest.tokens)).statusCode).toBe(200);
    });

    it("refuses a member that was deleted, and does not revive it", async () => {
      const { account } = await signIn("member-deleted");
      await pool.query("update users set deleted_at = now() where id = $1", [account.userId]);
      expect((await sso({ idToken: "id-member-deleted" })).statusCode).toBe(401);
      expect((await userRow(account.userId)).deleted_at).not.toBeNull();
    });

    it.each([
      ["no idToken", {}],
      ["an idToken that is not a string", { idToken: 1 }],
      ["a guestRefreshToken that is not a string", { idToken: "id-member-bad", guestRefreshToken: 1 }],
      ["a user id in the body", { idToken: "id-member-bad", userId: "user_2" }]
    ])("answers 400 to %s", async (_name, body) => {
      const response = await sso(body);
      expect(response.statusCode).toBe(400);
      expect(codeOf(response)).toBe("VALIDATION_ERROR");
    });

    it("merges a guest: moves its data, closes it, and revokes its session", async () => {
      const guest = await newGuest();
      await seedDevice(guest.account.userId, "guest-phone");
      const result = await signIn("member-merge", guest.tokens.refreshToken);
      expect(result.guestMerged).toBe(true);
      const row = await userRow(guest.account.userId);
      expect(row.deleted_at).not.toBeNull();
      expect(row.merged_into).toBe(result.account.userId);
      expect((await sessionOf(guest.tokens)).revoked_reason).toBe("merged");
      expect((await me(guest.tokens)).statusCode).toBe(401);
      expect((await refresh(guest.tokens.refreshToken)).statusCode).toBe(401);
      expect((await me(result.tokens)).statusCode).toBe(200);
      expect(await devicesOf(guest.account.userId)).toEqual([]);
    });

    describe("tracker marks", () => {
      const at = (minutes: number) => new Date(Date.UTC(2026, 0, 1, 0, minutes));
      let jobIds: string[];
      beforeAll(async () => {
        const owner = new pg.Pool({ connectionString: database.ownerUrl });
        const company = (await owner.query("INSERT INTO companies (source, slug, name) VALUES ('test', 'merge-co', 'Merge Co') RETURNING id")).rows[0].id;
        jobIds = [];
        for (let i = 0; i < 3; i++) {
          const { rows } = await owner.query(
            `INSERT INTO jobs (company_id, external_id, source, title, company, remote_policy, url, description_text)
             VALUES ($1, $2, 'test', $3, 'Merge Co', 'remote', $4, 'text') RETURNING id`,
            [company, `m${i}`, `Merge job ${i}`, `https://jobs.example.com/merge/${i}`]
          );
          jobIds.push(rows[0].id);
        }
        await owner.end();
      });
      const marksOf = async (userId: string) =>
        (await pool.query("select job_id, status, updated_at from tracker_entries where user_id = $1", [userId])).rows.map((r) => [r.job_id, r.status, r.updated_at.getTime()]);
      const mark = (userId: string, jobId: string, status: "applied" | "interview" | "rejected" | "skipped" | null, minutes: number) =>
        createPgTrackerRepository(pool).mark(userId, jobId, status, at(minutes));

      it("a guest's marks move to the member at sign-in", async () => {
        const member = await signIn("member-tracker-move");
        const guest = await newGuest();
        await mark(guest.account.userId, jobIds[0]!, "applied", 1);
        await mark(member.account.userId, jobIds[1]!, "interview", 2);
        expect((await signIn("member-tracker-move", guest.tokens.refreshToken)).guestMerged).toBe(true);
        expect(await marksOf(member.account.userId)).toEqual(
          expect.arrayContaining([[jobIds[0], "applied", at(1).getTime()], [jobIds[1], "interview", at(2).getTime()]])
        );
        expect(await marksOf(member.account.userId)).toHaveLength(2);
      });

      it("for the same job the newer mark wins, a newer guest removal included", async () => {
        const member = await signIn("member-tracker-newer");
        const guest = await newGuest();
        await mark(member.account.userId, jobIds[0]!, "rejected", 1);
        await mark(guest.account.userId, jobIds[0]!, "applied", 2); // newer guest mark wins
        await mark(member.account.userId, jobIds[1]!, "interview", 2);
        await mark(guest.account.userId, jobIds[1]!, null, 3); // newer guest removal wins
        await mark(member.account.userId, jobIds[2]!, "skipped", 5);
        await mark(guest.account.userId, jobIds[2]!, "applied", 4); // newer member mark stays
        await signIn("member-tracker-newer", guest.tokens.refreshToken);
        const byJob = new Map((await marksOf(member.account.userId)).map(([job, status, time]) => [job, [status, time]]));
        expect(byJob.get(jobIds[0])).toEqual(["applied", at(2).getTime()]);
        expect(byJob.get(jobIds[1])).toEqual([null, at(3).getTime()]);
        expect(byJob.get(jobIds[2])).toEqual(["skipped", at(5).getTime()]);
      });

      it("the guest's rows are gone after the merge", async () => {
        const guest = await newGuest();
        await mark(guest.account.userId, jobIds[0]!, "applied", 1);
        await mark(guest.account.userId, jobIds[1]!, null, 2);
        await signIn("member-tracker-gone", guest.tokens.refreshToken);
        expect(await marksOf(guest.account.userId)).toEqual([]);
      });
    });

    it("drops the guest's devices and leaves the member's", async () => {
      const member = await signIn("member-phone");
      await seedDevice(member.account.userId, "member-phone");
      const guest = await newGuest();
      await seedDevice(guest.account.userId, "guest-phone");
      expect((await signIn("member-phone", guest.tokens.refreshToken)).guestMerged).toBe(true);
      expect(await devicesOf(member.account.userId)).toEqual(["member-phone"]);
    });

    it("answers a retry of a merge the same way, with a new session, and changes nothing else", async () => {
      const guest = await newGuest();
      const first = await signIn("member-twice", guest.tokens.refreshToken);
      const before = await userRow(guest.account.userId);
      const retry = await signIn("member-twice", guest.tokens.refreshToken);
      expect(retry.guestMerged).toBe(true);
      expect(retry.account).toEqual(first.account);
      expect(await userRow(guest.account.userId)).toEqual(before);
    });

    it("merges once when retries run in parallel", async () => {
      for (let round = 0; round < 5; round += 1) {
        const guest = await newGuest();
        const responses = await Promise.all([1, 2, 3].map(() => sso({ idToken: `id-member-race-${round}`, guestRefreshToken: guest.tokens.refreshToken })));
        expect(responses.map((response) => SsoResponseDtoSchema.parse(response.json()).guestMerged)).toEqual([true, true, true]);
      }
    });

    it("merges for only one member when different members race for a guest", async () => {
      for (let round = 0; round < 10; round += 1) {
        const guest = await newGuest();
        const responses = await Promise.all(
          ["a", "b", "c"].map((name) => sso({ idToken: `id-member-${name}-${round}`, guestRefreshToken: guest.tokens.refreshToken }))
        );
        expect(responses.map((response) => SsoResponseDtoSchema.parse(response.json()).guestMerged).filter(Boolean)).toHaveLength(1);
      }
    });

    it("does not merge a guest already merged into someone else", async () => {
      const guest = await newGuest();
      expect((await signIn("member-first", guest.tokens.refreshToken)).guestMerged).toBe(true);
      const before = await userRow(guest.account.userId);
      expect((await signIn("member-second", guest.tokens.refreshToken)).guestMerged).toBe(false);
      expect(await userRow(guest.account.userId)).toEqual(before);
    });

    it("never closes a member through its refresh token, its own or another member's", async () => {
      const victim = await signIn("member-victim");
      expect((await signIn("member-thief", victim.tokens.refreshToken)).guestMerged).toBe(false);
      expect((await signIn("member-victim", victim.tokens.refreshToken)).guestMerged).toBe(false);
      expect((await userRow(victim.account.userId)).deleted_at).toBeNull();
      expect((await me(victim.tokens)).statusCode).toBe(200);
    });

    it("merges with a guest token that has been refreshed with, since it does not change", async () => {
      const guest = await newGuest();
      await refreshed(guest.tokens.refreshToken);
      expect((await signIn("member-after-refresh", guest.tokens.refreshToken)).guestMerged).toBe(true);
    });

    it("does not merge a guest whose session was revoked", async () => {
      const guest = await newGuest();
      await pool.query("update sessions set revoked_at = now(), revoked_reason = 'logout' where user_id = $1", [guest.account.userId]);
      expect((await signIn("member-revoked-guest", guest.tokens.refreshToken)).guestMerged).toBe(false);
      expect((await userRow(guest.account.userId)).deleted_at).toBeNull();
    });

    it("does not merge a guest deleted some other way", async () => {
      const guest = await newGuest();
      await pool.query("update users set deleted_at = now() where id = $1", [guest.account.userId]);
      expect((await signIn("member-gone", guest.tokens.refreshToken)).guestMerged).toBe(false);
      expect((await userRow(guest.account.userId)).merged_into).toBeNull();
    });

    it.each([
      ["unknown", "x".repeat(43)],
      ["empty", ""],
      ["with spaces", "not a token"],
      ["over 4096 characters", "x".repeat(4097)]
    ])("still signs in when the guestRefreshToken is %s", async (_name, guestRefreshToken) => {
      expect((await signIn("member-bad-guest", guestRefreshToken)).guestMerged).toBe(false);
    });

    it("does not merge into a member that is already closed", async () => {
      const { account } = await signIn("closed-member");
      const guest = await newGuest();
      await pool.query("update users set deleted_at = now() where id = $1", [account.userId]);
      await expect(createPgUserRepository(pool).mergeGuest(hashRefreshToken(guest.tokens.refreshToken), account.userId as UserId)).resolves.toBe(false);
      expect((await userRow(guest.account.userId)).deleted_at).toBeNull();
    });

    it("waits for anything holding the member, and then merges nothing into a member it closed", async () => {
      const { account } = await signIn("closing-member");
      const guest = await newGuest();
      const holder = await pool.connect();
      await holder.query("begin");
      await holder.query("select 1 from users where id = $1 for update", [account.userId]);
      const merge = createPgUserRepository(pool).mergeGuest(hashRefreshToken(guest.tokens.refreshToken), account.userId as UserId);
      await expect
        .poll(async () => (await pool.query("select 1 from pg_stat_activity where wait_event_type = 'Lock' and query like '%FOR SHARE%'")).rowCount)
        .toBe(1);
      await holder.query("update users set deleted_at = now() where id = $1", [account.userId]);
      await holder.query("commit");
      holder.release();
      await expect(merge).resolves.toBe(false);
      expect((await userRow(guest.account.userId)).deleted_at).toBeNull();
    });

    it("rolls the whole merge back when a table's step fails, and the retry then works", async () => {
      const guest = await newGuest();
      await seedDevice(guest.account.userId, "kept-phone");
      const failing = await serverWith([
        ...guestMergeSteps(testKeys),
        async () => {
          throw new Error("a table's step failed");
        }
      ]);
      const response = await sso({ idToken: "id-member-rollback", guestRefreshToken: guest.tokens.refreshToken }, failing);
      await failing.close();

      expect(response.statusCode).toBe(503);
      expect(codeOf(response)).toBe("UNAVAILABLE");
      expect(await devicesOf(guest.account.userId)).toEqual(["kept-phone"]);
      expect((await userRow(guest.account.userId)).deleted_at).toBeNull();
      expect((await me(guest.tokens)).statusCode).toBe(200);
      expect((await signIn("member-rollback", guest.tokens.refreshToken)).guestMerged).toBe(true);
    });

    it("answers 503 and keeps running when the database connection dies during a merge, and the retry works", async () => {
      const guest = await newGuest();
      const uncaught: unknown[] = [];
      const onUncaught = (error: unknown) => uncaught.push(error);
      process.on("uncaughtException", onUncaught);
      const dropping = await serverWith([(client) => client.query("select pg_terminate_backend(pg_backend_pid())")]);
      const response = await sso({ idToken: "id-member-dropped", guestRefreshToken: guest.tokens.refreshToken }, dropping);
      await dropping.close();
      // The client reports the lost socket just after the query fails.
      await new Promise((resolve) => setTimeout(resolve, 50));
      process.off("uncaughtException", onUncaught);

      expect(uncaught).toEqual([]);
      expect(response.statusCode).toBe(503);
      expect((await userRow(guest.account.userId)).deleted_at).toBeNull();
      expect((await signIn("member-dropped", guest.tokens.refreshToken)).guestMerged).toBe(true);
    });

    it("gives every connection back to the pool, whatever the outcome", async () => {
      const guest = await newGuest();
      await signIn("member-pool", guest.tokens.refreshToken);
      await signIn("member-pool", guest.tokens.refreshToken);
      await refresh(guest.tokens.refreshToken);
      await refresh("x".repeat(43));
      expect(pool.totalCount - pool.idleCount).toBe(0);
    });
  });

  describe("POST /auth/logout", () => {
    it("revokes this session only: its tokens get 401, another session of the user goes on", async () => {
      const phone = await signIn("logout-two");
      const tablet = await signIn("logout-two");
      const response = await logout(phone.tokens, { installationId: "phone" });
      expect(response.statusCode).toBe(204);
      expect(response.body).toBe("");
      expect((await me(phone.tokens)).statusCode).toBe(401);
      expect((await refresh(phone.tokens.refreshToken)).statusCode).toBe(401);
      expect((await me(tablet.tokens)).statusCode).toBe(200);
    });

    it("removes this user's row for this installation, and no other", async () => {
      const { tokens, account } = await signIn("device-owner");
      await seedDevice(account.userId, "phone");
      await seedDevice(account.userId, "tablet");
      await logout(tokens, { installationId: "phone" });
      expect(await devicesOf(account.userId)).toEqual(["tablet"]);
    });

    it("still ends the session with no installation id, and keeps every device row", async () => {
      const { tokens, account } = await signIn("logout-no-id");
      await seedDevice(account.userId, "phone");
      expect((await logout(tokens, {})).statusCode).toBe(204);
      expect((await sessionOf(tokens)).revoked_reason).toBe("logout");
      expect((await me(tokens)).statusCode).toBe(401);
      expect(await devicesOf(account.userId)).toEqual(["phone"]);
    });

    it("cannot remove another user's device, even with the same installation id", async () => {
      const a = await signIn("device-a");
      const b = await signIn("device-b");
      await seedDevice(a.account.userId, "shared-id");
      await seedDevice(b.account.userId, "shared-id");
      expect((await logout(b.tokens, { installationId: "shared-id" })).statusCode).toBe(204);
      expect(await devicesOf(a.account.userId)).toEqual(["shared-id"]);
      expect(await devicesOf(b.account.userId)).toEqual([]);
    });

    it.each([
      ["a path in the id", { installationId: "../x" }],
      ["a null id", { installationId: null }],
      ["an extra field", { installationId: "phone", userId: "user_2" }]
    ])("answers 400 to %s, and keeps the session", async (_name, body) => {
      const { tokens } = await signIn("device-bad");
      const response = await logout(tokens, body);
      expect(response.statusCode).toBe(400);
      expect(codeOf(response)).toBe("VALIDATION_ERROR");
      expect((await me(tokens)).statusCode).toBe(200);
    });

    it("refuses a guest, whose only session it would end for good, and changes nothing", async () => {
      const guest = await newGuest();
      await seedDevice(guest.account.userId, "phone");
      const response = await logout(guest.tokens, { installationId: "phone" });
      expect(response.statusCode).toBe(403);
      expect(codeOf(response)).toBe("SIGN_IN_REQUIRED");
      expect(await devicesOf(guest.account.userId)).toEqual(["phone"]);
      expect((await me(guest.tokens)).statusCode).toBe(200);
      expect(await refreshed(guest.tokens.refreshToken)).toBeDefined();
    });

    it("answers 401 with no token", async () => {
      const response = await call({ method: "POST", url: "/api/v1/auth/logout", payload: { installationId: "phone" } });
      expect(response.statusCode).toBe(401);
    });
  });

  it("never logs a token from a body or a header", async () => {
    const { server: logged, logs } = await createTestServer({ pool, auth: createRealAuth(pool) });
    const guest = GuestResponseDtoSchema.parse((await logged.inject({ method: "POST", url: "/api/v1/auth/guest" })).json());
    await logged.inject({ method: "POST", url: "/api/v1/auth/sso", payload: { idToken: "id-secret-subject", guestRefreshToken: guest.tokens.refreshToken } });
    await logged.inject({ method: "POST", url: "/api/v1/auth/sso", payload: { idToken: "secret-bad-id-token" } });
    await logged.inject({ method: "POST", url: "/api/v1/auth/refresh", payload: { refreshToken: "secret-unknown-refresh" } });
    await logged.inject({ method: "POST", url: "/api/v1/auth/refresh", payload: { refreshToken: guest.tokens.refreshToken } });
    await logged.inject({ url: "/api/v1/me", headers: bearer(guest.tokens) });
    await logged.close();
    for (const secret of ["secret-subject", "secret-bad-id-token", "secret-unknown-refresh", guest.tokens.refreshToken, guest.tokens.accessToken]) {
      expect(logs()).not.toContain(secret);
    }
  });

  it("logs why an ID token was refused, without the token", async () => {
    const refusing = { verify: async () => Promise.reject(new InvalidTokenError("ERR_JWT_CLAIM_VALIDATION_FAILED aud")) };
    const { server: logged, logLines } = await createTestServer({ pool, auth: createRealAuth(pool, { identities: refusing }) });
    const response = await logged.inject({ method: "POST", url: "/api/v1/auth/sso", payload: { idToken: "secret-other-project" } });
    await logged.close();
    expect(response.statusCode).toBe(401);
    expect(response.body).not.toContain("aud");
    expect(logLines()).toContainEqual(expect.objectContaining({ msg: "token refused", reason: "ERR_JWT_CLAIM_VALIDATION_FAILED aud" }));
    expect(JSON.stringify(logLines())).not.toContain("secret-other-project");
  });

  describe("the clean-up of idle guests", () => {
    const users = () => createPgUserRepository(pool);
    const idleFor = (userId: string, days: number) =>
      pool.query("update sessions set last_used_at = now() - make_interval(days => $2) where user_id = $1", [userId, days]);
    // Two rows a statement, so every test goes through several. Other tests' guests are fresh, so only idle ones go.
    const cleanUp = (signal = new AbortController().signal) => removeIdleGuests(users(), signal, 2);
    const none = { closed: 0, removed: 0, finished: true };
    // Other tests leave closed guests behind.
    beforeAll(() => cleanUp());

    /** Rows in every table that points at a user, by table. */
    const rowsOf = async (userId: string) => {
      const { rows } = await pool.query<{ name: string }>(
        "select table_name as name from information_schema.columns where table_schema = 'public' and column_name = 'user_id' order by 1"
      );
      const counts: Record<string, number> = {};
      for (const { name } of rows) counts[name] = (await pool.query(`select count(*)::int as n from ${name} where user_id = $1`, [userId])).rows[0].n;
      return counts;
    };
    const jobs = async (count: number): Promise<string[]> => {
      const { rows } = await pool.query(
        `with c as (insert into companies (source, slug, name) values ('test', gen_random_uuid()::text, 'Idle Co') returning id)
         insert into jobs (company_id, external_id, source, title, company, remote_policy, url, description_text)
         select c.id, i::text, 'test', 'Job', 'Idle Co', 'remote', 'https://jobs.example.com/idle/' || i, 'text' from c, generate_series(1, $1) i returning id`,
        [count]
      );
      return rows.map(({ id }) => id);
    };
    /** A guest with a row or more in every user table. */
    const guestWithData = async () => {
      const guest = await newGuest();
      const { userId } = guest.account;
      const jobIds = await jobs(5);
      await seedDevice(userId, "phone");
      await pool.query("insert into preferences (user_id, data) values ($1, '{}')", [userId]);
      await pool.query("insert into feed_state (user_id) values ($1)", [userId]);
      await pool.query("insert into feed_matches (user_id, job_id, score, reasons) select $1, unnest($2::uuid[]), 50, '[]'", [userId, jobIds]);
      await pool.query("insert into tracker_entries (user_id, job_id, status, updated_at) select $1, unnest($2::uuid[]), 'applied', now()", [userId, jobIds]);
      await createPgCvStore(pool).replace(userId as UserId, await sealCv(testKeys, userId as UserId, "# Idle guest"));
      expect(Object.values(await rowsOf(userId))).not.toContain(0);
      return guest;
    };

    it("removes a guest idle for over 90 days with every row of its data, and keeps one idle for 90", async () => {
      const gone = await guestWithData();
      const kept = await guestWithData();
      const before = await rowsOf(kept.account.userId);
      await idleFor(gone.account.userId, 92);
      await idleFor(kept.account.userId, 90);

      expect(await cleanUp()).toEqual({ closed: 1, removed: 1, finished: true });

      expect(await userRow(gone.account.userId)).toBeUndefined();
      expect(new Set(Object.values(await rowsOf(gone.account.userId)))).toEqual(new Set([0]));
      expect((await refresh(gone.tokens.refreshToken)).statusCode).toBe(401);
      expect(await rowsOf(kept.account.userId)).toEqual(before);
      expect((await refresh(kept.tokens.refreshToken)).statusCode).toBe(200);
    });

    it("counts a refresh as activity, whatever the guest's age", async () => {
      const { tokens, account } = await newGuest();
      await pool.query("update users set created_at = now() - interval '1 year' where id = $1", [account.userId]);
      await idleFor(account.userId, 92);
      await refreshed(tokens.refreshToken);
      expect(await cleanUp()).toEqual(none);
      expect(await userRow(account.userId)).toBeDefined();
    });

    it("writes the activity at most once a day", async () => {
      const { tokens } = await newGuest();
      const version = async () => (await pool.query("select xmin::text as v from sessions where refresh_token_hash = $1", [hashRefreshToken(tokens.refreshToken)])).rows[0].v;
      const before = await version();
      await refreshed(tokens.refreshToken);
      expect(await version()).toBe(before);
      await pool.query("update sessions set last_used_at = now() - interval '25 hours' where refresh_token_hash = $1", [hashRefreshToken(tokens.refreshToken)]);
      const stale = await version();
      await refreshed(tokens.refreshToken);
      expect(await version()).not.toBe(stale);
    });

    it("never removes a member, nor a merged guest whose pointer answers a retry", async () => {
      const guest = await newGuest();
      const member = await signIn("idle-member", guest.tokens.refreshToken);
      await idleFor(guest.account.userId, 400);
      await idleFor(member.account.userId, 400);
      const closedMember = await signIn("closed-idle-member");
      await pool.query("update users set deleted_at = now() where id = $1", [closedMember.account.userId]);
      expect(await cleanUp()).toEqual(none);
      expect(await userRow(closedMember.account.userId)).toBeDefined();
      expect((await refresh(member.tokens.refreshToken)).statusCode).toBe(200);
      expect((await signIn("idle-member", guest.tokens.refreshToken)).guestMerged).toBe(true);
    });

    it("a run stopped half-way has closed the guest, and the next run finishes it", async () => {
      const { tokens, account } = await guestWithData();
      await idleFor(account.userId, 92);
      expect(await cleanUp(AbortSignal.abort())).toEqual({ closed: 1, removed: 0, finished: false });
      await users().purgeClosedGuests(2);
      expect((await refresh(tokens.refreshToken)).statusCode).toBe(401);
      expect((await me(tokens)).statusCode).toBe(401);
      expect((await signIn("after-closing", tokens.refreshToken)).guestMerged).toBe(false);
      expect(await cleanUp()).toEqual({ closed: 0, removed: 1, finished: true });
      expect(await userRow(account.userId)).toBeUndefined();
    });

    it("closes a backlog in steps too, each no larger than asked", async () => {
      const guests = await Promise.all([1, 2, 3, 4, 5].map(() => newGuest()));
      for (const { account } of guests) await idleFor(account.userId, 92);
      expect(await users().closeIdleGuests(90, 2)).toBe(2);
      expect(await cleanUp()).toEqual({ closed: 3, removed: 5, finished: true });
    });

    it("deletes a guest's marks a few at a time, never all at once with the guest", async () => {
      const { account } = await guestWithData();
      await idleFor(account.userId, 92);
      await users().closeIdleGuests(90, 2);
      const left: number[] = [];
      for (let finished = false; !finished; ) {
        left.push((await rowsOf(account.userId)).tracker_entries!);
        ({ finished } = await users().purgeClosedGuests(2));
      }
      expect([...new Set(left)]).toEqual([5, 3, 1]);
    });

    it("goes on past the first group of guests", async () => {
      await pool.query(
        `with u as (insert into users select from generate_series(1, 41) returning id)
         insert into sessions (user_id, refresh_token_hash, last_used_at) select id, sha256(id::text::bytea), now() - interval '92 days' from u`
      );
      expect(await cleanUp()).toEqual({ closed: 41, removed: 41, finished: true });
    });

    it("leaves a guest that is coming back or signing in at that moment", async () => {
      const { account } = await newGuest();
      await idleFor(account.userId, 92);
      const other = await pool.connect();
      try {
        for (const lock of ["update sessions set last_used_at = last_used_at where user_id = $1", "select 1 from users where id = $1 for update"]) {
          await other.query("begin");
          await other.query(lock, [account.userId]);
          expect(await cleanUp()).toEqual(none);
          await other.query("rollback");
        }
      } finally {
        other.release();
      }
      expect((await cleanUp()).removed).toBe(1);
    });

    it("waits for matching that is writing for the guest, instead of deadlocking with it", async () => {
      const guests = [await guestWithData(), await guestWithData()].map(({ account }) => account.userId).sort();
      const [first, last] = guests as [string, string];
      for (const userId of guests) await idleFor(userId, 92);
      // Stored in the reverse of the id order, so deleting in storage order would lock the wrong guest first.
      await pool.query("delete from preferences where user_id = any($1)", [guests]);
      for (const userId of [last, first]) await pool.query("insert into preferences (user_id, data) values ($1, '{}')", [userId]);
      const [jobId] = await jobs(1);
      const matching = await pool.connect();
      try {
        // As the match store does: the preferences first, in id order, then the matches.
        const lockPreferences = (userId: string) => matching.query("select 1 from preferences where user_id = $1 for share", [userId]);
        await matching.query("begin");
        await lockPreferences(first);
        const running = cleanUp();
        await expect
          .poll(async () => (await pool.query("select count(*)::int as n from pg_stat_activity where datname = current_database() and wait_event_type = 'Lock'")).rows[0].n)
          .toBe(1);
        expect((await rowsOf(first)).feed_matches).toBe(5);
        await lockPreferences(last);
        await matching.query("insert into feed_matches (user_id, job_id, score, reasons) values ($1, $2, 50, '[]')", [first, jobId]);
        await matching.query("commit");
        expect((await running).removed).toBe(2);
      } finally {
        matching.release();
      }
    });
  });

  it("deleting a user takes its sessions, tokens and devices along, and a guest merged into it survives with no pointer", async () => {
    const guest = await newGuest();
    const member = await signIn("member-leaving", guest.tokens.refreshToken);
    await seedDevice(member.account.userId, "phone");
    const id = member.account.userId as UserId;
    await pool.query("delete from users where id = $1", [id]);
    expect((await pool.query("select count(*)::int as n from devices where user_id = $1", [id])).rows[0].n).toBe(0);
    expect((await pool.query("select count(*)::int as n from sessions where user_id = $1", [id])).rows[0].n).toBe(0);
    expect((await refresh(member.tokens.refreshToken)).statusCode).toBe(401);
    const closed = await userRow(guest.account.userId);
    expect(closed.merged_into).toBeNull();
    expect(closed.deleted_at).not.toBeNull();
  });
});
