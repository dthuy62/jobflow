# FCM push: new-job alerts and feed-ready signal

Status: approved by the owner, 2026-12-20. Extends the hosted product design
(`2026-11-02-jobflow-hosted-product-design.md`, "Notifications and background
work on Android", phase 2 "new-job push") and the feed design
(`2026-12-15-feed-stage1-design.md`).

## Intent

Two things the app cannot do today:

1. **Know when a preference change has been matched.** After a save the server
   matches in a worker, and the app polls every 10 seconds for up to 5 minutes
   until the feed is ready. The owner rejects polling here. The server should
   tell the app.
2. **Tell a user about new matching jobs while the app is closed**, so that
   opening the app shows them at once, with no wait.

The owner also wants the background pieces built the way a production Android
app would build them, and to learn WorkManager properly along the way.

## Goals

- The server pushes over FCM:
  - `feed_ready`: a data message after a preference change has been matched.
    No visible notification.
  - `new_matches`: after a scheduled scan has been matched, to each user with
    matches they have not been told about. The app shows "N new jobs match you".
- Job scans run **twice a day**, at 06:00 and 14:00 Vietnam time (UTC+7).
  Owner's reason: a posting stays open for days to weeks, so seeing it within
  half a day is enough, and fewer scans mean at most two alerts a day with no
  caps or quiet-hour rules.
- A preference save is matched within seconds, not on the next minute sweep.
- The app syncs the feed into Room when a push arrives, through WorkManager, so
  the Job tab opens on fresh data. The 3-hour periodic sync goes.
- The app registers its FCM token with the server and keeps it current.

## Non-goals

- Evaluation progress pushes and Live Updates (phase 3). The message format
  leaves room for them.
- Follow-up reminders (`followup`, next phase).
- Per-user notification settings beyond Android's own (the app's notification
  channel can be turned off in system settings).
- Push on devices without Google Play services. They keep working by syncing
  when the Job tab opens and from the Refresh action on the matching message.
- iOS.

## Anti-goals

- More than two `new_matches` alerts per user per day, or one at night.
- A push that carries personal data or job content. Payloads carry a type and a
  count only; the app reads everything else from the API.
- The app asking the server to scan or match. Scans are server-scheduled and
  shared by all users (hosted design: "WorkManager does not schedule scans").
- Polling the feed after a save.

## Approaches considered

### How the app learns the feed is ready after a save

| Approach | Trade-off | Verdict |
| --- | --- | --- |
| Match inside `PUT /me/preferences` and answer when done | No signal needed, but about 1.1 s of CPU per save on the API's single Node thread (measured, 17,827 open jobs) and growing with the index; every other request waits behind it | Rejected by the owner |
| Polling with backoff (2 s, 4 s, 8 s) | Simple and stateless, 1–2 requests | Rejected by the owner: not the practice wanted |
| SSE or WebSocket | Needs a worker-to-API signal (`LISTEN/NOTIFY`), held connections, and reconnect handling on mobile networks, for a 3-second event | Rejected: too much for the need |
| **FCM data message** | Needs the FCM credential and token registration, which new-job alerts need anyway; delivery is not guaranteed | **Chosen** |

### How often to alert about new jobs

The owner's call replaced the options (send at once with a 4-hour cap, a daily
digest, or a hybrid): scan twice a day and alert once after each scan.

### How the backend sends to FCM

| Option | Trade-off |
| --- | --- |
| `firebase-admin` | Official, but a large dependency that also brings Firestore, Storage and others the backend does not use |
| **`google-auth-library` + FCM HTTP v1 over `fetch`** | Official Google auth, small; the send itself is one HTTPS call | 
| Sign the OAuth JWT with `jose` (already a dependency) | No new dependency, but hand-written credential exchange is easy to get subtly wrong |

Builder's call, made when building: `jose`, already a dependency, signs the
JWT bearer grant. `google-auth-library` was not installed in the workspace and
would add a dependency tree for one token exchange; the exchange is short and
its tests pin the claims, the token reuse and the error handling.

## Design

### Message contract

Push payloads are part of the contract between backend and app, so they live in
`packages/contract` (new `push.ts`), documented in `contracts/`:

```ts
// data-only FCM messages; every value is a string, as FCM requires
{ type: "feed_ready" }
{ type: "new_matches", count: "3" }
```

Data-only, never FCM `notification` messages: the app builds the visible
notification itself, so its text comes from `strings.xml` in the user's
language, and the app can sync before or while showing it.

Priority: `new_matches` is high priority, since it always leads to a visible
notification. `feed_ready` is normal priority: the user has just saved and the
device is awake, and Android deprioritises high-priority messages that show
nothing.

### Backend

**Scan schedule.** `SCAN_CRON` becomes twice daily: `0 23,7 * * *` in UTC,
which is 06:00 and 14:00 UTC+7. The cron stays in UTC with a comment;
pg-boss's `tz` option is an equal alternative left to the builder.
`feed.match-due-jobs` keeps running every minute; with nothing due it costs one
query.

**Notify after a scan.** A new scheduled job, `feed.notify-new-matches`, runs 45
minutes after each scan (`45 23,7 * * *` UTC). That leaves the fan-out of
company scans and the minute-by-minute due-job matching time to finish. It:

1. selects users with at least one device who have at least one open-job match
   whose `matched_at` is later than both `feed_state.notified_at` and
   `feed_state.opened_at`: something they have neither seen nor been told about;
2. for each, counts **every** open-job match newer than `opened_at`, the same
   number the feed's `newCount` shows, and enqueues one `push.send` job with it;
3. sets `notified_at = now()` for those users.

Owner's call on the number: the alert replaces the previous one on the device,
so it shows the total the user will find on opening the app. Example: 5 new at
06:00, ignored, 2 more at 14:00: the 14:00 alert says 7, as the Job tab does.
With nothing found since the last alert there is no alert, even if older
matches are still unseen. Matches made by the user's own preference edit are
normally seen (the user is in the app), so they are not announced later. A scan
that runs late leaves its matches to the next notify run.

**The seen marker.** `opened_at` is a read marker: it moves when the app tells
the server the user has seen the feed (`GET /feed` with `markSeen=true`), not
when a given screen opens. Which screen sends it is the app's choice, so moving
the feed in the UI changes only the caller. Today `markSeen` defaults to `true`,
so a new caller that forgets the parameter (a widget, a background sync) would
wrongly mark the feed seen and break both the badge and the alerts. This design
**flips the default to `false`** (owner's call): only the code that shows the
feed to the user sends `markSeen=true`. Contract, OpenAPI, backend route and the
Android `syncAndMarkSeen` call change together. No app is released, so no older
client relies on the old default.

**Match on save.** `PUT /me/preferences` enqueues `feed.match-user` for the new
version right after the save commits, keyed by user and minute
(`matchSoonKey`, found in review: a key with the version let one user saving
in a loop queue a full match per save). A later save in that minute is left to
the sweep. The API gets a send-only pg-boss client: the queue adapter
already has a `client` role for this (no schedules, no supervision, no
migrations), as the hosted design's "stateless API, work in a queue" intends.
It is started and stopped with the API's pool. If the enqueue fails the save
still succeeds; the sweep picks the user up within a minute. The every-minute `feed.match-pending` sweep stays as the
safety net. Measured: the worker picks the job up within 1 s and matches in
about 1.1 s.

**`feed_ready`.** After a `feed.match-user` job, when the saved preferences are
matched, the worker enqueues `push.send` with `feed_ready` keyed by that saved
version: each matched version is told once, a retry after a failed enqueue still
tells, and so does the job of a first save that matched a second save made in
the same minute (whose own job the per-minute key dropped; found in review).

**`push.send` job.** Payload: user id and message. Loads the user's devices
and calls `PushSender.send(token, message)` for each.
- `UNREGISTERED` or `INVALID_ARGUMENT` (our payload is validated): delete that
  device row. Nothing else deletes: `SENDER_ID_MISMATCH` (a service account of
  another project) and a 404 without `UNREGISTERED` fail every send alike, and
  deleting on them would wipe every device (found in review).
- Every other answer fails the job, pg-boss retries with backoff (3 tries), and
  the failure log carries the HTTP status and FCM's codes, never the token.

Sending through the queue keeps FCM calls out of request handlers and out of the
matching transaction.

**Port and adapters.**

```ts
interface PushSender {
  send(token: string, message: PushMessage): Promise<PushResult>; // "sent" | "invalid-token"
}
```

- `FcmPushSender`: FCM HTTP v1, `POST
  https://fcm.googleapis.com/v1/projects/{project_id}/messages:send`, the
  project from the service account, bearer token from the JWT bearer grant
  signed with `jose`, plain `fetch` with a timeout. The
  SSRF-guarded fetch is not needed: the host is fixed, not user input.
- `LogPushSender`: logs the message type and a token fingerprint. Used when no
  credential is configured, so development runs without Firebase secrets.

**Config.** New optional `FCM_SERVICE_ACCOUNT_FILE` (path to the service
account JSON), read by the worker only, since only the worker sends; the API
never holds it. A production worker refuses to start without it. Nothing is
deployed to production yet, so this blocks no merge; the owner creates the
service account (Firebase Cloud Messaging API, messaging scope) when the first
deployment is set up, and `docs/deployment-guide.md` gets the step. Never committed; a dev
project key stays on the developer's machine. AI agents get no production key
(workspace rule).

**Devices.** Implement the contract's existing `PUT` and `DELETE
/api/v1/me/devices/{installationId}` (phase 2, already specified): upsert by
(user, installation); remove other users' rows holding the same token; keep at
most `DEVICE_MAX_PER_USER` (10), dropping the oldest. `DeviceRepository` gains
`upsert`, `listTokens` and `removeToken`.

**Data.** Migration `0007`: `feed_state.notified_at timestamptz`.

### Android

**Boundary.** FCM is a Firebase SDK, and today the architecture test allows
Firebase only in `data.auth.firebase`. This design adds one adapter package,
`data.push.firebase`, holding the `FirebaseMessagingService` and the token
source, and widens the Konsist rule to those two packages. Nothing else imports
Firebase. Approved by the owner: one adapter per SDK concern, so the auth
package does not also carry push.

**Dependency.** `firebase-messaging` from the existing Firebase BoM, version in
`libs.versions.toml`.

**`JobFlowMessagingService`** (`data.push.firebase`):
- `onNewToken`: enqueues the token registration work.
- `onMessageReceived`: parses the payload with the contract's message types;
  unknown types are ignored, so older apps survive new ones.
  - `feed_ready` → enqueue the feed sync.
  - `new_matches` → enqueue the feed sync with `alert` set; the worker notifies
    after a successful sync.

The service does no network work itself: FCM gives about 20 seconds per message,
and work done there is lost if the process dies.

**Work #1: register the token** (`RegisterDeviceWorker`, `data.push`).
- One-time work, unique name `register-device`, policy `REPLACE` (the newest
  token wins).
- Constraint: network connected. Exponential backoff.
- Calls `PUT /me/devices/{installationId}` with the token. The installation id
  comes from the existing `FirebaseInstallationIdSource`.
- Enqueued on `onNewToken` and each time a user is signed in, app start
  included (sign-in, guest start, a cold start with a session), so a lost
  registration repairs itself. One `PUT` per cold start is cheaper than
  remembering the last token.
- Logout already sends the installation id and the server drops the row.

**Work #2: sync the feed after a push** (`FeedSyncWorker`, changed).
- From periodic to one-time, expedited, with
  `OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST`.
- Unique name `feed-sync-on-push`, policy `REPLACE`: a push that arrives while
  a sync is queued or running starts one fresh sync, which reads the newest
  matches, so a push is never dropped (`KEEP` would drop it, and the running
  sync may have read the feed before the new matches). The cache write is one
  transaction, so a cancelled run leaves no partial feed.
- A `new_matches` push sets the worker's `alert` input; the worker posts the
  notification only after a successful sync, with the unseen count the server
  answered. A failed sync (signed out while offline, the server kept the
  device) shows nothing. Accepted limit: a `feed_ready` push that replaces a
  `new_matches` sync still waiting (offline) drops that scan's alert; the
  feed itself is still synced.
- Constraint: network connected. Keeps today's retry rules.
- Below API 31 expedited work runs as a foreground service, so the worker
  implements `getForegroundInfo()` with a quiet "Updating jobs" notification.
- The app cancels the old periodic work (`cancelUniqueWork("feed-sync")`) at
  each start; once it is gone this is a no-op.
- Below API 31 the foreground service type is `dataSync`, declared in the
  manifest.

**Feed screen.** The polling loop in `FeedViewModel` goes. The screen already
observes Room, so when the sync after `feed_ready` writes the cache, the Job tab
moves from "matching" to the new feed by itself. The tab still syncs when it
is shown (each time, so the server's seen marker moves with every visit), from
a Refresh action on the matching message, and from a pull to refresh on the
list (Material 3 Expressive's loading indicator; a screen reader gets it as an
action on the list). While the new choices are matched, the old jobs stay on
screen under an "Updating your jobs" card with a wavy progress line, and the
rows animate into place when the new feed lands. Without a push (no Play
services, or a lost message) a user who stays on the tab sees that card until
they pull to refresh or come back to the tab. A rotation is not a visit:
the screen tells the ViewModel it stopped for a configuration change, and the
next show neither syncs nor marks seen, so the "new" count stays.

**Notification.**
- Channel "New jobs", default importance, created at app start.
- Text from `strings.xml`: "N new jobs match you", tapping opens the Job tab.
- One notification id, so a second alert replaces the first.

**Permission.** `POST_NOTIFICATIONS` (Android 13+) is asked once the user has
saved preferences and first sees a feed, with a line saying why ("Get told when
new jobs match"). If declined, data messages still arrive and keep the feed
fresh; only the visible alert is missing. Not asked again by the app.

### Testing

- Backend:
  - the notify job picks the right users (new since notified and since opened,
    with a device) and sends the unseen total, not the count since the last
    alert;
  - `GET /feed` without `markSeen` leaves `opened_at` alone;
  - `push.send` deletes invalid tokens and retries 5xx;
  - save enqueues a match;
  - `feed_ready` is sent only when a match was written;
  - the FCM adapter against a stubbed HTTP server.
- Android:
  - `TestListenableWorkerBuilder` for both workers (success, retry on network
    errors);
  - `WorkManagerTestInitHelper` for the enqueue policy (`REPLACE`: a second
    enqueue leaves one live sync, not the first one);
  - the payload parser, including unknown types;
  - the Konsist rule for the new package.
- Manual: send a test message from the Firebase console to a debug build.

### Delivery

Two PRs, backend first, because the app depends on its contract:

1. **Backend + contract:** scan schedule, match on save, devices routes, push
   messages in the contract, `markSeen` default flipped, `PushSender` with both
   adapters, `push.send`, `feed.notify-new-matches`, migration.
2. **Android:** on top of PR #81 (edit preferences): messaging service, both
   workers, feed polling removed, explicit `markSeen=true`, notification
   channel and permission, boundary rule.

`docs/system-architecture.md` and the feed spec's schedule line change with PR 1.

## Left to the builder

- UTC cron with a comment, or pg-boss `tz`.
- Exact FCM error mapping beyond the cases above.
- Where in the onboarding flow the permission prompt sits, within "after first
  feed".
- The foreground notification text for expedited work below API 31.
