# Tracker: mark jobs, sync across devices, filter and sort

Status: approved by the owner, 2026-12-21. Builds the "Theo dõi" part of the UX
design (`2026-10-30-jobflow-ux-design.md`, "Theo dõi") and step 5 "Track" of the
hosted product design (`2026-11-02-jobflow-hosted-product-design.md`), phase 2.

## Intent

A user finds a job in the app, then has to remember elsewhere that they applied,
are interviewing, or were turned down. The tracker keeps that in the app:

- It closes the loop: feed → job → track. Without it the app is a list to read.
- It gives a reason to come back: to update where each application stands.
- Skipping a job takes it out of the feed, so the feed holds only what is still open
  to the user.
- Later, skipped and applied jobs are signals for matching and AI (not in this work).

The owner also wants the Android side built the way a senior engineer would: an
offline-first write path through Room and WorkManager, with the reasoning written
down.

## Goals

- From the job detail, the user marks a job `applied`, `interview`, `rejected` or
  `skipped`, or removes the mark. The change shows at once, offline included.
- Marks are stored per account on the server, so they follow the user to another
  device and survive a reinstall.
- When the same job is changed on two devices, **the change the user made last
  wins**, even if it reaches the server later.
- A tab lists marked jobs, filtered by status and sorted by when the mark last
  changed.
- A guest's marks follow them into their account at sign-in.
- Skipped jobs leave the feed.

## Non-goals

- The full three-tab layout of the UX design (Job, Theo dõi, Hồ sơ). This work
  replaces the placeholder Home tab only; Inputs and Settings stay.
- Notes, reminders or dates per application.
- Any other filter or sort (company, salary, date posted).
- Using marks in matching or AI.

## Anti-goals

- A mark the user made silently comes back, changes, or disappears.
- An older change on one device overwrites a newer one from another.
- One user's marks are ever shown to, or sent for, another user on the same phone.

## Decisions

### Owner's, in this conversation

- **Conflict rule: last change by the user wins**, measured by when the user made
  it, not when it reached the server. The owner's example: a change made offline on
  Monday, sent on Wednesday, must lose to one made on Tuesday on another device.
- **The time the user changed it travels as `updatedAt`**, the field the contract
  already has. No separate `changedAt`. The server stores it in its one
  `updated_at` column.
- **The app needs no version counter.** `updatedAt` also tells the app whether the
  user changed a row again while it was being sent.
- **Screen:** status filter as chips above the list; sort in a floating bottom sheet.
- **Sort:** by when the mark last changed, newest first (default) or oldest first.
- Floating bottom sheet is the owner's preferred style.
- **The backend is the one source of truth for what the feed holds**: it leaves
  skipped jobs out, and its counts and order stand. The app only shows ahead its own
  change not yet sent (optimistic update): a job the user just skipped is hidden at
  once, and a new status shows at once, offline included.
- **Every change is written to Room first, online or not**, and the worker always
  sends it. Room is the optimistic update: there is no second, in-memory path.

### Already decided in the UX design

- The tracker is its own tab, "Theo dõi". Status is set from the job detail's round
  button. Skipped jobs leave the feed. No "save for later" status.

## Approaches considered (screen)

| | Status filter | Sort | Trade-off |
| --- | --- | --- | --- |
| **A (picked)** | chips above the list | floating sheet behind a sort icon | filter is one tap and always visible; the sheet holds two choices only |
| B | in one floating sheet behind "Lọc" | same sheet | tidiest screen, room for more filters; 2–3 taps per status change, needs a summary pill |
| C | chips | a toggle icon, no sheet | least code; the floating style appears only on the job detail |

The owner picked A: status is what users change most, and the sort sheet uses the
same floating sheet as the job detail's status sheet, so the style stays consistent.

## Contract

Changes to `packages/contract` (the backend is not built, so nothing ships yet):

- `TrackerUpdateRequest`: `{ status, updatedAt }`. `updatedAt` is when the user made
  the change on the device.
- `PUT /api/v1/jobs/{jobId}/tracker`: stores the mark if it is newer than the one
  stored. Returns the stored entry (200), which may be another device's; or 204 when
  the stored winner is a newer removal, since `TrackerEntryDto.status` cannot be
  null (builder check; my call). 404 if the job does not exist.
- `DELETE /api/v1/jobs/{jobId}/tracker?updatedAt=…`: removes the mark if the removal
  is newer than the stored mark. 204 either way; 404 if the job does not exist.
- `GET /api/v1/tracker`: marked jobs, most recently changed first, paged as today.
  Removed marks are not listed.
- Feed items already carry `trackerStatus`; the server now fills it, and leaves
  skipped jobs out.
- Examples and the generated OpenAPI are updated with these.

## Backend

### Table `tracker_entries` (migration `0008_tracker.sql`)

| Column | Notes |
| --- | --- |
| `user_id` | references `users`, deleted with the user |
| `job_id` | references the job index |
| `status` | `applied`, `interview`, `rejected`, `skipped`, or `NULL` for a removed mark |
| `updated_at` | when the user made the change, as the app sent it, capped at the server's now |

Primary key `(user_id, job_id)`. An index on `(user_id, updated_at DESC, job_id)`
where `status IS NOT NULL` serves the list and its cursor.

### Write rule

One statement per write, inside the request:

```sql
INSERT INTO tracker_entries (user_id, job_id, status, updated_at)
VALUES ($1, $2, $3, LEAST($4, now()))
ON CONFLICT (user_id, job_id) DO UPDATE
  SET status = excluded.status, updated_at = excluded.updated_at
  WHERE tracker_entries.updated_at < excluded.updated_at;
```

- `LEAST(…, now())`: a device clock set in the future cannot win forever. A clock
  set in the past only makes that device lose.
- Strict `<`: on an exact tie the stored mark stays.
- A removal is the same statement with `status = NULL` (a tombstone). Deleting the
  row instead would let an older mark that arrives later come back.
- `PUT` then reads the row and returns it.

### Reads

- `GET /tracker`: rows of the caller with `status IS NOT NULL`, joined to the job
  summary, ordered `updated_at DESC, job_id`, keyset cursor on those two.
- Feed: left join `tracker_entries` to fill `trackerStatus`; leave out `skipped` rows.
  The matcher does not change: skipped jobs keep their place among the user's 500
  stored matches. shortcut: a user with more than 500 matches who skips many sees
  fewer than 500; make the matcher leave skipped jobs out if that ever shows. The
  new-jobs alert leaves skipped jobs out too, so its count equals the feed's
  `newCount`. A skipped job can still be newer than the user's last look at the feed:
  a refresh brings it in without a new look (owner, 2026-12-21, after review). The
  overview counts (`newCount`, `totalCount`) leave skipped jobs out too, so the
  numbers match the list (builder's call; see below).

### Guest merge

A new step in `GUEST_MERGE_STEPS` (`backend/src/adapters/pg-user-repository.ts`),
inside the merge's transaction: copy the guest's rows to the member with the same
newer-wins rule (tombstones included), then delete the guest's rows.

### Security and limits

- Every route is authed and scoped to the caller's user id; a job id from the path
  is never trusted beyond "does this job exist".
- Writes use the existing per-user rate limit class for writes.
- `updatedAt` is validated as a timestamp by the contract schema.

## Android

### Layers

```
Theo dõi tab, Job detail, Feed
   │ read Flow                 │ intents
   ▼                           ▼
ViewModels ───────────► TrackerRepository (domain interface, data impl)
                           │ write at once     │ enqueue
                           ▼                   ▼
                      Room: tracker ◄── TrackerSyncWorker ──► JobFlowApi
```

Room is the only source the UI reads. The API is reached only by the worker.

### Room

Table names follow the backend's convention, plural snake_case, so one name means
the same thing on both sides. The existing tables are renamed with it: `job` →
`jobs`, `feed_item` → `feed_matches`; `feed_overview` stays, as one row per user
with no backend table of its own (like `feed_state`). Columns stay camelCase, the
Kotlin and contract names. The database already drops and rebuilds its tables on a
version change (`fallbackToDestructiveMigration`): it is a cache, so no migration is
written, and a mark not yet sent at an app update is lost like at a sign-out.

New table `tracker_entries`, schema version 4:

| Column | Notes |
| --- | --- |
| `ownerUserId`, `jobId` | primary key, like `feed_matches` |
| `status` | wire value, or `null` for "removal waiting to be sent" |
| `updatedAt` | when the user made the change (epoch millis) |
| `dirty` | not yet accepted by the server |

- Job summaries stay in the existing `jobs` table. `FeedDao.deleteUnusedJobs` must
  also keep jobs that a `tracker_entries` row references, or tracker rows lose their
  job when the feed changes.
- The feed's query left-joins `tracker_entries` for the same owner: a local status
  overrides the server's `trackerStatus`, and `skipped` rows are left out. A skip
  therefore leaves the feed at once, before any sync.
- The tracker list reads rows with a non-null status, joined to `job`, filtered by
  status when one is picked, ordered by `updatedAt` in the chosen direction. Filter
  and sort run in Room, so they work offline and the API needs no parameters.

### Write path

`TrackerRepository.mark(jobId, status?)`:

1. In one transaction: upsert the row with the new status, `updatedAt = now`,
   `dirty = true`. The UI updates from Room.
2. Enqueue `TrackerSyncWorker`.

### `TrackerSyncWorker`

- Unique work `tracker-sync`, **`ExistingWorkPolicy.APPEND_OR_REPLACE`**: a mark
  made while a run is in progress queues one more run after it, so it is never
  dropped (`KEEP` would drop it once the run has read its rows) and a running send is
  never cancelled (`REPLACE`, which the other two workers use, could starve under
  repeated taps).
- Constraint: network connected. Backoff: exponential from 30 s, as the other
  workers. Not expedited: a mark can wait.
- Each run:
  1. **Push.** For each dirty row of the signed-in owner: `PUT` with
     `{status, updatedAt}`, or `DELETE` with `updatedAt` for a null status. On
     success, in one transaction and only if the row's `updatedAt` still equals the
     value sent: clear `dirty`; for a removal, or a `PUT` answered 204, delete the row;
     for a `PUT` answered 200 write the returned entry (another device's mark may
     have won).
  2. **Pull.** Read every page of `GET /tracker` and, in one transaction, upsert the
     rows that are not dirty and delete non-dirty rows the server no longer lists.
     Dirty rows are never overwritten.
  3. Return `success`.
- Errors per row:

  | Error | Action |
  | --- | --- |
  | network, 5xx, a proxy's 408 or 425, storage | keep dirty, `Result.retry()` until the retry cap, as the other workers |
  | 404 | go on; delete the local row only once the pull succeeds (job gone). If the pull fails too, the server may not have the tracker API yet: keep dirty |
  | 401 / signed out | stop, keep dirty: the next run for the same user sends them (see Sign-out for a different user) |
  | other 4xx (with or without the API's error body) | drop the row, report through `ErrorReporter`, go on: retrying cannot fix it |

- The worker carries no user id or token in its input. It reads the current
  session when it runs and only sends rows whose `ownerUserId` is that user.
- Triggers: after each mark, at app start with a signed-in user, after sign-in.

### Sign-out and switching users

Room and DataStore hold a copy of the server's data for one signed-in user, to show
it fast and offline and to schedule work. They are not a durable store. The worker
runs only for the user signed in now.

- `tracker_entries` is cleared with the rest of the database by the existing
  `UserDataStore` clean-up whenever the data becomes someone else's (sign-out, an
  expired session, another user, a guest the backend did not merge). Sign-out cancels
  `tracker-sync`, then clears Room. A guest the backend merged into the account keeps
  their rows, which change owner (2026-12-28, Android ADR 23).
- The one thing only Room holds is a mark not yet sent, normally for the seconds
  between the tap and the worker's run. If the data becomes someone else's in that
  window (offline, then sign-out), the mark is lost. Accepted (owner's view,
  2026-12-21: local data is a cache of the server's), with no send before sign-out
  or sign-in. Written in the code as a `shortcut:`.

### Theo dõi tab

Replaces the placeholder Home tab (`TopLevelTab.HOME`, `HomeContent`).

**Overview first** (owner, 2026-12-23, after mockups). The tab opens on:

- The title, with "2 phỏng vấn, 3 chờ trả lời" under it, and "Xem tất cả" at the top right.
- A sideways row of small cards (256 wide) for the jobs still open: interviews first, then
  applied, newest first in each, at most 8. A gradient frame holds the status and when it was
  set; a white panel holds the title, company and place, and salary ("Từ" or "Đến" when only
  one end is known, on the job detail too). The gradient carries no meaning. A card leaving at
  the start tilts and shrinks a little, unless animations are off. No open jobs, no row.
- "Đã đóng": rejected and skipped jobs as plain rows.

A full-screen card was rejected as too big, and pastel count tiles as ugly. "Xem tất cả" opens
the full list below, with back at the top left; closing it drops the filter and keeps the sort.

```
←                                          ⇅
Tất cả job
[Tất cả] [Đã nộp] [Phỏng vấn] [Bị loại] [Bỏ qua]

 ▢ Senior Android Engineer        Phỏng vấn
   Acme · Hồ Chí Minh             2 giờ trước
 ▢ Mobile Engineer                Đã nộp
   Northwind · Hà Nội             hôm qua
```

- Big title, a back button at the top left, a sort icon button at the top right.
- Chips: "Tất cả" plus the four statuses, built on the existing `JobFlowChip`. One
  selected at a time.
- Rows: job title, company and place, a status tag, and when the mark last changed
  as relative time. Built on the existing row components. A tap opens the job
  detail; on wide windows it opens beside the list as the Jobs tab does.
- Empty states: no marks at all ("mark jobs from their detail"), and none for the
  chosen status.
- The open list, its filter and sort survive rotation and process death
  (`SavedStateHandle`), and reset on a new launch.

### Floating bottom sheet

One shared component used by both sheets below: a modal bottom sheet that floats
with a margin from the screen edges and the bottom, corner radius 28 on all
corners, the app's surface colour, a scrim behind, dismissed by swipe, scrim tap or
back. It respects the navigation bar and the keyboard insets.

- **Sort sheet** (Theo dõi): "Mới nhất trước" / "Cũ nhất trước", the current one
  checked. A tap applies and closes.
- **Status sheet** (job detail): the four statuses with the current one checked, and
  "Bỏ đánh dấu" when the job is marked. A tap applies and closes.

### Job detail

- The round button left of "Mở tin tuyển dụng" (already in the UX design) shows the
  current status, or an empty mark, and opens the status sheet.
- The header shows the status tag when the job is marked.

### Strings

In the one `strings.xml` per locale.

## Testing

- Backend: newer wins and older loses; a future `updatedAt` is capped; an older mark
  after a removal does not come back; guest merge; one user cannot read or change
  another's marks; 404 for an unknown job; list order and cursor; feed leaves out
  skipped jobs.
- Android DAO (Room in memory): clearing `dirty` only when `updatedAt` is unchanged;
  pull does not overwrite dirty rows; feed query hides skipped jobs and shows the
  local status; jobs referenced by tracker rows are kept.
- Worker (`TestListenableWorkerBuilder`): each error row of the table above.
- ViewModels: filter and sort; marking from the detail.
- Screenshots: the Theo dõi tab with and without a filter, empty states, both
  sheets, at the window sizes the adaptive design checks.

## Left to the builder

- Exact copy, icons and the relative-time format.
- The sheet's margins and motion within the design guidelines.
- Whether the feed's overview counts leave skipped jobs out (proposed above) or the
  contract wording is changed instead.
- How the pull pages through `GET /tracker` and any cap on pages.
- Tombstones are kept forever; clean them up only if the table grows.
