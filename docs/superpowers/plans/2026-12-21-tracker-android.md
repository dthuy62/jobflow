# Tracker Android Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Let the user mark a job from its detail, see the change at once offline included, sync it through WorkManager, and browse marked jobs in a tab with status chips and a floating sort sheet.

**Architecture:** Room table `tracker_entries` is the optimistic update and the outbox: a tap writes a dirty row, the UI reads Room, and `TrackerSyncWorker` pushes dirty rows then pulls the server's list. The feed query joins it to hide skipped jobs and show local marks. One shared floating sheet serves the sort and status pickers.

**Tech Stack:** Kotlin, Jetpack Compose, Room 3, WorkManager 2.12 with Hilt workers, Retrofit + kotlinx.serialization, Navigation 3 list-detail, Roborazzi.

**Spec:** `docs/superpowers/specs/2026-12-21-tracker-design.md`. Needs the backend plan (`2026-12-21-tracker-backend.md`) merged: contract and API.

## Global Constraints

- Branch `feature/android-tracker` from `main` after the backend PR merges.
- Layers: `ui/` never imports `data/`; `domain/` has no Room or Android types; one `ui/<feature>` never imports another (`android/AGENTS.md`).
- Room table names follow the backend: plural snake_case (`jobs`, `feed_matches`, `tracker_entries`); columns camelCase; `ownerUserId` in every user table's key.
- The database stays destructive on a version change (`fallbackToDestructiveMigration`); no migration code.
- One `res/values/strings.xml` (the app's only locale, English). No new string files.
- Time from the injected `java.time.Clock` (`di/TimeModule.kt`), never `Instant.now()`.
- `shortcut:` comments where the spec accepts a limit: a mark not yet sent is lost when the data owner changes or at a destructive schema change.
- Gate before done: `./gradlew assembleDevDebug testDevDebugUnitTest verifyRoborazziDevDebug lintDevDebug detekt ktlintCheck`.

## Review Focus

1. **Tapping a new status while the previous one is being sent** must end with the newest on the server and the row not dirty → Task 2 (`clearDirty does nothing when updatedAt changed`) and Task 4 (`a row changed during the send stays dirty`).
2. **A sync pull while a mark is unsent** must not show the old status → Task 2 (`replaceFromServer keeps dirty rows`).
3. **A job that leaves the feed but is still tracked** must keep its title in the Tracker tab → Task 2 (`deleteUnusedJobs keeps jobs a tracker row references`).
4. **Skipping a job while offline** must hide it from the feed at once → Task 2 (`observeFeed hides a job marked skipped locally`).
5. **Another user signing in on the same phone** must never see or send the first user's marks → Task 4 (`sends only the signed-in user's rows`).

---

### Task 1: Rename Room tables to the backend's names

**Files:**
- Modify: `data/local/entity/JobEntity.kt` (`tableName = "jobs"`), `data/local/entity/FeedItemEntity.kt` (`"feed_matches"`), `data/local/dao/FeedDao.kt` (every query), `data/local/JobFlowDatabase.kt` (`version = 4`)
- Generated: `app/schemas/.../4.json` by the Room plugin
- Test: `data/local/FeedDaoTest.kt` (unchanged, must stay green)

(Paths under `android/app/src/main/kotlin/me/dthuy/jobflow/` and `android/app/src/test/kotlin/me/dthuy/jobflow/`.)

- [ ] **Step 1:** Rename, bump the version, fix the queries.
- [ ] **Step 2:** Run `./gradlew testDevDebugUnitTest --tests '*FeedDaoTest*'`. Expected: PASS.
- [ ] **Step 3:** Commit `refactor(android): name Room tables as the backend does`.

### Task 2: Tracker table, DAO, API and feed join

**Files:**
- Create: `data/local/entity/TrackerEntryEntity.kt`, `data/local/dao/TrackerDao.kt`
- Modify: `JobFlowDatabase.kt` (entity, `trackerDao()`, `version = 5`), `di/DatabaseModule.kt` (provide `TrackerDao`), `FeedDao.kt` (`observeFeed`, `deleteUnusedJobs`), `data/remote/JobFlowApi.kt`, `data/remote/dto/ContractDtos.kt` (`TrackerUpdateRequest`)
- Test: `data/local/TrackerDaoTest.kt`, `data/local/FeedDaoTest.kt`

**Interfaces:**
- Produces:

```kotlin
@Entity(tableName = "tracker_entries", primaryKeys = ["ownerUserId", "jobId"])
data class TrackerEntryEntity(val ownerUserId: String, val jobId: String, val status: String?, val updatedAt: Instant, val dirty: Boolean)
data class TrackerEntryWithJob(@Embedded val entry: TrackerEntryEntity, @Relation(...) val job: JobEntity)

@Dao interface TrackerDao {
    fun observeMarked(ownerUserId: String, status: String?, newestFirst: Boolean): Flow<List<TrackerEntryWithJob>> // status null = all; rows with a null status left out
    fun observeStatus(ownerUserId: String, jobId: String): Flow<String?>
    suspend fun mark(ownerUserId: String, job: JobEntity?, jobId: String, status: String?, updatedAt: Instant) // upsert dirty=true; inserts job when given
    suspend fun dirty(ownerUserId: String): List<TrackerEntryEntity>
    suspend fun clearDirty(ownerUserId: String, jobId: String, sentUpdatedAt: Instant): Int // UPDATE … WHERE updatedAt = :sentUpdatedAt
    suspend fun deleteIfUnchanged(ownerUserId: String, jobId: String, sentUpdatedAt: Instant): Int
    suspend fun replaceFromServer(ownerUserId: String, entries: List<TrackerEntryWithJob>) // @Transaction: upsert non-dirty, delete non-dirty rows not listed, never touch dirty rows
}
```
- Produces in `JobFlowApi`: `putTracker(jobId, TrackerUpdateRequest): Response<TrackerEntryDto>` (200 body or 204), `deleteTracker(jobId, @Query("updatedAt") updatedAt: String)`, `getTracker(cursor: String?, limit: Int?): TrackerPageDto`. `TrackerUpdateRequest(status: String, updatedAt: String)`.

- [ ] **Step 1:** Write `TrackerDaoTest` (in-memory, as `FeedDaoTest`):
  - `mark writes a dirty row and observeStatus emits it`
  - `clearDirty clears when updatedAt is unchanged` / `clearDirty does nothing when updatedAt changed`
  - `deleteIfUnchanged removes a sent removal only if unchanged`
  - `replaceFromServer keeps dirty rows` and `removes non-dirty rows the server no longer lists`
  - `observeMarked filters by status, sorts by updatedAt both ways, and leaves out pending removals`
  and in `FeedDaoTest`: `observeFeed hides a job marked skipped locally`, `observeFeed shows the local status over the server's`, `deleteUnusedJobs keeps jobs a tracker row references`.
- [ ] **Step 2:** Run both tests. Expected: FAIL.
- [ ] **Step 3:** Implement. `observeFeed` left-joins `tracker_entries` on owner and job: `WHERE t.status IS NOT 'skipped'`, and the item's tracker status is `COALESCE` of the local row's (a local row with a null status means "removed": show none) over the server's. `deleteUnusedJobs` keeps `jobId IN (SELECT jobId FROM tracker_entries)`.
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5:** Commit `feat(android): keep tracker marks in Room and show them in the feed`.

### Task 3: Domain model and repository

**Files:**
- Create: `domain/model/Tracker.kt`, `domain/repository/TrackerRepository.kt`, `data/repository/impl/TrackerRepositoryImpl.kt`
- Modify: `di/RepositoryModule.kt`
- Test: `data/repository/impl/TrackerRepositoryImplTest.kt`

**Interfaces:**
- Consumes: `TrackerDao` (Task 2), `TrackerStatus` (existing, `domain/model/FeedItem.kt`), `AuthenticationService.session`.
- Produces:

```kotlin
data class TrackedJob(val job: Job, val status: TrackerStatus, val updatedAt: Instant)
enum class TrackerSort { NEWEST_FIRST, OLDEST_FIRST }
interface TrackerRepository {
    fun observeTracked(status: TrackerStatus?, sort: TrackerSort): Flow<Either<DataSourceError, List<TrackedJob>>>
    fun observeStatus(jobId: String): Flow<TrackerStatus?>
    /** null removes the mark. Written to Room at once; the worker sends it. */
    suspend fun mark(job: Job, status: TrackerStatus?): Either<DataSourceError, Unit>
}
```
- Produces: an `interface TrackerSyncScheduler { fun schedule() }` in `domain/repository/` that `mark` calls after writing (implemented in Task 4), so the repository has no WorkManager type.

- [ ] **Step 1:** Tests with a fake DAO and fake scheduler: `mark writes with the clock's time and schedules a sync`; `mark with null writes a pending removal`; `mark without a session returns SessionExpired and writes nothing`; `observeTracked maps rows and drops UNKNOWN statuses`.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement, owner from `authentication.session` as `FeedRepositoryImpl` does; Room errors through `CoreErrorMapper`.
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5:** Commit `feat(android): tracker repository that writes marks locally first`.

### Task 4: `TrackerSyncWorker` and its triggers

**Files:**
- Create: `data/sync/TrackerSyncWorker.kt`, `data/sync/WorkManagerTrackerSyncScheduler.kt`, `data/sync/TrackerSyncSetup.kt`
- Modify: `MainApplication.kt` (start the setup next to `push.start`), `di/` binding for the scheduler
- Test: `data/sync/TrackerSyncWorkerTest.kt`

**Interfaces:**
- Consumes: `TrackerDao`, `JobFlowApi` tracker calls (Task 2), `TrackerSyncScheduler` (Task 3).
- Produces: `TrackerSyncWorker.enqueue(workManager)`: unique name `tracker-sync`, `ExistingWorkPolicy.APPEND_OR_REPLACE`, `NetworkType.CONNECTED`, `BackoffPolicy.EXPONENTIAL` from 30 s, not expedited, `MAX_RETRIES = 3` like `FeedSyncWorker`. `TrackerSyncSetup.start(workManager)` enqueues once per launch and per sign-in, as `PushSetup` does.

- [ ] **Step 1:** Tests with `TestListenableWorkerBuilder` and fakes:
  - `pushes each dirty row then pulls every page`
  - `a PUT answered 200 writes the server's entry and clears dirty`
  - `a PUT answered 204 deletes the row`
  - `a sent removal deletes the row`
  - `a row changed during the send stays dirty`
  - `404 deletes the row and goes on`; `400 drops the row and reports it`
  - `network error keeps the row dirty and retries`; `gives up after MAX_RETRIES`
  - `signed out returns failure and sends nothing`
  - `sends only the signed-in user's rows`
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement `doWork` as in the spec: push, then pull with `replaceFromServer`, errors per the spec's table through `ApiErrorMapper`. The KDoc states why `APPEND_OR_REPLACE` and not `REPLACE` or `KEEP`, and the `shortcut:` on owner change. No cancel on sign-out: `DatabaseUserData` clears the rows, so a later run finds none.
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5:** Commit `feat(android): send tracker marks with WorkManager, newest change kept`.

### Task 5: Floating bottom sheet

**Files:**
- Create: `ui/components/JobFlowFloatingSheet.kt`
- Test: a screenshot in `screenshots/` for the sheet with two options

**Interfaces:**
- Produces:

```kotlin
@Composable fun JobFlowFloatingSheet(onDismiss: () -> Unit, title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit)
@Composable fun JobFlowSheetOption(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier)
```

- [ ] **Step 1:** Build on Material 3 `ModalBottomSheet` with a transparent container and a `JobFlowCard`-style surface inside: margin from the sides and bottom, corner radius 28 (`MaterialTheme.shapes` large surface, per the UX design's radius scale), navigation bar insets. Options are radio rows with `Role.RadioButton` semantics.
- [ ] **Step 2:** Record and verify the screenshot (`recordRoborazziDevDebug`, then `verifyRoborazziDevDebug`).
- [ ] **Step 3:** Commit `feat(android): floating bottom sheet component`.

### Task 6: Tracker tab

**Files:**
- Create: `ui/tracker/TrackerRoute.kt`, `ui/tracker/TrackerState.kt`, `ui/tracker/TrackerViewModel.kt`, `ui/tracker/TrackerScreen.kt`
- Modify: `navigation/TopLevelTab.kt` (`TRACKER` replaces `HOME`), `navigation/NavGraph.kt` (entry with `ListDetailSceneStrategy.listPane`, a row opens `JobDetailRoute` beside it as the Jobs tab does), `res/values/strings.xml`
- Delete: `ui/home/` and its `home_*` strings
- Test: `ui/tracker/TrackerViewModelTest.kt`, `ui/tracker/TrackerContentTest.kt`, screenshots (`ScreenshotTest`, `WindowSizesScreenshotTest` tab list)

**Interfaces:**
- Consumes: `TrackerRepository.observeTracked` (Task 3), `JobFlowFloatingSheet` (Task 5), `JobFlowChip`.
- Produces: `TrackerUiState(filter: TrackerStatus?, sort: TrackerSort, sortSheetOpen: Boolean, jobs: ImmutableList<TrackedJobUi>, …)` and intents `SelectFilter(status?)`, `OpenSort`, `SelectSort(sort)`, `DismissSort`; MVI like `FeedViewModel`. Filter and sort in `SavedStateHandle`.

- [ ] **Step 1:** Tests: `starts on all, newest first`; `selecting a chip filters`; `choosing a sort closes the sheet and reorders`; `filter and sort survive a SavedStateHandle restore`; Compose test `a row tap opens the job`; empty states `no marks yet` and `none with this status`.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement per the spec's sketch: big title, sort icon button (content description), chips "All" plus the four statuses, rows with title, company and place, status tag, relative time. English copy in `strings.xml`.
- [ ] **Step 4:** Run tests, record and verify screenshots. Expected: PASS.
- [ ] **Step 5:** Commit `feat(android): Tracker tab with status chips and a sort sheet`.

### Task 7: Mark from the job detail

**Files:**
- Modify: `ui/jobdetail/JobDetailViewModel.kt` (state `status: TrackerStatus?`, `statusSheetOpen`; actions `onOpenStatus`, `onMark(status?)`, `onDismissStatus`), `ui/jobdetail/JobDetailScreen.kt` (round button left of "Open the posting", status tag in the header, the sheet), `strings.xml`
- Test: `ui/jobdetail/JobDetailViewModelTest.kt`, screenshots of the detail marked and with the sheet open

**Interfaces:**
- Consumes: `TrackerRepository.observeStatus`, `mark` (Task 3), `JobFlowFloatingSheet` (Task 5).

- [ ] **Step 1:** Tests: `shows the stored status`; `marking calls the repository with the shown job and closes the sheet`; `remove is offered only when marked`; `a failed mark shows an error and keeps the old status`.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement; the screen stays MVVM-lite as today. The round button has a content description naming the current status.
- [ ] **Step 4:** Run tests, record and verify screenshots. Expected: PASS.
- [ ] **Step 5:** Commit `feat(android): mark a job from its detail`.

### Task 8: Docs, full gate, review, PR

- [ ] **Step 1:** Update `android/docs` where they describe the tabs, the Room tables and the workers; `docs/project-roadmap.md` Phase 2 Android tracker.
- [ ] **Step 2:** Run the full gate. Expected: BUILD SUCCESSFUL.
- [ ] **Step 3:** On a device or emulator against the local backend: mark offline, go online, see it in `GET /tracker` in Swagger; skip a job and see it leave the feed at once.
- [ ] **Step 4:** Run the `review-change` skill; open the PR; wait for CI.
