# System Architecture

## Hosted Product (target)

JobFlow is becoming a hosted product that anyone can install and use. The source
of truth is `docs/superpowers/specs/2026-11-02-jobflow-hosted-product-design.md`, including its
Security baseline. Phase 1 is being built (`docs/superpowers/plans/2026-11-02-hosted-backend-phase-1.md`).

```mermaid
flowchart LR
  Android["Android app"]
  API["API service\nFastify + Zod"]
  DB["PostgreSQL\nincluding the pg-boss queue"]
  Workers["Workers\nscan, match, evaluate, notify"]
  Extractor["Extractor container\nPDF to text, no network"]
  External["Job sources, AI providers, FCM"]

  Android -->|"HTTPS + JobFlow access token"| API
  API --> DB
  API -->|"Unix socket"| Extractor
  DB --> Workers
  Workers --> DB
  Workers --> External
```

Main rules:

- Core code depends only on ports; each external system has an adapter.
- The API is stateless; slow work runs in queue workers.
- One container image runs on any host, configured by environment.
- The contract in root `contracts/` is the boundary with Android.

### Sign-in and sessions

Firebase only signs members in. The backend checks a Firebase ID token once, at
`/auth/sso`, and from then on issues its own tokens. It creates guests itself. The use cases
live in `core/auth-service.ts`; Firebase, the JWT library and PostgreSQL sit behind the ports
`IdentityVerifier`, `AccessTokens`, `SessionRepository` and `UserRepository`.

| Route | Auth | Does |
| --- | --- | --- |
| `POST /auth/guest` | public, 10 per address a minute | Creates a guest and its session; returns the tokens and the account |
| `POST /auth/sso` | public, `idToken` in the body | Finds or creates the member; with `guestRefreshToken`, merges that guest; returns the tokens, the account and `guestMerged` |
| `POST /auth/refresh` | public, `refreshToken` in the body | Returns a new access token and the same refresh token |
| `POST /auth/logout` | Bearer, members only | Revokes the caller's session and removes its device row when it sends an `installationId`; a guest gets 403, because its session is the only way back to its data |

Tokens:

- **Access token:** JWT, HS256, `kid` in the header, claims `iss aud sub sid iat exp`, 15
  minutes. Keys come from `JWT_SIGNING_KEYS`; the first signs and all verify, so a key rotates
  without signing anyone out.
- **Refresh token:** 32 random bytes, one per session, stored only as its SHA-256 in
  `sessions.refresh_token_hash`. It is not rotated and has no fixed expiry: it ends on logout,
  merge or account deletion, or when an idle guest is removed. An unknown token, or one of a revoked session or a deleted or merged
  user, gets 401. Rotation with reuse detection was dropped (owner, 2026-11-06): a client bug it
  would read as reuse ends a guest's session and loses its data. A copied token is App Check's
  job: on every route, in its own change before launch.

Every other route goes through the auth hook: it checks the JWT, then reads the session and the
user in one query. A revoked session or a deleted or merged user gets 401, so logout and merge
apply at once; a database failure gets 503 and the app keeps its session.

A merge runs in one transaction in `pg-user-repository.ts`: it finds the guest by its refresh
token, whose session must still be live, locks the guest row, runs
`GUEST_MERGE_STEPS` (one step per table with user data), sets `deleted_at` and `merged_into`, and
revokes the guest's sessions. `merged_into` gives a retry the same answer and stops a guest
merging twice. A member's token never merges: only a user with no provider subject is a guest.

Idle guests: a refresh records the session as used (`sessions.last_used_at`, to the day). The app also
refreshes when a push makes it sync, so a guest who still gets pushes counts as active without opening it. Every night at 03:00 Vietnam time the worker's `users.remove-idle-guests` removes the guests
idle for 90 days (owner, 2026-12-23) in two phases. First it closes them (`deleted_at`), so their tokens
stop working at once. Then it deletes their data for good. Both go at most 5,000 rows a statement, each committed
on its own: one guest's size cannot time a run out, and a run cut short is finished by the next. Members
and merged guests are never removed. The app allows one guest per install, so a removed guest who comes
back has to sign in, or reinstall.

Known limits: nothing removes a member's abandoned session (a lost sign-in answer) or a merged
guest's empty row. Until App Check lands, a copied refresh token works until
its session ends. A guest cannot end its own session, because logout would lose its data; until
`DELETE /me` ships, a stolen guest refresh token stays usable. Rate limits are in memory per
instance.

### User data

| Route | Auth | Does |
| --- | --- | --- |
| `GET /me` | Bearer | The caller's account |
| `GET /me/preferences` | Bearer | The caller's preferences; before the first save, the contract's empty preferences (every list empty, `minimumSalary` and `aim` null), never 404 |
| `PUT /me/preferences` | Bearer | Validates the whole body with `PreferencesDtoSchema` and replaces the stored preferences |

Preferences are one `jsonb` document per user in `preferences`, behind the
`PreferencesRepository` port; the route validates it with the contract on the way in and out. A
storage failure gets 503. A guest merge moves the guest's row: the member's preferences keep, and
each field of the member's that is an empty list or null takes the guest's value.

### CV

| Route | Auth | Does |
| --- | --- | --- |
| `POST /me/cv/import` | Bearer | The body is a PDF of at most 5 MiB. Answers its text for the user to review. Stores nothing |
| `GET /me/cv` | Bearer | The caller's saved CV, or 404 before the first save |
| `PUT /me/cv` | Bearer | Replaces the caller's CV with the text sent. The last write to arrive wins |

Design: `docs/superpowers/specs/2026-12-24-cv-import-design.md`.

- **Import.** The route counts the bytes as they arrive (413 past 5 MiB), checks that the body is declared as
  `application/pdf` and starts with `%PDF-` (415), and sends it to the extractor. The answer is cleaned of control
  characters; under 200 characters that are not spaces is a scan (422 `CV_UNREADABLE`), over the CV's limit is 413.
  A user imports one file at a time, until the extractor is done with it, and an address 10 a minute (429). At most 8 users' files are held at once; more
  get 503.
- **Extractor.** `backend/extractor/` is its own image: Node with no npm packages, and `pdftotext`. Compose runs it
  with no network, a read-only file system, 256 MB, and no secrets. The API reaches it only through a Unix socket in
  a shared volume, behind the `CvExtractor` port. It reads two files at a time (more get 503) and runs one child per
  file, fed on stdin, which it stops after 3 seconds or 2 MB of text. Its server is root with two capabilities only
  (SETUID, SETGID), used to run each file's child as a user of its own: that user cannot touch the server, the
  socket or another file's child, and every process of that user is killed when the file is done, by a guard started
  before the child. The server checks the process list itself; if a child
  outlived its guard, the server stops and Compose starts a clean container. It logs outcomes
  and sizes only. Its answer is treated as untrusted too.
- **Storage.** `cvs` holds one row per user: a data key made for that save alone and wrapped by the `KeyManager`
  port, a nonce, and the text encrypted with AES-256-GCM. The user id is bound into both layers, so a row copied to
  another user does not open. The database, its backups and the logs never see the text. A row that does not open
  answers 503 and is logged; saving again replaces it.
- **Key service.** Development wraps keys with `CV_KEY` from the environment. Production refuses `CV_KEY` and has no
  adapter yet, so there every CV read and write answers 503 until a cloud key service is added (before public
  release).
- **Guest merge.** The guest's CV moves only when the member has none, sealed again for the member; the guest's row
  always goes. A guest's CV that cannot be opened fails the merge, which then changes nothing.
- **Clean-up.** `cvs` cascades with the `users` row, so removing an idle guest removes its CV.

### Tracker

| Route | Auth | Does |
| --- | --- | --- |
| `PUT /jobs/{jobId}/tracker` | Bearer | Marks a job `applied`, `interview`, `rejected` or `skipped` with the user's `updatedAt`; the newest change wins. Returns the stored entry (200), or 204 when a newer removal won; 404 if the job does not exist |
| `DELETE /jobs/{jobId}/tracker?updatedAt=` | Bearer | Removes the mark if `updatedAt` is newer than the stored one; 204 either way, 404 if the job does not exist |
| `GET /tracker` | Bearer | The caller's marked jobs with their status, keyset paging |

Marks are rows in `tracker_entries` (one per user and job; a removal keeps the row with a null
status so an older change from another device cannot bring the mark back). The feed leaves out
`skipped` jobs and fills `trackerStatus`. A guest merge moves the guest's marks, the newer
`updatedAt` winning per job.

### Feed

| Route | Auth | Does |
| --- | --- | --- |
| `GET /feed` | Bearer | The caller's matches on open jobs, best score first, then the newest job; keyset paging with a hex cursor; `state` says whether matching has caught up with the saved preferences; the first page carries the overview and, with `markSeen=true`, records the feed as opened |
| `GET /jobs/{jobId}` | Bearer | One job from the shared index, open or closed. Jobs are public postings, so any signed-in user may read any job |

The worker fills the shared job index (`companies`, `jobs`) from the public job-board APIs of
Greenhouse, Lever, Ashby and SmartRecruiters, through one `JobSource` adapter each, with fixed hosts, a timeout and
a size cap. Outside production (`JOBFLOW_ENV` not `production`) it also reads VietnamWorks' job search, the
undocumented API its own site calls, whose terms were not checked (owner, 2026-12-20); it keeps employer, cities,
visible salary and description, never the recruiter's name or email. Each job is validated against `JobDtoSchema` before it is stored. A cron queues one
scan per company twice a day, at 06:00 and 14:00 Vietnam time; a scan upserts what the board lists, closes what it no longer lists,
and marks new, edited and reopened jobs (`jobs.match_due_at`). A cron each minute matches the marked
jobs against every user and clears each mark only after its matches are written, so a failed run is
picked up by the next. The stage-1 matcher (`core/matcher.ts`, no AI) reads text without Vietnamese marks,
knows the 34 provinces with their former names and families of job titles in Vietnamese and English
(`core/vocabulary.ts`), and keeps
at most 500 matches per user in `feed_matches`. Saving preferences makes the API queue a full
match at once (it holds a send-only pg-boss client and never runs jobs); a cron each minute also
queues one for any user whose saved preferences are newer than their last match
(`feed_state.matched_version`), which covers a guest merge and a queue that was down. Until it
runs, the feed says `matching`. A guest merge drops the guest's matches; the member is matched
again. Rules: `docs/superpowers/specs/2026-12-15-feed-stage1-design.md`.

Push goes out from the worker only, through the `push.send` job and the `PushSender` port: FCM
HTTP v1 with the service account in `FCM_SERVICE_ACCOUNT_FILE`, or, outside production without
it, a sender that only logs. The app registers its token with `PUT /me/devices/{installationId}`;
a token FCM rejects is deleted. A full match that wrote sends `feed_ready` (the app syncs). 45
minutes after each scan, `feed.notify-new-matches` sends `new_matches` with the unseen total to
users with a device who got a match since both their last alert (`feed_state.notified_at`) and
their last look at the feed (`opened_at`, moved only by `GET /feed?markSeen=true`). Payloads
carry a type and a count, nothing else. Rules: `docs/superpowers/specs/2026-12-20-fcm-push-design.md`.

## Wrapper (frozen)

The rest of this document describes `career-ops-wrapper/`. It is frozen as a
development and self-host tool. The Android app has moved to the hosted contract.

### Overview

In the wrapper model, an Android client is the user interface and the wrapper API
is the only integration surface for Career Ops workspace files and scripts.

```mermaid
flowchart LR
  Android["Android app\nCompose + Hilt + ViewModel"]
  ApiClient["Retrofit / OkHttp\n/api/v1 DTOs"]
  Wrapper["career-ops-wrapper\nFastify + Zod"]
  Workspace["Career Ops Workspace\ncv.md, profile config, portals.yml, scripts"]

  Android --> ApiClient
  ApiClient --> Wrapper
  Wrapper --> Workspace
```

### Component Responsibilities

| Component | Owns |
| --- | --- |
| Android presentation | Screens, UI state, intents, effects, user feedback |
| Android domain | App models, repository contracts, use cases |
| Android data | Retrofit, DTO mapping, error mapping, repository implementations, Room cache |
| Wrapper routes | HTTP endpoints, request parsing, response schema checks |
| Wrapper services | Use-case behavior for health, CV, profile, portals, readiness, scan runs, AI evaluations, offer/report/artifact projection |
| Wrapper parsers | Pure parsing of Career Ops tracker, pipeline, scan history, reports, scan output |
| Wrapper workspace adapters | File reads/writes, bounded symlink-safe reads, YAML/Markdown translation, backups |
| Wrapper engine adapter | Spawns `scan.mjs` with allowlisted args, timeout, bounded output |
| Wrapper evaluation | Fetches the posting (SSRF-guarded), builds the fenced prompt, runs the fixed tool-less AI CLI command, validates its JSON, writes the report and tracker row |
| Wrapper runs | In-memory scan run and evaluation registries (one active run each) |
| Wrapper security | Path containment, pairing token guard, redaction |
| Career Ops workspace | Source-of-truth files and local scripts |

### Android Data Flow

```mermaid
flowchart TD
  Screen["Compose Screen"]
  VM["ViewModel"]
  UseCase["Use Case"]
  Repo["Repository Interface"]
  RepoImpl["Repository Impl"]
  Local["Room cache"]
  Remote["Retrofit API client"]

  Screen --> VM
  VM --> Repo
  VM -.-> UseCase
  UseCase --> Repo
  Repo --> RepoImpl
  RepoImpl --> Local
  RepoImpl --> Remote
```

Rules:

- UI must not import data-layer DTOs/entities.
- Repositories translate transport/storage models into domain models.
- Room is a cache of API data, not a source of truth.
- Errors cross layers as `Either` values translated at three boundaries (`DataSourceError`, feature errors, `UiError`); details in
  `android/docs/system-architecture.md`.

### Wrapper Request Flow

```mermaid
flowchart TD
  Request["HTTP request"]
  Guard["Pairing token guard"]
  Route["Route parser"]
  Contract["Zod contract"]
  Service["Service"]
  Adapter["Workspace adapter"]
  Response["DTO response"]

  Request --> Guard
  Guard --> Route
  Route --> Contract
  Contract --> Service
  Service --> Adapter
  Adapter --> Service
  Service --> Response
```

Rules:

- Public setup endpoints: `/api/v1/health`, `/docs`, `/openapi.json`.
- Protected endpoints require pairing token when wrapper binds to LAN/private
  host.
- Workspace writes go through safe adapters.
- Generic command execution endpoints are forbidden.
- Offers, reports, and artifacts are read-only projections; their IDs are
  opaque hashes or report numbers, matched against listings, never joined
  into paths.

### Scan Run Lifecycle

```mermaid
sequenceDiagram
  participant App as Android app
  participant API as Wrapper
  participant Scan as node scan.mjs
  App->>API: POST /api/v1/scan-runs {dryRun, company}
  API->>API: reserve single slot, check scan readiness
  API->>Scan: spawn (no shell, allowlisted argv, CAREER_OPS_* stripped)
  API-->>App: 202 ScanRunDto running
  loop polling
    App->>API: GET /api/v1/scan-runs/{id}
    API-->>App: ScanRunDto
  end
  Scan-->>API: exit code, bounded stdout/stderr
  API->>API: parse summary, redact warnings
  App->>API: GET /api/v1/offers
```

`scan.mjs` only finds job links and writes `data/pipeline.md` and
`data/scan-history.tsv`. Offers found from the phone show
`evaluationStatus: "notEvaluated"` until an AI evaluation runs, on the desktop
or through the evaluation lifecycle below.

### AI Evaluation Lifecycle

Off unless the desktop sets `CAREER_OPS_EVALUATION_PROVIDER=claude`. The phone
sends only an `offerId`; it cannot pick the provider, model, prompt, URL, or
any flag. Design: `docs/superpowers/specs/2026-10-31-ai-offer-evaluation-design.md`.

```mermaid
sequenceDiagram
  participant App as Android app
  participant API as Wrapper
  participant Web as Job posting URL
  participant CLI as claude -p (no tools)
  participant WS as Career Ops workspace
  App->>API: POST /api/v1/evaluations {offerId}
  API->>API: one active slot, fresh readiness (CLI logged in), offer notEvaluated
  API-->>App: 202 EvaluationDto running
  API->>Web: GET offer URL (SSRF guard, 2 MiB, 20 s)
  API->>CLI: fixed argv, env allowlist, empty temp cwd, prompt on stdin
  CLI-->>API: one JSON object (validated with Zod)
  API->>WS: reserve-report-num.mjs, write reports/NNN-…md, release
  API->>WS: merge-tracker.mjs (one row, private additions dir)
  loop polling
    App->>API: GET /api/v1/evaluations/{id}
  end
  App->>API: GET /api/v1/offers (now evaluated)
```

Security boundary:

- The model gets **no tools** (`--tools ""`, `--strict-mcp-config`,
  `--safe-mode`, `--permission-mode dontAsk`, `--permission-prompts none`).
  It cannot read files, run commands, browse, or write. The wrapper does all
  disk and network work itself.
- The child env is an allowlist (`HOME`, `USER`, `LOGNAME`, `PATH`, `SHELL`,
  `TMPDIR`, `LANG`, `LC_*`), so the pairing token and API keys never reach it;
  the CLI uses the desktop's subscription login.
- The posting and the scan metadata are untrusted: every prompt block is
  fenced with a random nonce and its closing-tag text removed. The report
  header, file name and tracker cells come from the projection, not the model.
- Writes: one new `reports/NNN-<slug>-<date>.md` (create-only), the
  `reserve-report-num.mjs` sentinel, and `data/applications.md` through
  `merge-tracker.mjs`. Nothing in `output/`.
- Clients only ever see fixed sentences; CLI output, the prompt, the posting
  and paths are never returned or logged.
- One evaluation at a time; a scan may run at the same time (different
  files). Cancel works until the write step starts.

### Runtime Configuration

Wrapper config order:

1. CLI flags
2. `.env`
3. safe defaults

Defaults:

```text
CAREER_OPS_HOST=127.0.0.1
CAREER_OPS_PORT=3000
CAREER_OPS_PAIRING_TOKEN=
CAREER_OPS_EVALUATION_PROVIDER=          # unset = AI evaluation off; `claude`
CAREER_OPS_EVALUATION_TIMEOUT_MS=900000  # 60000–3600000
CAREER_OPS_EVALUATION_CLI=               # optional absolute path; default `claude` on PATH
```

An Android emulator reaches it at:

```text
http://10.0.2.2:3000
```

### API Surface

Current wrapper route families:

- Health and readiness.
- CV Markdown read/write.
- Profile config read/write.
- Portal config read/write.
- Scan readiness.
- Scan run start/status (`/scan-runs`).
- AI evaluation start/status/cancel (`/evaluations`).
- Offers projection (`/offers`).
- Reports (`/reports`) and artifacts (`/artifacts`, PDF download).
- API docs/OpenAPI.

### Key Architecture Decisions

- Wrapper over direct Android workspace access.
- Career Ops workspace as source of truth.
- Android Room as a cache of API data; no screen reads it yet.
- Fastify + Zod as API boundary.
- Polling is acceptable for MVP scan lifecycle.
- Local Pairing Token protects LAN/private wrapper use.
- Opaque backend IDs for offers (`offer_<hash>`), reports (`report_NNN`),
  artifacts (`artifact_<hash>`), and scan runs (`scan_<time>_<hex>`).
- Scan runs and evaluations are kept in memory; a wrapper restart forgets them.
- AI evaluation runs the desktop's logged-in CLI with no tools; the wrapper
  fetches and writes (owner decisions, 2026-10-31).

### Risk Areas

- Contract drift between wrapper DTOs and Android DTOs.
- Accidental raw path exposure.
- Cleartext dev networking leaking into prod.
- Workspace writes that fail to preserve unknown fields.
- Scan or evaluation execution becoming generic command execution.
- AI CLI flag changes in a CLI update (the argv test pins the exact list; an
  unknown flag fails closed).
- Android cache diverging from Career Ops workspace without freshness labels.
