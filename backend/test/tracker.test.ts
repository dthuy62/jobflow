import pg from "pg";
import { afterAll, beforeAll, describe, expect, it } from "vitest";
import { createPgTrackerRepository } from "../src/adapters/pg-tracker-repository.js";
import type { UserId } from "../src/core/identity.js";
import { migrateUp } from "../src/db/migrate.js";
import { createPool } from "../src/db/pool.js";
import { withTestDatabase, type TestDatabase } from "./support/database.js";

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
