# Tracker Backend Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Store each user's job marks on the server with "last change by the user wins", list them, leave skipped jobs out of the feed, and move a guest's marks at sign-in.

**Architecture:** A `tracker_entries` table keyed by `(user_id, job_id)`, written by one conditional upsert; a removal is a tombstone (`status NULL`). A `TrackerRepository` port with a PostgreSQL adapter, three routes in their own file, a left join in the feed reader, and one more guest merge step.

**Tech Stack:** TypeScript, Fastify 5, PostgreSQL (`pg`), node-pg-migrate SQL migrations, zod contract in `@jobflow/contract`, vitest against real PostgreSQL.

**Spec:** `docs/superpowers/specs/2026-12-21-tracker-design.md`. The Android plan is `docs/superpowers/plans/2026-12-21-tracker-android.md` and lands after this one.

## Global Constraints

- Tier L (`docs/workflow/backend-delivery.md`): issue labelled `backend` and `tier:L`, branch `feature/tracker-backend` from up-to-date `main` in its own worktree, full `review-change` before the PR.
- Statuses: exactly `applied`, `interview`, `rejected`, `skipped`; `NULL` in the table means removed.
- Newer wins by the user's `updatedAt`, stored as `LEAST(updatedAt, now())`; strict `<`, so on a tie the stored row stays.
- Every route authed, user id only from `request.auth.userId`.
- Core reaches PostgreSQL only through the port (`backend/src/core/ports.ts`).
- Conventional Commits, no co-author or tool trailer.
- Tests need `docker compose up -d postgres`.

## Review Focus

1. **An older mark arriving after a newer removal** must not bring the mark back → test in Task 2 (`an older mark after a newer removal stays removed`).
2. **A device clock far in the future** must not win forever → Task 2 (`a future updatedAt is stored as now`).
3. **Same `updatedAt` from two devices** → Task 2 (`a tie keeps the stored mark`).
4. **A non-uuid or unknown job id** must answer 404, never a 500 from a cast → Task 3 (`PUT and DELETE answer 404 for an unknown or malformed job id`).
5. **One user listing another's marks** → Task 3 (`another user's marks are not listed`).

---

### Task 1: Contract

**Files:**
- Modify: `packages/contract/src/tracker.ts`, `packages/contract/src/operations.ts:305-332`, `packages/contract/src/openapi.ts:101`
- Modify: `contracts/examples/requests/tracker-update.json`
- Generated: `contracts/openapi.json` (by `npm run gen`, never by hand)
- Test: `packages/contract/test/contract.test.ts`

**Interfaces:**
- Produces: `TrackerUpdateRequestSchema = { status: TrackerStatus, updatedAt: Timestamp }`; `QueryParam.required?: boolean`; `deleteTracker` query `updatedAt` (required, `format: date-time`); `putTracker` responses `200` (entry) and `204` ("The stored mark is a newer removal").

- [ ] **Step 1:** In `contract.test.ts` add `it("putTracker and deleteTracker carry the user's change time")`: assert the `putTracker` request schema rejects `{ status: "applied" }` and accepts `{ status: "applied", updatedAt: "2026-12-21T08:00:00.000Z" }`; assert the generated document's `deleteTracker` has query `updatedAt` with `required: true`; assert `putTracker` documents `204`.
- [ ] **Step 2:** Run `npm test -w @jobflow/contract`. Expected: the new test FAILS.
- [ ] **Step 3:** Add `updatedAt: TimestampSchema` to `TrackerUpdateRequestSchema`; add `required?: boolean` to `QueryParam` and emit `required: required ?? false` in `openapi.ts`; add the `updatedAt` query to `deleteTracker` and `204: empty(...)` to `putTracker`; summaries say the newer change by the user wins. Add `"updatedAt"` to the request example.
- [ ] **Step 4:** Run `npm run gen -w @jobflow/contract`, then `npm test -w @jobflow/contract`. Expected: PASS.
- [ ] **Step 5:** Commit `feat(contract): send when the user changed a tracker mark`.

### Task 2: Table and repository

**Files:**
- Create: `backend/migrations/0008_tracker_entries.sql`, `backend/src/adapters/pg-tracker-repository.ts`, `backend/test/tracker.test.ts`
- Modify: `backend/src/core/ports.ts` (new port)

**Interfaces:**
- Produces, in `ports.ts`:

```ts
export type TrackerStatus = "applied" | "interview" | "rejected" | "skipped";
export interface TrackerRow { readonly job: JobSummary; readonly status: TrackerStatus; readonly updatedAt: Date }
export interface TrackerCursor { readonly updatedAtMicros: string; readonly jobId: string }
export interface TrackerRepository {
  /** Stores the mark if newer. Returns the stored row, null if it is a removal, undefined if the job does not exist. */
  mark(userId: UserId, jobId: string, status: TrackerStatus | null, updatedAt: Date): Promise<TrackerRow | null | undefined>;
  /** Marked jobs, newest change first, after `after`; removals left out. */
  page(userId: UserId, after: TrackerCursor | null, limit: number): Promise<(TrackerRow & { cursor: TrackerCursor })[]>;
}
```
  (`JobSummary` is whatever `pg-feed-reader.ts`'s `toSummary` returns; export and reuse it, do not copy it.)
- Produces: `mergeGuestTracker: GuestMergeStep` exported from `pg-tracker-repository.ts` (used in Task 5).

- [ ] **Step 1:** Write `tracker.test.ts` (real PostgreSQL, app role, as `devices.test.ts` sets up) with repository tests:
  - `stores a mark and returns it`
  - `a newer mark replaces an older one` and `an older mark does not replace a newer one` (returns the stored newer row)
  - `a tie keeps the stored mark`
  - `a future updatedAt is stored as now` (send now + 1 day; stored `updatedAt` ≤ the DB's now)
  - `a removal returns null and leaves the row out of page`
  - `an older mark after a newer removal stays removed` (returns null)
  - `returns undefined for an unknown or non-uuid job id`
  - `page orders by updatedAt then job id, descending, and continues after the cursor`
- [ ] **Step 2:** Run `npm test -w @jobflow/backend -- tracker`. Expected: FAIL (module missing).
- [ ] **Step 3:** Migration: table `tracker_entries (user_id uuid REFERENCES users ON DELETE CASCADE, job_id uuid REFERENCES jobs ON DELETE CASCADE, status text CHECK (status IN (...)), updated_at timestamptz NOT NULL, PRIMARY KEY (user_id, job_id))`; partial index `(user_id, updated_at DESC, job_id DESC) WHERE status IS NOT NULL`; `GRANT SELECT, INSERT, UPDATE, DELETE ... TO jobflow_app`; a Down section, as `0007_push.sql`.
- [ ] **Step 4:** Implement `createPgTrackerRepository(pool)`. `mark`: reject a non-uuid id as in `pg-feed-reader.ts`'s `job()`; run the spec's upsert with `LEAST($4, now())` and `WHERE tracker_entries.updated_at < excluded.updated_at`; a foreign-key violation on `job_id` (code `23503`) means undefined; then read the row back. Cursor microseconds as in the feed reader.
- [ ] **Step 5:** Run the tests. Expected: PASS.
- [ ] **Step 6:** Commit `feat(backend): store tracker marks, the user's newest change winning`.

### Task 3: Routes

**Files:**
- Create: `backend/src/http/routes/tracker.ts`
- Modify: `backend/src/server.ts` (`ServerDeps.tracker`, register), `backend/src/main.ts`, `backend/test/support/server.ts`, and every test that builds `ServerDeps` by hand: `auth-routes`, `db-roles`, `devices`, `feed`, `me`, `preferences` tests
- Test: `backend/test/tracker.test.ts`

**Interfaces:**
- Consumes: `TrackerRepository` (Task 2), contract schemas (Task 1).
- Produces: `registerTrackerRoutes(scope: FastifyInstance, tracker: TrackerRepository): void`.

- [ ] **Step 1:** Add route tests:
  - `PUT, DELETE and GET answer 401 without a token`
  - `PUT stores a mark and answers 200 with TrackerEntryDto`
  - `PUT answers 200 with the stored newer mark when the request is older`
  - `PUT answers 204 when the stored mark is a newer removal`
  - `DELETE answers 204 and the job leaves GET /tracker`
  - `PUT and DELETE answer 404 for an unknown or malformed job id`
  - `PUT answers 400 without updatedAt`; `DELETE answers 400 without updatedAt`
  - `GET /tracker pages with nextCursor` and `answers 400 for a bad cursor`
  - `another user's marks are not listed`
  Every response body parses with the contract schema.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement the routes as `devices.ts` and `feed.ts` do: `parseRequest` for params, body and query; `stored(request, "tracker", …)`; `ApiError(404, "NOT_FOUND", "Not found.")` for undefined; cursor as hex JSON `[updatedAtMicros, jobId]` like the feed's; default limit 20, max 100; `TrackerEntryDtoSchema.parse` / `TrackerPageDtoSchema.parse` on the way out. Add `tracker` to `ServerDeps` and every caller listed above.
- [ ] **Step 4:** Run `npm test -w @jobflow/backend` and `npm run build -w @jobflow/backend`. Expected: PASS, including the default-deny route check.
- [ ] **Step 5:** Commit `feat(backend): mark, unmark and list tracked jobs`.

### Task 4: Feed leaves skipped jobs out and shows the mark

**Files:**
- Modify: `backend/src/adapters/pg-feed-reader.ts` (`page`, `status`), `backend/src/core/ports.ts` (`FeedRow.trackerStatus`), `backend/src/http/routes/feed.ts` (`toItem`)
- Test: `backend/test/feed.test.ts`

**Interfaces:**
- Consumes: `tracker_entries` (Task 2).
- Produces: `FeedRow.trackerStatus: TrackerStatus | null`.

- [ ] **Step 1:** Add tests: `a skipped job is not in the feed` (and the next job takes its page slot); `a marked job carries trackerStatus`; `totalCount and newCount leave skipped jobs out`; `a removed mark leaves trackerStatus null`.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** In both queries `LEFT JOIN tracker_entries t ON t.user_id = m.user_id AND t.job_id = m.job_id` and add `AND t.status IS DISTINCT FROM 'skipped'`; select `t.status` into `trackerStatus`; `toItem` uses it and its "Phase 3" comment keeps only evaluations. `newMatchAlerts` stays as it is (spec).
- [ ] **Step 4:** Run `npm test -w @jobflow/backend`. Expected: PASS.
- [ ] **Step 5:** Commit `feat(backend): leave skipped jobs out of the feed and show each job's mark`.

### Task 5: Guest merge

**Files:**
- Modify: `backend/src/adapters/pg-tracker-repository.ts` (`mergeGuestTracker`), `backend/src/adapters/pg-user-repository.ts` (`GUEST_MERGE_STEPS`, and its comment's "planned" tracker rule)
- Test: `backend/test/auth-routes.test.ts` (where the other merge steps are tested)

- [ ] **Step 1:** Add tests: `a guest's marks move to the member at sign-in`; `for the same job the newer mark wins, a newer guest removal included`; `the guest's rows are gone after the merge`.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** `mergeGuestTracker(client, guestId, memberId)`: one `INSERT … SELECT … FROM tracker_entries WHERE user_id = guest ON CONFLICT … DO UPDATE … WHERE tracker_entries.updated_at < excluded.updated_at`, then `DELETE` the guest's rows. Append it to `GUEST_MERGE_STEPS`.
- [ ] **Step 4:** Run `npm test -w @jobflow/backend`. Expected: PASS.
- [ ] **Step 5:** Commit `feat(backend): move a guest's tracker marks into their account`.

### Task 6: Docs, smoke run, review, PR

- [ ] **Step 1:** Update `docs/project-roadmap.md` (Phase 2: tracker backend done, plus the Android items already shipped: onboarding, feed, push, job detail), `docs/system-architecture.md` if it lists tables, and the comment in `pg-user-repository.ts`.
- [ ] **Step 2:** Smoke: `docker compose up -d --build api worker`; in Swagger (`/docs`) get a guest token, `PUT` a mark on a job from `/feed`, `GET /tracker`, then `GET /feed` after marking it `skipped`. Expected: the job is listed, then gone from the feed.
- [ ] **Step 3:** Run the `review-change` skill at tier L; fix and re-run as it says.
- [ ] **Step 4:** Open the PR with the template, linking the issue; wait for CI.
