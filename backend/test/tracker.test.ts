import { GuestResponseDtoSchema, TrackerEntryDtoSchema, TrackerPageDtoSchema } from "@jobflow/contract";
import pg from "pg";
import { afterAll, beforeAll, describe, expect, it } from "vitest";
import { createPgTrackerRepository } from "../src/adapters/pg-tracker-repository.js";
import type { UserId } from "../src/core/identity.js";
import { migrateUp } from "../src/db/migrate.js";
import { createPgDeviceRepository } from "../src/adapters/pg-device-repository.js";
import { createPgFeedReader } from "../src/adapters/pg-feed-reader.js";
import { createPgPreferencesRepository } from "../src/adapters/pg-preferences-repository.js";
import { createPool } from "../src/db/pool.js";
import { createServer } from "../src/server.js";
import { withTestDatabase, type TestDatabase } from "./support/database.js";
import { createRealAuth, createTestServer, testConfig, testCv } from "./support/server.js";

describe("tracker repository, with real PostgreSQL and the app role", () => {
  let database: TestDatabase;
  let owner: pg.Pool;
  let pool: pg.Pool;
  let userId: UserId;
  let jobIds: string[];
  const repo = () => createPgTrackerRepository(pool);
  const at = (minutes: number) => new Date(Date.UTC(2026, 0, 1, 0, minutes));

  beforeAll(async () => {
    database = await withTestDatabase();
    await migrateUp(database.ownerUrl);
    owner = new pg.Pool({ connectionString: database.ownerUrl });
    pool = createPool(database.appUrl, () => undefined);
    userId = (await owner.query("INSERT INTO users (auth_subject) VALUES ('tracker-user') RETURNING id")).rows[0].id;
    const company = (await owner.query("INSERT INTO companies (source, slug, name) VALUES ('test', 'acme', 'Acme') RETURNING id")).rows[0].id;
    jobIds = [];
    for (let i = 0; i < 4; i++) {
      const { rows } = await owner.query(
        `INSERT INTO jobs (company_id, external_id, source, title, company, remote_policy, url, description_text)
         VALUES ($1, $2, 'test', $3, 'Acme', 'remote', $4, 'text') RETURNING id`,
        [company, `e${i}`, `Job ${i}`, `https://jobs.example.com/${i}`]
      );
      jobIds.push(rows[0].id);
    }
    jobIds.sort(); // so "job id descending" has a known order
  });
  afterAll(async () => {
    await pool.end();
    await owner.end();
    await database.drop();
  });

  it("stores a mark and returns it", async () => {
    const row = await repo().mark(userId, jobIds[0]!, "applied", at(1));
    expect(row).toMatchObject({ status: "applied", updatedAt: at(1), job: { jobId: jobIds[0], title: expect.stringMatching(/^Job \d$/) } });
  });

  it("a newer mark replaces an older one", async () => {
    expect(await repo().mark(userId, jobIds[0]!, "interview", at(2))).toMatchObject({ status: "interview", updatedAt: at(2) });
  });

  it("an older mark does not replace a newer one", async () => {
    expect(await repo().mark(userId, jobIds[0]!, "rejected", at(1))).toMatchObject({ status: "interview", updatedAt: at(2) });
  });

  it("a tie keeps the stored mark", async () => {
    expect(await repo().mark(userId, jobIds[0]!, "rejected", at(2))).toMatchObject({ status: "interview" });
  });

  it("a future updatedAt is stored as now", async () => {
    const tomorrow = new Date(Date.now() + 86_400_000);
    const row = await repo().mark(userId, jobIds[1]!, "applied", tomorrow);
    const { rows } = await owner.query<{ now: Date }>("SELECT now()");
    expect(row?.updatedAt.getTime()).toBeLessThanOrEqual(rows[0]!.now.getTime());
    expect(row?.updatedAt.getTime()).toBeLessThan(tomorrow.getTime());
  });

  it("a removal returns null and leaves the row out of page", async () => {
    expect(await repo().mark(userId, jobIds[2]!, "applied", at(5))).not.toBeNull();
    expect(await repo().mark(userId, jobIds[2]!, null, at(6))).toBeNull();
    const ids = (await repo().page(userId, null, 50)).map((r) => (r.job as { jobId: string }).jobId);
    expect(ids).not.toContain(jobIds[2]);
  });

  it("an older mark after a newer removal stays removed", async () => {
    expect(await repo().mark(userId, jobIds[2]!, "applied", at(4))).toBeNull();
  });

  it("returns undefined for an unknown or non-uuid job id", async () => {
    expect(await repo().mark(userId, "00000000-0000-0000-0000-000000000000", "applied", at(1))).toBeUndefined();
    expect(await repo().mark(userId, "not-a-uuid", "applied", at(1))).toBeUndefined();
  });

  it("page orders by updatedAt then job id, descending, and continues after the cursor", async () => {
    // Two jobs tie at minute 10: the larger id comes first.
    await repo().mark(userId, jobIds[2]!, "skipped", at(10));
    await repo().mark(userId, jobIds[3]!, "applied", at(10));
    const all = await repo().page(userId, null, 50);
    const [hi, lo] = [jobIds[3]!, jobIds[2]!].sort().reverse();
    // jobIds[1] was stored as now, so it is first.
    expect(all.slice(1, 3).map((r) => (r.job as { jobId: string }).jobId)).toEqual([hi, lo]);
    expect(all.map((r) => r.updatedAt.getTime())).toEqual([...all.map((r) => r.updatedAt.getTime())].sort((a, b) => b - a));
    const first = await repo().page(userId, null, 1);
    const rest = await repo().page(userId, first[0]!.cursor, 50);
    expect([...first, ...rest].map((r) => r.cursor)).toEqual(all.map((r) => r.cursor));
  });
});

const JOB = "00000000-0000-4000-8000-000000000001";

describe("tracker routes without a database", () => {
  it.each([
    ["PUT", `/api/v1/jobs/${JOB}/tracker`],
    ["DELETE", `/api/v1/jobs/${JOB}/tracker?updatedAt=2026-01-01T00:00:00Z`],
    ["GET", "/api/v1/tracker"]
  ] as const)("%s answers 401 without a token", async (method, url) => {
    const { server } = await createTestServer();
    expect((await server.inject({ method, url })).statusCode).toBe(401);
    await server.close();
  });
});

describe("tracker routes, with real PostgreSQL and the app role", () => {
  let database: TestDatabase;
  let pool: pg.Pool;
  let server: Awaited<ReturnType<typeof createServer>>;
  let jobIds: string[];
  const T1 = "2026-01-01T00:01:00.000Z";
  const T2 = "2026-01-01T00:02:00.000Z";
  const T3 = "2026-01-01T00:03:00.000Z";

  beforeAll(async () => {
    database = await withTestDatabase();
    await migrateUp(database.ownerUrl);
    const owner = new pg.Pool({ connectionString: database.ownerUrl });
    const company = (await owner.query("INSERT INTO companies (source, slug, name) VALUES ('test', 'acme', 'Acme') RETURNING id")).rows[0].id;
    jobIds = [];
    for (let i = 0; i < 4; i++) {
      const { rows } = await owner.query(
        `INSERT INTO jobs (company_id, external_id, source, title, company, remote_policy, url, description_text)
         VALUES ($1, $2, 'test', $3, 'Acme', 'remote', $4, 'text') RETURNING id`,
        [company, `e${i}`, `Job ${i}`, `https://jobs.example.com/${i}`]
      );
      jobIds.push(rows[0].id);
    }
    await owner.end();
    pool = createPool(database.appUrl, () => undefined);
    server = await createServer({
      config: testConfig,
      pool,
      auth: createRealAuth(pool),
      preferences: createPgPreferencesRepository(pool),
      feed: createPgFeedReader(pool),
      devices: createPgDeviceRepository(pool),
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
  const newToken = async () =>
    GuestResponseDtoSchema.parse((await server.inject({ method: "POST", url: "/api/v1/auth/guest", remoteAddress: `10.0.2.${++guests}` })).json()).tokens.accessToken;
  const put = (token: string, jobId: string, payload: unknown) =>
    server.inject({ method: "PUT", url: `/api/v1/jobs/${jobId}/tracker`, headers: { authorization: `Bearer ${token}` }, payload: payload as object });
  const del = (token: string, jobId: string, query = `?updatedAt=${encodeURIComponent(T3)}`) =>
    server.inject({ method: "DELETE", url: `/api/v1/jobs/${jobId}/tracker${query}`, headers: { authorization: `Bearer ${token}` } });
  const list = (token: string, query = "") => server.inject({ method: "GET", url: `/api/v1/tracker${query}`, headers: { authorization: `Bearer ${token}` } });

  it("PUT stores a mark and answers 200 with TrackerEntryDto", async () => {
    const token = await newToken();
    const response = await put(token, jobIds[0]!, { status: "applied", updatedAt: T1 });
    expect(response.statusCode).toBe(200);
    expect(TrackerEntryDtoSchema.parse(response.json())).toMatchObject({ status: "applied", updatedAt: T1, job: { jobId: jobIds[0] } });
  });

  it("PUT answers 200 with the stored newer mark when the request is older", async () => {
    const token = await newToken();
    await put(token, jobIds[0]!, { status: "interview", updatedAt: T2 });
    const response = await put(token, jobIds[0]!, { status: "applied", updatedAt: T1 });
    expect(response.statusCode).toBe(200);
    expect(TrackerEntryDtoSchema.parse(response.json())).toMatchObject({ status: "interview", updatedAt: T2 });
  });

  it("PUT answers 204 when the stored mark is a newer removal", async () => {
    const token = await newToken();
    expect((await del(token, jobIds[0]!)).statusCode).toBe(204);
    const response = await put(token, jobIds[0]!, { status: "applied", updatedAt: T1 });
    expect(response.statusCode).toBe(204);
    expect(response.body).toBe("");
  });

  it("DELETE answers 204 and the job leaves GET /tracker", async () => {
    const token = await newToken();
    await put(token, jobIds[0]!, { status: "applied", updatedAt: T1 });
    expect((await del(token, jobIds[0]!, `?updatedAt=${encodeURIComponent(T2)}`)).statusCode).toBe(204);
    expect(TrackerPageDtoSchema.parse((await list(token)).json()).items).toEqual([]);
  });

  it.each(["00000000-0000-4000-8000-0000000000ff", "not-a-uuid"])("PUT and DELETE answer 404 for job id %s", async (jobId) => {
    const token = await newToken();
    expect((await put(token, jobId, { status: "applied", updatedAt: T1 })).statusCode).toBe(404);
    expect((await del(token, jobId)).statusCode).toBe(404);
  });

  it("PUT answers 400 without updatedAt, and DELETE answers 400 without or with a bad one", async () => {
    const token = await newToken();
    expect((await put(token, jobIds[0]!, { status: "applied" })).statusCode).toBe(400);
    expect((await del(token, jobIds[0]!, "")).statusCode).toBe(400);
    expect((await del(token, jobIds[0]!, "?updatedAt=yesterday")).statusCode).toBe(400);
  });

  it("GET /tracker pages with nextCursor", async () => {
    const token = await newToken();
    for (const [i, jobId] of jobIds.slice(0, 3).entries()) await put(token, jobId, { status: "applied", updatedAt: `2026-01-01T00:0${i + 1}:00.000Z` });
    const first = TrackerPageDtoSchema.parse((await list(token, "?limit=2")).json());
    expect(first.items.map((i) => i.job.jobId)).toEqual([jobIds[2], jobIds[1]]);
    expect(first.nextCursor).not.toBeNull();
    const second = TrackerPageDtoSchema.parse((await list(token, `?limit=2&cursor=${first.nextCursor}`)).json());
    expect(second.items.map((i) => i.job.jobId)).toEqual([jobIds[0]]);
    expect(second.nextCursor).toBeNull();
  });

  it("GET /tracker continues after the cursor of a mark dated before 1653", async () => {
    const token = await newToken();
    for (const jobId of jobIds.slice(0, 2)) await put(token, jobId, { status: "applied", updatedAt: "1600-01-01T00:00:00Z" });
    const first = TrackerPageDtoSchema.parse((await list(token, "?limit=1")).json());
    const response = await list(token, `?limit=1&cursor=${first.nextCursor}`);
    expect(response.statusCode).toBe(200);
    const second = TrackerPageDtoSchema.parse(response.json());
    expect(second.items).toHaveLength(1);
    expect(second.items[0]?.job.jobId).not.toBe(first.items[0]?.job.jobId);
  });

  it.each(["zz", "00", Buffer.from('["x","y"]').toString("hex"), Buffer.from(JSON.stringify(["9999999999999999999", "00000000-0000-4000-8000-000000000000"])).toString("hex"), Buffer.from(JSON.stringify(["-999999999999999999", "00000000-0000-4000-8000-000000000000"])).toString("hex"), Buffer.from(JSON.stringify(["9223372036854775807", "00000000-0000-4000-8000-000000000000"])).toString("hex")])("GET /tracker answers 400 for the bad cursor %s", async (cursor) => {
    const response = await list(await newToken(), `?cursor=${cursor}`);
    expect(response.statusCode).toBe(400);
    expect(response.json()).toMatchObject({ error: { code: "VALIDATION_ERROR" } });
  });

  it("another user's marks are not listed", async () => {
    const [a, b] = [await newToken(), await newToken()];
    await put(a, jobIds[0]!, { status: "applied", updatedAt: T1 });
    expect(TrackerPageDtoSchema.parse((await list(a)).json()).items).toHaveLength(1);
    expect(TrackerPageDtoSchema.parse((await list(b)).json()).items).toEqual([]);
  });
});
