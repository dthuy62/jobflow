import { FeedPageDtoSchema, GuestResponseDtoSchema, JobDtoSchema, SsoResponseDtoSchema, type PreferencesDto } from "@jobflow/contract";
import pg from "pg";
import { afterAll, beforeAll, describe, expect, it } from "vitest";
import { matchUserAndTell, notifyNewMatches } from "../src/core/push.js";
import { createPgTrackerRepository } from "../src/adapters/pg-tracker-repository.js";
import { createPgDeviceRepository } from "../src/adapters/pg-device-repository.js";
import { createPgFeedReader } from "../src/adapters/pg-feed-reader.js";
import { createPgJobIndex } from "../src/adapters/pg-job-index.js";
import { createPgMatchStore } from "../src/adapters/pg-match-store.js";
import { createPgPreferencesRepository } from "../src/adapters/pg-preferences-repository.js";
import { MAX_POSTINGS_PER_BOARD, matchDueJobs, matchUser, scanCompany } from "../src/core/feed.js";
import type { UserId } from "../src/core/identity.js";
import type { JobSource, SourcedJob } from "../src/core/ports.js";
import { migrateUp } from "../src/db/migrate.js";
import { createPool } from "../src/db/pool.js";
import { createServer } from "../src/server.js";
import { EMPTY_PREFERENCES } from "../src/http/routes/preferences.js";
import { withTestDatabase, type TestDatabase } from "./support/database.js";
import { asUser, createRealAuth, createTestServer, testConfig, testCv } from "./support/server.js";

describe("/api/v1/feed and /api/v1/jobs without a database", () => {
  it.each(["/api/v1/feed", "/api/v1/jobs/00000000-0000-0000-0000-000000000000"])("%s answers 401 without a token", async (url) => {
    const { server } = await createTestServer();
    const response = await server.inject({ url });
    expect(response.statusCode).toBe(401);
    expect(response.json().error.code).toBe("UNAUTHORIZED");
    await server.close();
  });

  it("answers 503 when storage fails, and logs it", async () => {
    const failing = async () => {
      throw new Error("connection refused");
    };
    const { server, logs } = await createTestServer({ feed: { page: failing, status: failing, job: failing } });
    for (const url of ["/api/v1/feed", "/api/v1/jobs/00000000-0000-0000-0000-000000000000"]) {
      const response = await server.inject({ url, headers: asUser() });
      expect(response.statusCode).toBe(503);
      expect(response.json().error.code).toBe("UNAVAILABLE");
    }
    expect(logs()).toContain("feed storage failed");
    await server.close();
  });

  it.each([
    ["a cursor that is not hex", "?cursor=zz"],
    ["a cursor that is not ours", `?cursor=${Buffer.from('["x"]').toString("hex")}`],
    ["a cursor past what PostgreSQL can store", `?cursor=${Buffer.from('[50,"99999999999999999999","00000000-0000-0000-0000-000000000000"]').toString("hex")}`],
    ["a limit of 0", "?limit=0"],
    ["a limit over 100", "?limit=101"],
    ["two limits", "?limit=1&limit=2"],
    ["markSeen that is not true or false", "?markSeen=0"],
    ["an empty markSeen", "?markSeen="]
  ])("refuses %s with 400 before any query", async (_name, query) => {
    const { server } = await createTestServer();
    const response = await server.inject({ url: `/api/v1/feed${query}`, headers: asUser() });
    expect(response.statusCode).toBe(400);
    expect(response.json().error.code).toBe("VALIDATION_ERROR");
    await server.close();
  });
});

const posting = (externalId: string, change: Partial<SourcedJob> = {}): SourcedJob => ({
  source: "greenhouse",
  externalId,
  title: `Staff Nurse ${externalId}`,
  company: "Example Hospital",
  location: "Hanoi",
  remotePolicy: "onsite",
  salary: null,
  url: `https://jobs.example.com/${externalId}`,
  acceptedCountries: [],
  acceptedTimezones: [],
  descriptionText: "Care for patients.",
  ...change
});

describe("the feed, with real PostgreSQL and the app role", () => {
  let database: TestDatabase;
  let pool: pg.Pool;
  let server: Awaited<ReturnType<typeof createServer>>;
  let index: ReturnType<typeof createPgJobIndex>;
  let store: ReturnType<typeof createPgMatchStore>;
  let companyId: string;
  /** What the fake board lists on the next scan. */
  let board: SourcedJob[] | Error = [];
  /** Postings the fake board lists that its adapter cannot read. */
  let unreadable = 0;
  const sources: Record<string, JobSource> = {
    greenhouse: {
      async fetchJobs() {
        if (board instanceof Error) throw board;
        return { jobs: board, dropped: unreadable };
      }
    }
  };
  const scan = () => scanCompany({ index, store, sources }, companyId, new AbortController().signal);
  const matchDue = () => matchDueJobs({ index, store });

  beforeAll(async () => {
    database = await withTestDatabase();
    await migrateUp(database.ownerUrl);
    pool = createPool(database.appUrl, () => undefined);
    index = createPgJobIndex(pool);
    store = createPgMatchStore(pool);
    server = await createServer({
      config: testConfig,
      pool,
      auth: createRealAuth(pool),
      preferences: createPgPreferencesRepository(pool),
      feed: createPgFeedReader(pool),
      devices: createPgDeviceRepository(pool), tracker: createPgTrackerRepository(pool), cv: testCv(pool),
      matchSoon: async () => undefined
    });
    await index.addCompanies([{ source: "greenhouse", slug: "example", name: "Example Hospital" }]);
    await index.addCompanies([{ source: "greenhouse", slug: "example", name: "Renamed" }]);
    const ids = await index.companyIds();
    expect(ids).toHaveLength(1);
    companyId = ids[0] as string;
  });
  afterAll(async () => {
    await server.close();
    await pool.end();
    await database.drop();
  });

  let guests = 0;
  const newGuest = async () =>
    GuestResponseDtoSchema.parse((await server.inject({ method: "POST", url: "/api/v1/auth/guest", remoteAddress: `10.1.0.${++guests}` })).json());
  const bearer = (accessToken: string) => ({ authorization: `Bearer ${accessToken}` });
  const savePreferences = async (accessToken: string, change: Partial<PreferencesDto>) => {
    const response = await server.inject({ method: "PUT", url: "/api/v1/me/preferences", headers: bearer(accessToken), payload: { ...EMPTY_PREFERENCES, ...change } });
    expect(response.statusCode).toBe(200);
  };
  const feed = async (accessToken: string, query = "") => {
    const response = await server.inject({ url: `/api/v1/feed${query}`, headers: bearer(accessToken) });
    expect(response.statusCode, response.body).toBe(200);
    return FeedPageDtoSchema.parse(response.json());
  };
  type Read = { readonly readAt: string; readonly snapshot: string };
  const userIdOf = (guest: Awaited<ReturnType<typeof newGuest>>) => guest.account.userId as UserId;
  const matchAllPending = async () => {
    for (const { userId } of await store.pendingUsers(100)) await matchUser({ index, store }, userId);
  };

  it("indexes a board, skips what does not fit the contract, and closes what drops off", async () => {
    board = [posting("1"), posting("2", { url: "javascript:alert(1)" }), posting("3", { location: "Da Nang" }), posting("1", { title: "Staff Nurse 1, again" })];
    expect(await scan()).toEqual({ seen: 4, toMatch: 2, skipped: 1 });
    // Seen again unchanged: nothing to match.
    expect(await scan()).toEqual({ seen: 4, toMatch: 0, skipped: 1 });
    const open = await index.openJobs(null, 10);
    expect(open.map(({ title }) => title).sort()).toEqual(["Staff Nurse 1, again", "Staff Nurse 3"]);

    board = [posting("1")];
    await scan();
    expect((await index.openJobs(null, 10)).map(({ title }) => title)).toEqual(["Staff Nurse 1"]);

    // A board that cannot be read changes nothing.
    board = new Error("board down");
    await expect(scan()).rejects.toThrow("board down");
    expect(await index.openJobs(null, 10)).toHaveLength(1);
    // A board whose postings all come back unreadable, from the adapter or the contract, has changed shape: nothing closes.
    board = [];
    unreadable = 2;
    await expect(scan()).rejects.toMatchObject({ code: "UNREADABLE" });
    board = [posting("9", { url: "javascript:alert(1)" })];
    unreadable = 0;
    await expect(scan()).rejects.toMatchObject({ code: "NO_VALID_JOBS" });
    // A board listing more postings than the cap fails the same way.
    board = Array.from({ length: MAX_POSTINGS_PER_BOARD + 1 }, (_, i) => posting(`x${i}`));
    await expect(scan()).rejects.toMatchObject({ code: "TOO_MANY_POSTINGS" });
    expect(await index.openJobs(null, 10)).toHaveLength(1);

    board = [posting("1"), posting("3", { location: "Da Nang" })];
    unreadable = 1;
    expect(await scan()).toMatchObject({ seen: 3, skipped: 1 });
    unreadable = 0;

    // A cut inside an emoji, or a lone surrogate from the board, must not fail the scan.
    board = [posting("1"), posting("3", { location: "Da Nang" }), posting("e1", { title: "N".repeat(199) + "\u{1F600}" }), posting("e2", { descriptionText: "Care \ud83d for patients." })];
    expect(await scan()).toMatchObject({ toMatch: 2, skipped: 0 });

    // A job that closes and comes back is matched again.
    board = [posting("1"), posting("3", { location: "Da Nang" })];
    await scan();
    board = [posting("1"), posting("3", { location: "Da Nang" }), posting("e1")];
    expect(await scan()).toMatchObject({ toMatch: 1 });
    // Later tests start from the two jobs above.
    board = [posting("1"), posting("3", { location: "Da Nang" })];
    await scan();
  });

  it("says matching until the saved preferences are matched, then serves the matches", async () => {
    const guest = await newGuest();
    const empty = await feed(guest.tokens.accessToken);
    expect(empty).toMatchObject({ items: [], nextCursor: null, state: "ready", overview: { totalCount: 0, jobsConsidered: 2 } });
    expect(empty.overview?.lastScanAt).not.toBeNull();

    await savePreferences(guest.tokens.accessToken, { roles: ["Staff Nurse"], locations: ["Hanoi"] });
    expect((await feed(guest.tokens.accessToken)).state).toBe("matching");
    expect((await store.pendingUsers(100)).map(({ userId }) => userId)).toContain(userIdOf(guest));

    await matchAllPending();
    expect((await store.pendingUsers(100)).map(({ userId }) => userId)).not.toContain(userIdOf(guest));
    const page = await feed(guest.tokens.accessToken);
    expect(page.state).toBe("ready");
    expect(page.items.map(({ job }) => job.title)).toEqual(["Staff Nurse 1"]);
    expect(page.items[0]).toMatchObject({
      matchScore: 100,
      matchReasons: [
        { code: "role", values: ["Staff Nurse"] },
        { code: "location", values: ["Hanoi"] }
      ],
      reasons: ["Matches your role: Staff Nurse", "In Hanoi"],
      evaluation: null,
      trackerStatus: null
    });
    expect(page.overview).toMatchObject({ newCount: 1, totalCount: 1 });
    // Showing the feed (markSeen=true) resets the new count.
    await feed(guest.tokens.accessToken, "?markSeen=true");
    expect((await feed(guest.tokens.accessToken)).overview?.newCount).toBe(0);
  });

  it("matches new jobs after a scan, best first, and counts them as new", async () => {
    const guest = await newGuest();
    // Countries unknown on these jobs: half of one of four weights.
    await savePreferences(guest.tokens.accessToken, { roles: ["Staff Nurse"], remotePolicies: ["remote", "onsite"], countries: ["VN"] });
    await matchAllPending();
    expect((await feed(guest.tokens.accessToken, "?markSeen=true")).items.map(({ matchScore }) => matchScore)).toEqual([88, 88]);

    board = [
      posting("1"),
      posting("3", { location: "Da Nang" }),
      posting("4", { remotePolicy: "remote", acceptedCountries: ["VN"] }),
      posting("5", { title: "Cook" }),
      posting("6", { acceptedCountries: ["US"] })
    ];
    await scan();
    await matchDue();
    const page = await feed(guest.tokens.accessToken);
    const ranked = page.items.map(({ job, matchScore }) => [job.title, matchScore]);
    // Jobs 1 and 3 were first seen together, so their tie falls to the job id, which is random.
    expect(ranked[0]).toEqual(["Staff Nurse 4", 100]);
    expect(ranked.slice(1).sort()).toEqual([
      ["Staff Nurse 1", 88],
      ["Staff Nurse 3", 88]
    ]);
    expect(page.items).toHaveLength(3);
    expect(page.overview?.newCount).toBe(1);
  });

  it("counts new matches without resetting them on markSeen=false, and only a first page that marks the feed seen resets them", async () => {
    const guest = await newGuest();
    const token = guest.tokens.accessToken;
    await savePreferences(token, { roles: ["Staff Nurse"] });
    await matchAllPending();
    const total = (await feed(token, "?markSeen=false")).overview?.totalCount ?? 0;
    expect(total).toBeGreaterThanOrEqual(2);
    // Background fetches keep returning the count, on the first page and on a cursor page.
    expect((await feed(token, "?markSeen=false")).overview?.newCount).toBe(total);
    const first = await feed(token, "?limit=1&markSeen=false");
    expect(first.overview?.newCount).toBe(total);
    expect((await feed(token, `?limit=1&cursor=${first.nextCursor}`)).overview).toBeNull();
    expect((await feed(token, "?markSeen=false")).overview?.newCount).toBe(total);
    // markSeen=true returns the full count and resets it.
    expect((await feed(token, "?markSeen=true")).overview?.newCount).toBe(total);
    expect((await feed(token, "?markSeen=false")).overview?.newCount).toBe(0);
    // Without markSeen nothing is marked seen: a caller that forgets it cannot reset the count.
    await pool.query("UPDATE feed_state SET opened_at = '-infinity' WHERE user_id = $1", [userIdOf(guest)]);
    expect((await feed(token)).overview?.newCount).toBe(total);
    expect((await feed(token)).overview?.newCount).toBe(total);
  });

  it("pages through every match once, with an opaque cursor and the overview only on the first page", async () => {
    const guest = await newGuest();
    await savePreferences(guest.tokens.accessToken, { roles: ["Staff Nurse"] });
    await matchAllPending();
    const all = (await feed(guest.tokens.accessToken)).items.map(({ job }) => job.jobId);
    expect(all.length).toBeGreaterThanOrEqual(3);

    const seen: string[] = [];
    let query = "?limit=1";
    for (let pages = 0; pages < 10; pages++) {
      const page = await feed(guest.tokens.accessToken, query);
      seen.push(...page.items.map(({ job }) => job.jobId));
      expect(page.overview === null).toBe(pages > 0);
      if (page.nextCursor === null) break;
      expect(page.nextCursor).toMatch(/^[0-9a-f]+$/);
      query = `?limit=1&cursor=${page.nextCursor}`;
    }
    expect(seen).toEqual(all);
  });

  it("leaves out closed jobs, but still serves them by id", async () => {
    const guest = await newGuest();
    await savePreferences(guest.tokens.accessToken, { roles: ["Staff Nurse"] });
    await matchAllPending();
    const before = (await feed(guest.tokens.accessToken)).items;
    const closing = before.find(({ job }) => job.title === "Staff Nurse 4");
    expect(closing).toBeDefined();

    board = [posting("1"), posting("3", { location: "Da Nang" })];
    await scan();
    const after = await feed(guest.tokens.accessToken);
    expect(after.items.map(({ job }) => job.jobId)).not.toContain(closing?.job.jobId);

    const response = await server.inject({ url: `/api/v1/jobs/${closing?.job.jobId}`, headers: bearer(guest.tokens.accessToken) });
    expect(response.statusCode).toBe(200);
    expect(JobDtoSchema.parse(response.json())).toMatchObject({ title: "Staff Nurse 4", closed: true, source: "greenhouse", externalId: "4" });
  });

  describe("with the user's tracker marks", () => {
    const tracker = () => createPgTrackerRepository(pool);
    const setup = async () => {
      const guest = await newGuest();
      const token = guest.tokens.accessToken;
      await savePreferences(token, { roles: ["Staff Nurse"] });
      await matchAllPending();
      return { guest, token, items: (await feed(token)).items };
    };

    it("a skipped job is not in the feed, and the next job takes its page slot", async () => {
      const { guest, token, items } = await setup();
      expect(items.length).toBeGreaterThanOrEqual(2);
      await tracker().mark(userIdOf(guest), items[0]?.job.jobId as string, "skipped", new Date());
      const ids = items.slice(1).map(({ job }) => job.jobId);
      expect((await feed(token)).items.map(({ job }) => job.jobId)).toEqual(ids);
      const first = await feed(token, "?limit=1");
      expect(first.items.map(({ job }) => job.jobId)).toEqual(ids.slice(0, 1));
    });

    it("a marked job carries trackerStatus, and an unmarked one null", async () => {
      const { guest, token, items } = await setup();
      await tracker().mark(userIdOf(guest), items[0]?.job.jobId as string, "applied", new Date());
      const after = (await feed(token)).items;
      expect(after.map(({ trackerStatus }) => trackerStatus)).toEqual(["applied", ...items.slice(1).map(() => null)]);
    });

    it("totalCount and newCount leave skipped jobs out", async () => {
      const { guest, token, items } = await setup();
      await tracker().mark(userIdOf(guest), items[0]?.job.jobId as string, "skipped", new Date());
      const overview = (await feed(token, "?markSeen=false")).overview;
      expect(overview).toMatchObject({ totalCount: items.length - 1, newCount: items.length - 1 });
    });

    it("a removed mark leaves trackerStatus null and the job in the feed", async () => {
      const { guest, token, items } = await setup();
      const jobId = items[0]?.job.jobId as string;
      await tracker().mark(userIdOf(guest), jobId, "skipped", new Date(1000));
      await tracker().mark(userIdOf(guest), jobId, null, new Date(2000));
      const after = (await feed(token)).items;
      expect(after.map(({ job }) => job.jobId)).toEqual(items.map(({ job }) => job.jobId));
      expect(after[0]?.trackerStatus).toBeNull();
    });
  });

  it("answers 404 for an unknown job and 400 for an id the contract refuses", async () => {
    const { tokens } = await newGuest();
    for (const id of ["00000000-0000-0000-0000-000000000000", "job_01"]) {
      const response = await server.inject({ url: `/api/v1/jobs/${id}`, headers: bearer(tokens.accessToken) });
      expect(response.statusCode).toBe(404);
      expect(response.json().error.code).toBe("NOT_FOUND");
    }
    const bad = await server.inject({ url: "/api/v1/jobs/.hidden", headers: bearer(tokens.accessToken) });
    expect(bad.statusCode).toBe(400);
  });

  it("never shows one user's matches to another, even with their cursor", async () => {
    const owner = await newGuest();
    const other = await newGuest();
    await savePreferences(owner.tokens.accessToken, { roles: ["Staff Nurse"] });
    await matchAllPending();
    const ownerPage = await feed(owner.tokens.accessToken, "?limit=1");
    expect(ownerPage.items).toHaveLength(1);
    expect(ownerPage.nextCursor).not.toBeNull();

    expect((await feed(other.tokens.accessToken)).items).toEqual([]);
    expect((await feed(other.tokens.accessToken, `?cursor=${ownerPage.nextCursor}`)).items).toEqual([]);
  });

  it("keeps at most the cap per user, dropping the lowest scores", async () => {
    const guest = await newGuest();
    await savePreferences(guest.tokens.accessToken, { roles: ["Staff Nurse"] });
    await matchAllPending();
    const [best, ...rest] = (await feed(guest.tokens.accessToken)).items;
    const user = { userId: userIdOf(guest), version: (await store.preferences(userIdOf(guest)))?.version as string };
    const jobId = best?.job.jobId as string;
    await store.writeJobMatches([jobId], [user], [{ ...user, jobId, score: 100, reasons: [{ code: "role", values: ["x"] }] }], 1);
    expect((await feed(guest.tokens.accessToken)).items).toHaveLength(1);
    expect(rest.length).toBeGreaterThan(0);
  });

  it("does not scan the index again for preferences already matched", async () => {
    const guest = await newGuest();
    await savePreferences(guest.tokens.accessToken, { roles: ["Staff Nurse"] });
    await matchAllPending();
    let pages = 0;
    const counting = { ...index, openJobs: (afterId: string | null, limit: number) => (pages++, index.openJobs(afterId, limit)) };
    await matchUser({ index: counting, store }, userIdOf(guest));
    expect(pages).toBe(0);
  });

  it("keeps a match a scan added while a full match was running", async () => {
    const guest = await newGuest();
    await savePreferences(guest.tokens.accessToken, { roles: ["Staff Nurse"] });
    const saved = await store.preferences(userIdOf(guest));
    // A scan matches a new job after the full match read the preferences, and before it writes.
    const [job] = await index.openJobs(null, 1);
    const row = { userId: userIdOf(guest), version: saved?.version as string, jobId: job?.id as string, score: 100, reasons: [{ code: "role" as const, values: ["Staff Nurse"] }] };
    await store.writeJobMatches([row.jobId], [row], [row], 500);
    await store.replaceMatches(userIdOf(guest), saved?.version as string, saved as Read, []);
    expect((await feed(guest.tokens.accessToken)).items.map(({ job: { jobId } }) => jobId)).toEqual([job?.id]);
  });

  it("drops a scan's match made from preferences the user has since changed", async () => {
    const guest = await newGuest();
    await savePreferences(guest.tokens.accessToken, { roles: ["Staff Nurse"] });
    const old = await store.preferences(userIdOf(guest));
    // The scan read the old preferences; the user saves new ones and the full match reads them before the scan writes.
    await savePreferences(guest.tokens.accessToken, { roles: ["Accountant"] });
    const saved = await store.preferences(userIdOf(guest));
    const [job] = await index.openJobs(null, 1);
    const stale = { userId: userIdOf(guest), version: old?.version as string, jobId: job?.id as string, score: 100, reasons: [{ code: "role" as const, values: ["Staff Nurse"] }] };
    await store.writeJobMatches([stale.jobId], [stale], [stale], 500);
    await store.replaceMatches(userIdOf(guest), saved?.version as string, saved as Read, []);
    expect((await feed(guest.tokens.accessToken)).items).toEqual([]);
  });

  it("does not write a full match for preferences replaced meanwhile", async () => {
    const guest = await newGuest();
    await savePreferences(guest.tokens.accessToken, { roles: ["Staff Nurse"] });
    const old = await store.preferences(userIdOf(guest));
    await savePreferences(guest.tokens.accessToken, { roles: ["Accountant"] });
    const [job] = await index.openJobs(null, 1);
    const wrote = await store.replaceMatches(userIdOf(guest), old?.version as string, old as Read, [
      { jobId: job?.id as string, score: 100, reasons: [{ code: "role", values: ["Staff Nurse"] }] }
    ]);
    expect(wrote).toBe(false);
    expect(await feed(guest.tokens.accessToken)).toMatchObject({ items: [], state: "matching" });
    // The full match of the version saved now writes, and says so: that is when the app is told the feed is ready.
    expect(await matchUser({ index, store }, userIdOf(guest))).toBe(true);
    expect(await matchUser({ index, store }, userIdOf(guest))).toBe(false);
  });

  it("matches a scanned job on the next run when matching failed, and only then clears its mark", async () => {
    const guest = await newGuest();
    await savePreferences(guest.tokens.accessToken, { roles: ["Staff Nurse"] });
    await matchAllPending();
    await matchDue();
    board = [posting("1"), posting("3", { location: "Da Nang" }), posting("7")];
    expect(await scan()).toMatchObject({ toMatch: 1 });
    const failing = {
      ...store,
      writeJobMatches: async () => {
        throw new Error("connection lost");
      }
    };
    await expect(matchDueJobs({ index, store: failing })).rejects.toThrow("connection lost");
    expect((await feed(guest.tokens.accessToken)).items.map(({ job }) => job.title)).not.toContain("Staff Nurse 7");

    expect(await matchDue()).toBe(1);
    expect((await feed(guest.tokens.accessToken)).items.map(({ job }) => job.title)).toContain("Staff Nurse 7");
    expect(await matchDue()).toBe(0);
    board = [posting("1"), posting("3", { location: "Da Nang" })];
    await scan();
  });

  it("matches an edited job again, and a reopened one from its new content", async () => {
    const guest = await newGuest();
    await savePreferences(guest.tokens.accessToken, { roles: ["Staff Nurse"], keywordsExclude: ["night"] });
    await matchAllPending();
    await matchDue();
    const titles = async () => (await feed(guest.tokens.accessToken)).items.map(({ job }) => job.title).sort();
    expect(await titles()).toEqual(["Staff Nurse 1", "Staff Nurse 3"]);

    board = [posting("1", { descriptionText: "Night shifts." }), posting("3", { location: "Da Nang" })];
    expect(await scan()).toMatchObject({ toMatch: 1 });
    await matchDue();
    expect(await titles()).toEqual(["Staff Nurse 3"]);

    board = [posting("1"), posting("3", { location: "Da Nang" })];
    await scan();
    await matchDue();
    expect(await titles()).toEqual(["Staff Nurse 1", "Staff Nurse 3"]);

    // Closed while it matched, then back with an excluded word: its old match goes.
    board = [posting("3", { location: "Da Nang" })];
    await scan();
    board = [posting("1", { descriptionText: "Night shifts." }), posting("3", { location: "Da Nang" })];
    await scan();
    await matchDue();
    expect(await titles()).toEqual(["Staff Nurse 3"]);
    board = [posting("1"), posting("3", { location: "Da Nang" })];
    await scan();
    await matchDue();
  });

  it("leaves a job edited during a full match to job matching", async () => {
    const guest = await newGuest();
    await savePreferences(guest.tokens.accessToken, { roles: ["Staff Nurse"], keywordsExclude: ["night"] });
    await matchAllPending();
    await matchDue();
    const titles = async () => (await feed(guest.tokens.accessToken)).items.map(({ job }) => job.title).sort();
    expect(await titles()).toEqual(["Staff Nurse 1", "Staff Nurse 3"]);

    await savePreferences(guest.tokens.accessToken, { roles: ["Staff Nurse"], keywordsExclude: ["night", "nights"] });
    // The full match reads job 1 as it was; a scan then edits it so it no longer matches, and job matching removes it.
    let raced = false;
    const racing = {
      ...index,
      async openJobs(afterId: string | null, limit: number) {
        const jobs = await index.openJobs(afterId, limit);
        if (!raced) {
          raced = true;
          board = [posting("1", { descriptionText: "Night shifts." }), posting("3", { location: "Da Nang" })];
          await scan();
          expect(await matchDue()).toBe(1);
          expect(await titles()).toEqual(["Staff Nurse 3"]);
        }
        return jobs;
      }
    };
    await matchUser({ index: racing, store }, userIdOf(guest));
    expect(await titles()).toEqual(["Staff Nurse 3"]);
    board = [posting("1"), posting("3", { location: "Da Nang" })];
    await scan();
    await matchDue();
  });

  it("leaves a job a full match read as not matching, and an edit made match, to job matching", async () => {
    const guest = await newGuest();
    await savePreferences(guest.tokens.accessToken, { roles: ["Staff Nurse"] });
    await matchAllPending();
    board = [posting("1", { descriptionText: "Night shifts." }), posting("3", { location: "Da Nang" })];
    await scan();
    await matchDue();
    const titles = async () => (await feed(guest.tokens.accessToken)).items.map(({ job }) => job.title).sort();
    expect(await titles()).toEqual(["Staff Nurse 1", "Staff Nurse 3"]);

    await savePreferences(guest.tokens.accessToken, { roles: ["Staff Nurse"], keywordsExclude: ["night"] });
    // The full match reads job 1 as "Night shifts."; a scan then edits it back, and job matching keeps the match.
    let raced = false;
    const racing = {
      ...index,
      async openJobs(afterId: string | null, limit: number) {
        const jobs = await index.openJobs(afterId, limit);
        if (!raced) {
          raced = true;
          board = [posting("1"), posting("3", { location: "Da Nang" })];
          await scan();
          await matchDue();
        }
        return jobs;
      }
    };
    await matchUser({ index: racing, store }, userIdOf(guest));
    expect(await titles()).toEqual(["Staff Nurse 1", "Staff Nurse 3"]);
  });

  it("leaves a job to job matching when the scan that edited it commits after a full match read it", async () => {
    const guest = await newGuest();
    await savePreferences(guest.tokens.accessToken, { roles: ["Staff Nurse"], keywordsExclude: ["night"] });
    await matchAllPending();
    await matchDue();
    const titles = async () => (await feed(guest.tokens.accessToken)).items.map(({ job }) => job.title).sort();
    expect(await titles()).toEqual(["Staff Nurse 1", "Staff Nurse 3"]);

    // A long scan transaction edits job 1 before the full match reads anything, and commits after it read the jobs.
    const scanning = await pool.connect();
    try {
      await scanning.query("BEGIN");
      await scanning.query(
        `UPDATE jobs SET description_text = 'Night shifts.', match_due_at = now(), changed_xid = pg_current_xact_id() WHERE external_id = '1'`
      );
      await savePreferences(guest.tokens.accessToken, { roles: ["Staff Nurse"], keywordsExclude: ["night", "nights"] });
      let raced = false;
      const racing = {
        ...index,
        async openJobs(afterId: string | null, limit: number) {
          const jobs = await index.openJobs(afterId, limit);
          if (!raced) {
            raced = true;
            await scanning.query("COMMIT");
            expect(await matchDue()).toBe(1);
            expect(await titles()).toEqual(["Staff Nurse 3"]);
          }
          return jobs;
        }
      };
      await matchUser({ index: racing, store }, userIdOf(guest));
    } finally {
      scanning.release();
    }
    expect(await titles()).toEqual(["Staff Nurse 3"]);
    board = [posting("1"), posting("3", { location: "Da Nang" })];
    await scan();
    await matchDue();
  });

  it("still matches jobs whose change marker a restore carried over, even once the counter passes it mid-match", async () => {
    // A logical restore keeps each job's transaction id while the new cluster's counter starts lower.
    await pool.query("UPDATE jobs SET changed_xid = (pg_snapshot_xmax(pg_current_snapshot())::text::bigint + 5)::text::xid8");
    // The worker clears such markers when it starts, before any matching.
    await index.forgetRestoredChanges();
    const guest = await newGuest();
    await savePreferences(guest.tokens.accessToken, { roles: ["Staff Nurse"] });
    let raced = false;
    const racing = {
      ...index,
      async openJobs(afterId: string | null, limit: number) {
        if (!raced) {
          raced = true;
          // The counter passes the restored ids while the full match runs.
          for (let i = 0; i < 10; i++) await pool.query("SELECT pg_current_xact_id()");
        }
        return index.openJobs(afterId, limit);
      }
    };
    await matchUser({ index: racing, store }, userIdOf(guest));
    expect((await feed(guest.tokens.accessToken)).items.map(({ job }) => job.title).sort()).toEqual(["Staff Nurse 1", "Staff Nurse 3"]);
  });

  it("does not let job matching write from preferences a save is replacing", async () => {
    const guest = await newGuest();
    await savePreferences(guest.tokens.accessToken, { roles: ["Staff Nurse"] });
    const user = { userId: userIdOf(guest), version: (await store.preferences(userIdOf(guest)))?.version as string };
    const [job] = await index.openJobs(null, 1);
    const row = { ...user, jobId: job?.id as string, score: 100, reasons: [{ code: "role" as const, values: ["Staff Nurse"] }] };
    // A save is under way: its transaction has changed the preferences but not committed.
    const saving = await pool.connect();
    try {
      await saving.query("BEGIN");
      await saving.query("UPDATE preferences SET data = data || '{\"keywordsExclude\":[\"nurse\"]}', updated_at = now() WHERE user_id = $1", [user.userId]);
      const writing = store.writeJobMatches([row.jobId], [user], [row], 500);
      await new Promise((resolve) => setTimeout(resolve, 200));
      await saving.query("COMMIT");
      await writing;
    } finally {
      saving.release();
    }
    const { rows } = await pool.query("SELECT 1 FROM feed_matches WHERE user_id = $1", [user.userId]);
    expect(rows).toHaveLength(0);
  });

  it("breaks score ties by the newest job, in the feed order and at the cap", async () => {
    const guest = await newGuest();
    await savePreferences(guest.tokens.accessToken, { roles: ["Staff Nurse"] });
    await matchAllPending();
    const titles = async () => (await feed(guest.tokens.accessToken)).items.map(({ job }) => job.title);
    const age = (externalId: string, days: number) =>
      pool.query("UPDATE jobs SET first_seen_at = now() - make_interval(days => $2) WHERE external_id = $1", [externalId, days]);
    await age("1", 30);
    await age("3", 0);
    expect(await titles()).toEqual(["Staff Nurse 3", "Staff Nurse 1"]);
    await age("3", 60);
    expect(await titles()).toEqual(["Staff Nurse 1", "Staff Nurse 3"]);

    // At the cap, the newer of two equal scores stays.
    const user = { userId: userIdOf(guest), version: (await store.preferences(userIdOf(guest)))?.version as string };
    const rows = (await feed(guest.tokens.accessToken)).items.map(({ job }) => ({
      ...user,
      jobId: job.jobId,
      score: 100,
      reasons: [{ code: "role" as const, values: ["Staff Nurse"] }]
    }));
    await store.writeJobMatches(rows.map(({ jobId }) => jobId), [user], rows, 1);
    expect(await titles()).toEqual(["Staff Nurse 1"]);
  });

  it("drops a merged guest's matches and matches the member again", async () => {
    const guest = await newGuest();
    await savePreferences(guest.tokens.accessToken, { roles: ["Staff Nurse"] });
    await matchAllPending();
    const signIn = await server.inject({
      method: "POST",
      url: "/api/v1/auth/sso",
      payload: { idToken: "id-feed-member", guestRefreshToken: guest.tokens.refreshToken }
    });
    const member = SsoResponseDtoSchema.parse(signIn.json());
    expect(member.guestMerged).toBe(true);
    const { rows } = await pool.query("SELECT count(*)::int AS n FROM feed_matches WHERE user_id = $1", [userIdOf(guest)]);
    expect(rows[0].n).toBe(0);

    expect((await feed(member.tokens.accessToken)).state).toBe("matching");
    await matchAllPending();
    const page = await feed(member.tokens.accessToken);
    expect(page.state).toBe("ready");
    expect(page.items.length).toBeGreaterThan(0);
  });

  it("closes the jobs of a company whose source is switched off, such as a development-only source in production", async () => {
    board = [posting("off-1")];
    await scan();
    const open = async () => (await index.openJobs(null, 1000)).map((job) => job.title);
    expect(await open()).toContain("Staff Nurse off-1");
    expect(await scanCompany({ index, store, sources: {} }, companyId, new AbortController().signal)).toMatchObject({ seen: 0 });
    expect(await open()).not.toContain("Staff Nurse off-1");
  });

  const notify = async () => {
    const queued: { userId: string; count: number }[] = [];
    await notifyNewMatches(store, async (userId, count) => {
      queued.push({ userId, count });
    });
    return queued;
  };

  it("alerts new matches: the unseen total, only when something arrived since the last alert, only for users with a device", async () => {
    const midwife = (id: string, change: Partial<SourcedJob> = {}) => posting(`mw-${id}`, { title: `Midwife ${id}`, ...change });
    const alertsFor = async (userId: UserId) => (await notify()).filter((alert) => alert.userId === userId);
    board = [midwife("1"), midwife("2"), midwife("3")];
    await scan();
    await matchDue();
    const guest = await newGuest();
    const user = userIdOf(guest);
    const silent = await newGuest();
    await savePreferences(guest.tokens.accessToken, { roles: ["Midwife"] });
    await savePreferences(silent.tokens.accessToken, { roles: ["Midwife"] });
    await matchAllPending();
    await createPgDeviceRepository(pool).upsert(user, "phone", "alert-token", 10);

    // Three unseen: one alert, then none until something new arrives.
    expect(await alertsFor(user)).toEqual([{ userId: user, count: 3 }]);
    expect(await alertsFor(user)).toEqual([]);
    // No device, no alert.
    expect(await alertsFor(userIdOf(silent))).toEqual([]);

    // Two more, the first alert ignored: the next says the unseen total, as the feed's newCount does.
    board = [midwife("1"), midwife("2"), midwife("3"), midwife("4"), midwife("5")];
    await scan();
    await matchDue();
    const [alert] = await alertsFor(user);
    expect(alert).toEqual({ userId: user, count: 5 });
    expect((await feed(guest.tokens.accessToken)).overview?.newCount).toBe(5);

    // Seen, and nothing new since: no alert, though the scan ran.
    await feed(guest.tokens.accessToken, "?markSeen=true");
    await scan();
    await matchDue();
    expect(await alertsFor(user)).toEqual([]);

    // A closed job is not counted.
    board = [midwife("1"), midwife("2"), midwife("3"), midwife("4"), midwife("6"), midwife("7")];
    await scan();
    await matchDue();
    expect(await alertsFor(user)).toEqual([{ userId: user, count: 2 }]);
    board = [midwife("1"), midwife("2"), midwife("3"), midwife("4"), midwife("6"), midwife("8")];
    await scan();
    await matchDue();
    expect(await alertsFor(user)).toEqual([{ userId: user, count: 2 }]);
  });

  it("does not alert for jobs the user skipped, as the feed's newCount leaves them out", async () => {
    board = [posting("sk-1", { title: "Midwife sk-1" }), posting("sk-2", { title: "Midwife sk-2" })];
    await scan();
    await matchDue();
    const guest = await newGuest();
    const user = userIdOf(guest);
    await savePreferences(guest.tokens.accessToken, { roles: ["Midwife"] });
    await matchAllPending();
    await createPgDeviceRepository(pool).upsert(user, "phone", "skip-alert-token", 10);
    const { items } = await feed(guest.tokens.accessToken);
    expect(items.length).toBeGreaterThan(0);
    for (const { job } of items) await createPgTrackerRepository(pool).mark(user, job.jobId, "skipped", new Date());
    expect((await feed(guest.tokens.accessToken, "?markSeen=false")).overview?.newCount).toBe(0);
    expect((await notify()).filter((alert) => alert.userId === user)).toEqual([]);
  });

  it("a notify run that fails part-way alerts every due user when it is retried", async () => {
    board = [posting("dl-1", { title: "Doula 1" })];
    await scan();
    await matchDue();
    const guests = [await newGuest(), await newGuest()];
    for (const [i, guest] of guests.entries()) {
      await savePreferences(guest.tokens.accessToken, { roles: ["Doula"] });
      await createPgDeviceRepository(pool).upsert(userIdOf(guest), "phone", `doula-token-${i}`, 10);
    }
    await matchAllPending();
    const users = guests.map(userIdOf);
    const queued: string[] = [];
    let calls = 0;
    const queueAlert = async (userId: UserId) => {
      if (++calls === 1) throw new Error("queue down");
      queued.push(userId);
    };
    await expect(notifyNewMatches(store, queueAlert)).rejects.toThrow("queue down");
    await notifyNewMatches(store, queueAlert);
    expect(queued.filter((userId) => users.includes(userId as UserId)).sort()).toEqual([...users].sort());
  });

  it("tells the app its feed is ready once the version the job was queued for is matched, on a retry too", async () => {
    board = [posting("dl-2", { title: "Doula 2" })];
    await scan();
    await matchDue();
    const guest = await newGuest();
    await savePreferences(guest.tokens.accessToken, { roles: ["Doula"] });
    const user = userIdOf(guest);
    const saved = await store.preferences(user);
    const told: string[] = [];
    let calls = 0;
    const tell = async (version: string) => {
      if (++calls === 1) throw new Error("queue down");
      told.push(version);
    };
    await expect(matchUserAndTell({ index, store }, user, tell)).rejects.toThrow("queue down");
    await matchUserAndTell({ index, store }, user, tell);
    expect(told).toEqual([saved?.version]);
  });

  it("tells the app about a second save in the same minute, whose own job the queue dropped", async () => {
    const guest = await newGuest();
    const user = userIdOf(guest);
    // Both saves before the first save's job runs: the second save's job shares its key and is dropped.
    await savePreferences(guest.tokens.accessToken, { roles: ["Doula"] });
    await savePreferences(guest.tokens.accessToken, { roles: ["Doula", "Midwife"] });
    const latest = (await store.preferences(user))?.version;
    const told: string[] = [];
    await matchUserAndTell({ index, store }, user, async (version) => {
      told.push(version);
    });
    expect(told).toEqual([latest]);
    // Nothing is left for the sweep: this job was the only chance to tell.
    expect((await store.pendingUsers(100)).map(({ userId }) => userId)).not.toContain(user);
  });

  it("stores titles and locations tidied, whatever the board wrote", async () => {
    board = [posting("tidy-1", { title: "JUNIOR AI ENGINEER", location: "Da Nang, Da Nang, Vietnam" })];
    await scan();
    const stored = (await index.openJobs(null, 1000)).find((job) => job.title.startsWith("Junior"));
    expect(stored).toMatchObject({ title: "Junior AI Engineer", location: "Da Nang, Vietnam" });
  });
});
