# Codebase Summary

## Repository Shape

JobFlow has an Android app and a frozen local wrapper today. The hosted backend
is being built (`docs/superpowers/plans/2026-11-02-hosted-backend-phase-1.md`); the folders marked below
do not exist until its tasks land.

```text
jobflow/
├── android/
├── backend/             # hosted API and worker: auth, rate limits, sign-in API, /me, preferences, CV import and encrypted storage, feed, job index scans, matcher, health, queue
│   └── extractor/       # the PDF text extractor's own image: plain Node, pdftotext, no network
├── packages/safety/     # SSRF-guarded fetch, HTML to text, redaction
├── packages/contract/   # hosted API schemas and the OpenAPI generator
├── contracts/           # hosted API examples, generated OpenAPI, mock guide
├── vendor/career-ops/   # vendored Career Ops parts, pinned and not run yet
├── scripts/             # sync-career-ops: updates vendor/career-ops
├── career-ops-wrapper/
├── docs/
├── README.md
└── _bmad-output/
```

Generated/cache directories such as `android/build/`,
`career-ops-wrapper/dist/`, `.gradle/`, `.idea/`, `.agents/`, `.claude/`, and
`.kiro/` are not source-of-truth code. The one tracked exception is
`.claude/skills/review-change/`, the multi-layer review skill used in step 5
of `docs/workflow/backend-delivery.md`.

## Android

The Android app is a single-module native app.

| Area | Files |
| --- | --- |
| Build | `android/settings.gradle.kts`, `android/build.gradle.kts`, `android/app/build.gradle.kts`, `android/gradle/libs.versions.toml` |
| App root | `MainApplication.kt` (Hilt), `MainActivity.kt` |
| Core | `core/common/` (`Either`, `DataSourceError`, `CoreErrorMapper`, `ApiErrorCode`), `core/network/` (`ApiErrorMapper`), `core/mvi/` |
| Data | `data/remote/` (`JobFlowApi`, DTOs), `data/auth/`, `data/local/` (Room cache), `data/repository/impl/` |
| Domain | `domain/model/`, `domain/repository/` |
| UI | `ui/welcome/`, `ui/getstarted/`, `ui/feed/`, `ui/tracker/`, `ui/inputs/`, `ui/settings/`, shared `ui/components/`, `ui/health/`, `ui/theme/`; `navigation/` |
| DI | `di/` Hilt modules |
| Tests | `app/src/test/kotlin/me/dthuy/jobflow/` |

Key implementation facts:

- Rebuilt from android-agentic-starter (`android/docs/decisions/0008-rebuild-jobflow-android-from-starter.md`).
- Compose + Material 3 UI with the JobFlow soft palette and a glass bottom bar.
- Home is MVI; Settings is MVVM-lite; three Navigation 3 tabs keep Home at the
  bottom of the stack.
- Retrofit/OkHttp/kotlinx.serialization call the hosted API; contract tests parse
  `contracts/examples` and `contracts/error-codes.json`.
- Errors: `Either` values; one mapper per SDK, a `when` per feature with its own errors, one UI mapper per error type (ADR 16).
- Konsist enforces layers; detekt and ktlint run in the verify command and CI.
- `dev` and `prod` product flavors exist; `dev` allows cleartext access to
  `10.0.2.2`.
- Room 3 caches the feed in `data/local`; no screen reads it yet.
- Release signing reads environment variables.

## Career Ops Wrapper

The wrapper is a local TypeScript API, frozen as a development and self-host
tool. The hosted backend reuses its modules through shared packages.

| Area | Files |
| --- | --- |
| Runtime | `src/server.ts`, `src/config/` |
| Routes | `src/api/` |
| Contracts | `src/contracts/`, `contracts/examples/` |
| Services | `src/services/` (incl. `career-ops-projection.ts`) |
| Parsers | `src/parsers/` |
| Scan engine | `src/career-ops-engine/`, `src/runs/` |
| AI evaluation | `src/evaluation/` (prompt, fixed CLI command, output parsing, writer), `src/services/evaluation-*.ts` |
| Child processes | `src/process/bounded-process.ts` (no shell, process group, timeout, bounded output) |
| Workspace IO | `src/workspace/` |
| Output PDFs | `src/outputs/` |
| Security | `src/security/`, `@jobflow/safety` |
| Errors | `src/errors/` |
| API docs | `src/openapi/openapi-document.ts`, `src/api/docs-routes.ts` |
| Tests | `test/` |
| Fixtures | `fixtures/workspaces/` (synthetic only) |

Implemented route families:

- `GET /api/v1/health`
- `GET /api/v1/cv`, `PUT /api/v1/cv`
- `GET /api/v1/profile`, `PUT /api/v1/profile`
- `GET /api/v1/portals`, `PUT /api/v1/portals`
- `GET /api/v1/scan-readiness`
- `POST /api/v1/scan-runs`, `GET /api/v1/scan-runs/latest`, `GET /api/v1/scan-runs/{id}`
- `POST /api/v1/evaluations`, `GET /api/v1/evaluations/latest`, `GET /api/v1/evaluations/{id}`, `POST /api/v1/evaluations/{id}/cancel`
- `GET /api/v1/offers`, `GET /api/v1/offers/{id}`
- `GET /api/v1/reports`, `GET /api/v1/reports/{id}`
- `GET /api/v1/artifacts`, `GET /api/v1/artifacts/{id}/download`
- `GET /docs`
- `GET /openapi.json`

Security and safety mechanisms:

- Localhost mode can omit pairing token.
- LAN/private host mode requires `X-Career-Ops-Token` for protected routes.
- Workspace path guard rejects absolute paths, `..`, empty paths, and resolved
  paths outside the workspace.
- Safe file adapter writes through temp files, keeps backups when possible, and
  verifies written content.
- Error mapping returns stable API error codes.
- Scan execution spawns only `scan.mjs` with `--dry-run`/`--company`, no shell,
  a timeout, and bounded output. Raw stdout/stderr never reach clients: scan
  warnings and failures are fixed sentences built from `portals.yml` company
  names, an error category, and counts (`scan-diagnostics.ts`).
- Reads of `data/`, `reports/`, and `output/` are size-capped and skip
  symlinks that leave the workspace.
- `test/security-boundaries.test.ts` checks token enforcement on every
  documented route, traversal IDs, and path/token leakage.

## Commands

Android:

```bash
cd android
./gradlew assembleDevDebug testDevDebugUnitTest verifyRoborazziDevDebug lintDevDebug detekt ktlintCheck
```

Wrapper:

```bash
cd career-ops-wrapper
npm install
npm run dev -- --workspace /path/to/career-ops
npm run build
npm test
```

## Scout Notes

- Root docs did not exist before this initialization.
- Existing `android/AGENTS.md` and `android/CLAUDE.md` are Android-specific.
- Several Android and wrapper files are currently modified in the worktree;
  documentation should not assume they are committed.
