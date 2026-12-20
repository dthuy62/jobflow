# FCM push, backend and contract (PR 1) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The server sends FCM pushes for new matches after the twice-daily scans and a `feed_ready` signal after a preference change is matched, and the contract carries the push messages and a safe `markSeen` default.

**Architecture:** The API enqueues a full match on save through a send-only pg-boss client. The worker sends every push through a `push.send` queue job and a `PushSender` port, with an FCM HTTP v1 adapter and a log-only adapter for development. A scheduled notify job, 45 minutes after each scan, finds users with unseen, unannounced matches.

**Tech Stack:** TypeScript, Fastify, Zod, PostgreSQL, pg-boss, `jose` (already a dependency) for the service-account token, vitest.

**Spec:** `docs/superpowers/specs/2026-12-20-fcm-push-design.md`

## Global Constraints

- Scans at 06:00 and 14:00 UTC+7: `SCAN_CRON = "0 23,7 * * *"` (UTC). Notify at `"45 23,7 * * *"` (UTC).
- Push payloads are data-only, string values: `{ type: "feed_ready" }`, `{ type: "new_matches", count: "<n>" }`. No personal data or job content.
- `new_matches` priority high; `feed_ready` priority normal.
- `GET /feed` `markSeen` defaults to `false`.
- `FCM_SERVICE_ACCOUNT_FILE` is read by the worker only; a production worker refuses to start without it.
- `DEVICE_MAX_PER_USER = 10`; registering a token removes other users' rows with that token.
- No token value in any log; log a fingerprint (first 8 hex of its SHA-256) at most.
- Builder's change from the spec: the OAuth token is minted with `jose` (RS256 JWT bearer grant to the service account's `token_uri`) instead of adding `google-auth-library`. The spec is updated to say so.

## Review Focus

1. A save whose enqueue fails (queue down): the save still answers 200 and the minute sweep matches later. Test in Task 3.
2. A push to a user with no devices: `push.send` finishes without calling FCM. Test in Task 4.
3. FCM answers 404 `UNREGISTERED` for one of two tokens: that row is deleted, the other token still gets the message. Test in Task 4.
4. A user who opened the feed after the 06:00 alert and got nothing new by 14:00: no alert. Test in Task 5.
5. A guest's FCM token moves to a member's account on sign-in: registering it for the member deletes the guest's row. Test in Task 2.

---

### Task 1: Contract: push messages and `markSeen=false` by default

**Files:**
- Create: `packages/contract/src/push.ts`; export from `packages/contract/src/index.ts`
- Modify: `packages/contract/src/operations.ts` (feed `markSeen` default and descriptions), `packages/contract/src/feed.ts` (`newCount` doc)
- Modify: `backend/src/http/routes/feed.ts` (`FeedQuerySchema.markSeen` default `"false"`)
- Regenerate: `contracts/openapi.json` (`npm run gen -w @jobflow/contract`); document the push messages in `contracts/README.md`
- Test: `packages/contract/test/push.test.ts`, `backend/test/feed.test.ts`

**Interfaces:**
- Produces: `PushMessageSchema` (discriminated union on `type`), `type PushMessage`, `PUSH_MESSAGE_TYPES`.

- [ ] Test: `PushMessageSchema` accepts both messages, rejects `count: "0"`, non-digit counts and unknown types.
- [ ] Test (backend feed): first page without `markSeen` leaves `newCount` unchanged on the next fetch; with `markSeen=true` resets it.
- [ ] Run both: FAIL. Implement. Run: PASS. Regenerate OpenAPI and run `npm test -w @jobflow/contract`.
- [ ] Commit `feat(contract): push messages and markSeen off by default`.

### Task 2: Device registration routes

**Files:**
- Modify: `backend/src/core/ports.ts` (`DeviceRepository`), `backend/src/adapters/pg-device-repository.ts`
- Create: `backend/src/http/routes/devices.ts`; register in `backend/src/server.ts` (`ServerDeps.devices`), wire in `backend/src/main.ts`
- Test: `backend/test/devices.test.ts`

**Interfaces:**
- Produces on `DeviceRepository`: `upsert(userId, installationId, fcmToken, max): Promise<void>` (one transaction: delete other users' rows with this token, upsert, delete beyond `max` by oldest `updated_at`), `tokens(userId): Promise<string[]>`, `removeToken(fcmToken): Promise<void>`; keeps `remove`.

- [ ] Tests: 401 without auth; PUT 204 stores the row; same installation again replaces the token; the 11th device drops the oldest; a token registered by user B deletes A's row with it (Review Focus 5); DELETE 204 removes only the caller's row and is 204 when absent; bad body 400.
- [ ] Run: FAIL. Implement with `parseRequest(DeviceUpdateRequestSchema, ...)` and the contract's `installationId` param schema. Run: PASS.
- [ ] Commit `feat(backend): register FCM tokens per installation`.

### Task 3: Match on save

**Files:**
- Modify: `backend/src/core/ports.ts` (`PreferencesRepository.replace` returns `Promise<string>`: the stored `updated_at::text`), `backend/src/adapters/pg-preferences-repository.ts`
- Modify: `backend/src/http/routes/preferences.ts` (after save, `deps.matchSoon(userId, version)`; a rejection is logged as `"match enqueue failed"` and ignored), `backend/src/server.ts` (`ServerDeps.matchSoon`), `backend/src/main.ts` (send-only `createPgBossQueue(url, { role: "client" })`, stopped on shutdown; `matchSoon = (userId, version) => queue.enqueue(matchUserJob, { userId, version }, { idempotencyKey: matchUserKey(userId, version, new Date()) })`)
- Test: `backend/test/preferences.test.ts`

**Interfaces:**
- Produces: `ServerDeps.matchSoon: (userId: UserId, version: string) => Promise<void>`.

- [ ] Tests: a PUT calls `matchSoon` once with the user and the saved version; a rejecting `matchSoon` still gives 200 and logs `match enqueue failed` (Review Focus 1).
- [ ] Run: FAIL. Implement. Run: PASS.
- [ ] Commit `feat(backend): match preferences as soon as they are saved`.

### Task 4: Push sending

**Files:**
- Modify: `backend/src/core/ports.ts` (`PushSender`), `backend/src/core/jobs.ts` (`pushSend` job), `backend/src/core/feed.ts` (`matchUser` returns whether it wrote), `backend/src/core/ports.ts` + `backend/src/adapters/pg-match-store.ts` (`replaceMatches` returns `Promise<boolean>`)
- Create: `backend/src/core/push.ts` (`sendPush`), `backend/src/adapters/fcm-push-sender.ts`, `backend/src/adapters/log-push-sender.ts`
- Modify: `backend/src/config.ts` (`loadWorkerConfig` adds `fcmServiceAccountFile?: string`; production without it throws `Invalid configuration: FCM_SERVICE_ACCOUNT_FILE`), `backend/src/worker.ts` (register `pushSend`; after `matchUser` wrote, enqueue `pushSend` with `feed_ready`)
- Test: `backend/test/push.test.ts`, `backend/test/config.test.ts`, `backend/test/feed.test.ts`

**Interfaces:**
- `interface PushSender { send(token: string, message: PushMessage): Promise<"sent" | "invalid-token"> }`; throws on retryable failure (429, 5xx, network).
- `pushSend: JobDefinition<{ userId: string; message: PushMessage }>`, name `"push.send"`, default retry.
- `sendPush(deps: { devices: DeviceRepository; sender: PushSender }, userId: UserId, message: PushMessage): Promise<void>`: sends to every token, removes `invalid-token` ones, rethrows the first retryable error after trying all.
- `createFcmPushSender({ serviceAccount, fetchImpl?, now? }): PushSender`: POST `https://fcm.googleapis.com/v1/projects/{project_id}/messages:send` with `{ message: { token, data, android: { priority: "high" | "normal" } } }`; 404, or 400 with `INVALID_ARGUMENT` naming the token, → `invalid-token`. Access token from the JWT bearer grant (`scope: https://www.googleapis.com/auth/firebase.messaging`), cached until 60 s before expiry. Timeout 10 s.
- `createLogPushSender(logger)`: logs `{ type, token: fingerprint }`, returns `"sent"`.

- [ ] Tests (`sendPush`): no devices → sender not called (Review Focus 2); one invalid and one good token → invalid row removed, good one sent (Review Focus 3); a 5xx on one token → the other still sent, then throws.
- [ ] Tests (FCM adapter, stubbed `fetchImpl`): body shape and priorities per message; token minted once and reused; 404 → `invalid-token`; 503 → throws; no token in thrown messages.
- [ ] Tests: `matchUser` returns `false` when the version was replaced; config refuses production without the file.
- [ ] Run: FAIL. Implement. Run: PASS.
- [ ] Commit `feat(backend): send push through FCM`.

### Task 5: Twice-daily scans and new-match alerts

**Files:**
- Create: `backend/migrations/0007_notified_at.sql` (`ALTER TABLE feed_state ADD COLUMN notified_at timestamptz;` with down)
- Modify: `backend/src/core/ports.ts` + `backend/src/adapters/pg-match-store.ts` (`claimNewMatchAlerts()`), `backend/src/core/jobs.ts` (`notifyNewMatches`, name `"feed.notify-new-matches"`), `backend/src/worker.ts` (`SCAN_CRON`, `NOTIFY_CRON`, handler), `backend/src/core/feed.ts` if a helper is needed
- Test: `backend/test/feed.test.ts`

**Interfaces:**
- `claimNewMatchAlerts(): Promise<{ userId: UserId; count: number }[]>`: in one statement, for active users with a device and at least one open-job match newer than both `notified_at` and `opened_at`, returns the count of open-job matches newer than `opened_at`, and sets `notified_at = now()` for them (upsert into `feed_state`).
- The handler enqueues `pushSend` per user with `{ type: "new_matches", count: String(count) }`, idempotency key `alert:${userId}:${notified hour}`.

- [ ] Tests: 5 new, no open → count 5; then 2 more without opening → count 7 (spec example); nothing newer than the last alert → no row; opened after the alert and nothing newer → no row (Review Focus 4); user without a device → no row; closed jobs not counted.
- [ ] Run: FAIL. Implement. Run: PASS.
- [ ] Commit `feat(backend): scan twice a day and alert new matches`.

### Task 6: Docs, gates, review, PR

- [ ] Update `docs/system-architecture.md` (schedule, push flow, API queue client), the feed spec's schedule line, `docs/deployment-guide.md` (FCM service account step, env var), and the spec's library line.
- [ ] Run `npm test -w @jobflow/contract`, `npm test -w @jobflow/backend`, `npm run build -w @jobflow/backend`.
- [ ] Run `review-change`; fix confirmed findings test-first.
- [ ] Open the PR.
