# Dev push test: Swagger, terminal and a Settings button

Status: draft, waiting for the owner (2026-12-20)

## Why

Today the only way to see a push arrive is to wait for a scan or a preference save, then read the worker's log to
learn whether FCM took it. The owner wants to send one on demand and see the outcome at once, from three places:
Swagger, the terminal ("one command, done") and a button in the dev app's Settings.

## Goals, non-goals, anti-goals

- Goal: one test push through the **real path** (queue → worker → FCM → app), with its outcome visible: queued,
  sent to N devices, a dead token dropped, or FCM's error code.
- Goal: the two message types that exist (`new_matches` shows a notification, `feed_ready` refreshes silently).
- Non-goal: a new message type, custom text, sending to someone else, a production admin tool.
- Anti-goal: anything that lets a production user, or any user, push to another user. This tool not existing in
  production is the point, not a setting.

## Approaches

| | How | Trade-off |
| --- | --- | --- |
| **A (chosen)** | Dev-only API routes queue a `push.send` job for the caller and report its result; the terminal script and the app button use the same path | One path for all three; the API still never holds the key |
| B | The API sends to FCM itself | Breaks "only the worker holds the key" |
| C | Script only, straight into the queue | No Swagger, no app button |

## Design

### Backend and contract

- `POST /api/v1/dev/push`, body `{ "type": "feed_ready" }` or `{ "type": "new_matches", "count": 3 }` (the existing
  push message schema). Signed in; queues `push.send` for **the caller only** (the user comes from the access token,
  never the body); `202 { "id": "<job id>" }`. Limited by the existing per-user rate limit.
- `GET /api/v1/dev/push/{id}`: `{ "id", "state": "queued" | "sending" | "sent" | "failed", "sent": n,
  "removedTokens": n, "error": "<FCM status or code>" | null }`. A job of another user, or not a `push.send`, is
  `404`, the same as a missing one.
- Both are registered only when `JOBFLOW_ENV=development`, like `/docs` (`server.ts`). In production they do not
  exist (`404`), and a test in the contract suite says so.
- `sendPush` returns what it did (`sent`, `removedTokens`); the worker returns it as the job's output, so the status
  route reads it from pg-boss. A failure keeps FCM's status and codes, never the token or the key.
- `JobQueue.enqueue` returns the job id, and the queue port gains `status(job, id)`. Other callers ignore the id.
- No new push type: the test is the same message a real user gets.

### Terminal

- `npm run push:test` at the repo root, optional `-- --type feed_ready` or `-- --count 5` (default
  `new_matches`, count 3).
- Runs inside the running worker container (`docker compose exec worker …`), so it needs no token or login. It picks
  the user whose device registered last, or `--user <id>`, queues the job, waits up to 20 s for it, and prints one
  line: `sent to 1 device (user 75985a92…)`, or the error. Refuses to run unless `JOBFLOW_ENV=development`.

### Android (dev flavor only)

- Settings shows a **Developer** group, from the `dev` source set only, so a prod build does not contain it:
  - a row "Send test notification" with a small button, and a choice of *New jobs* (notification) or *Silent
    refresh*;
  - a status line under it: `Queued…` → `Received on this phone` when this phone's push service gets the message.
- No polling: the phone receiving the message is the proof. Only if nothing arrives within 20 s does the app call
  `GET /dev/push/{id}` once and show what the server knows (`Sent to 1 device, not received here` or
  `Failed: SENDER_ID_MISMATCH`).
- Notification permission off: the row says so and links to the system setting, since `new_matches` would arrive but
  not show.

## Left to the builder

Names, file placement, the exact strings, the status line's look (Material 3, the existing `JobFlowListItem`).

## Delivery

One PR for backend, contract and script; one for Android. The backend one first, since the button calls it.
