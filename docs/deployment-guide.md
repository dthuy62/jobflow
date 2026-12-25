# Deployment Guide

## Hosted Backend, Local Development

Everything runs in Docker Compose, with development-only passwords.

```bash
docker compose up -d --build api worker
curl http://127.0.0.1:8080/api/v1/health
docker compose logs worker
```

This starts PostgreSQL, runs the migrations once with the owner role, then starts the API and
the worker with the app role. The worker logs a heartbeat every minute, scans the seed
companies' public job boards at 06:00 and 14:00 Vietnam time (so it needs outbound HTTPS),
every minute matches the jobs scans found new or changed and users whose preferences changed,
and 45 minutes after each scan queues new-match alerts. It only logs the pushes it would send
unless you set `JOBFLOW_FCM_KEY` to the path of a Firebase service account JSON key for the
**dev** project, kept outside the repository (for example `~/.config/jobflow/fcm-dev.json`,
mode 600). Compose mounts it read-only into the worker alone, never the API. All ports bind to
`127.0.0.1`. To rebuild the image alone, use `docker compose build migrate`, the one service
that builds it.

Starting the API also builds and starts `extractor`, the container that reads the text of an
uploaded CV. It has no network, no secrets and a read-only file system, and the API reaches it
only through a Unix socket in the `extractor-socket` volume. If `POST /api/v1/me/cv/import`
answers 503, look at `docker compose logs extractor`; it logs one line per file, with the
outcome and sizes and never the text. A line with `leftover` means a file's parser could not be
ended: the extractor then stops and Compose starts it again, by design. Stored CVs are encrypted with a key wrapped by `CV_KEY`,
a development-only value in Compose. Changing it makes every CV saved before unreadable (503),
until its user saves again.

In development the API serves the contract as Swagger UI at http://127.0.0.1:8080/docs, and
the raw document at `/openapi.json`. The page is on the API's own origin, so "Try it out"
calls the running API; press "Authorize" and paste an access token from `/api/v1/auth/guest`.
It lists every phase's routes, and those not built yet answer 404. Other environments do not
serve either route.

To check push end to end, send a test push to the device that registered last. It goes through the
real queue, worker and FCM, and prints what happened (sent to how many devices, or FCM's code):

```bash
npm run push:test
npm run push:test -- --type feed_ready
npm run push:test -- --count 5 --user <user id>
```

The same test is `POST /api/v1/dev/push` and `GET /api/v1/dev/push/{pushId}` in Swagger, for the
signed-in caller's own devices only. These routes and the script exist only in development; after
pulling a change to them, rebuild with `docker compose up -d --build api worker`.

If the push is sent but the phone gets nothing, FCM is holding it: the phone's connection to
Google has gone stale, which an emulator's does after the computer sleeps. Turn the phone's
Wi-Fi off and on (`adb shell svc wifi disable`, then `enable`) and the held pushes arrive.
`adb shell dumpsys activity service com.google.android.gms/.gcm.GcmService` shows that
connection's heartbeats and each push the phone received. A push to an app that was
force-stopped and not opened since is dropped by Android.

To run the backend's tests, start only the database:

```bash
docker compose up -d postgres
npm test -w @jobflow/backend
```

The extractor's tests run inside its image with Compose's limits, so they use the real
`pdftotext`, the real users and no network:

```bash
docker build -t jobflow-extractor:dev backend/extractor
docker run --rm --init --network none --ipc none --read-only --tmpfs /tmp:mode=0711 --cap-drop ALL --cap-add SETUID --cap-add SETGID --security-opt no-new-privileges:true --pids-limit 64 --ulimit msgqueue=0 --sysctl kernel.shmmni=0 --sysctl kernel.msgmni=0 --sysctl "kernel.sem=0 0 0 0" -e IN_CONTAINER=1 -v "$PWD/backend/extractor:/src:ro" jobflow-extractor:dev node --test --test-force-exit /src/server.test.mjs
```

Each test file creates its own database. Compose and `backend/.env.example` trust ID tokens from
the development Firebase project, `jobflow-app-dev`, so Google sign-in works locally; set
`FIREBASE_PROJECT_ID` to use another. Guests, refresh and logout need no Firebase at all. A
refused token answers 401 and logs `token refused` with the reason, such as
`ERR_JWT_CLAIM_VALIDATION_FAILED aud` for a token from another project.

To run the API outside Docker, with PostgreSQL still in Compose:

```bash
cp backend/.env.example backend/.env   # an older backend/.env needs the CV_KEY line added from the example
npm run migrate -w @jobflow/backend
npm run dev -w @jobflow/backend
```

Stop Docker when done, because it uses a lot of memory:

```bash
docker compose down
```

### Rules For A Deployed Database

- Two roles: an owner that runs migrations, and an app role with no right to change the schema.
- The owner role must own the database. Since PostgreSQL 15, only the database owner can create
  objects in `public`.
- Migrations are a separate step (`node backend/dist/db/migrate-cli.js`, with
  `DATABASE_MIGRATION_URL` and `JOBFLOW_ENV`), never run at API start. The API and the worker
  never hold the owner's URL. This step also installs pg-boss, in the `pgboss` schema, and creates
  each queue, so run it before starting a release that adds a job. A pg-boss upgrade can queue
  index builds, which this step waits for, up to 30 minutes; it fails if one fails.
- Run the worker with `node backend/dist/worker.js`, with `DATABASE_URL`, `JOBFLOW_ENV` and
  `FCM_SERVICE_ACCOUNT_FILE`: the path to a Firebase service account JSON key that may send
  Cloud Messaging (Firebase console, Project settings, Service accounts, for the production
  project). Only the worker holds it, never the API, and it is never committed. A production
  worker refuses to start without it. It
  exits 1 if it cannot run, so give it a restart policy. On SIGTERM it waits up to 30 seconds for
  running jobs, so allow it longer than that before a kill; a job cut off is retried.
- After restoring the database from a dump (`pg_dump`/`pg_restore`, or logical replication into
  a new server), start the worker before anything else matches. At start it clears the job
  change markers (`jobs.changed_xid`) the dump carried over, whose transaction ids run ahead of
  the new server's; left in place, full matches would skip those jobs. A physical backup,
  point-in-time recovery or `pg_upgrade` keeps the counter and needs nothing. To do it by hand
  with the worker stopped: `UPDATE jobs SET changed_xid = '0' WHERE changed_xid >=
  pg_snapshot_xmax(pg_current_snapshot());`
- `JOBFLOW_ENV=production` refuses a database URL that holds a development password, in both
  steps.
- Set `TRUST_PROXY` to the exact number of proxies in front of the API, and to `0` only when
  clients connect directly. Too high lets clients forge their address and dodge rate limits.
  Too low, as on most cloud hosts if left unset, puts every user under one IP limit, including
  the platform's health check.
- Limit malformed requests at the host or proxy, because the API refuses them before its own
  rate limits run.
- Do not set `CV_KEY`: production refuses it, because a key in the environment is for development.
  Until a cloud key service is added behind `KeyManager`, a production API stores and reads no CV
  (503).
- Run the extractor image (`backend/extractor`) with the limits in `compose.yaml`: no network, a
  read-only file system, no IPC namespace of its own (`ipc: none`), no capability but SETUID and
  SETGID, `no-new-privileges`, an init process, a message-queue limit of 0, the three `kernel.*` sysctls
  that turn System V IPC off, memory and process limits, and a restart policy (it stops itself when it cannot end a file's parser). It starts as
  root and runs each file's parser as a user of its own, ids 20,000 to 59,999, which the host
  must map; it refuses to start as anyone else or with any other capability. Its socket is for
  group 1000, the API image's user. Share only the socket's volume with the API, and set `EXTRACTOR_SOCKET` on the API to
  the socket's path. Without it a CV import answers 503. A host that cannot share a volume, or cannot set
  those sysctls (some managed container platforms refuse them), needs the owner: any network for this container weakens the Security baseline.
- Set `FIREBASE_PROJECT_ID` to the real project. Production refuses a `demo-` project.
- Turn off anonymous sign-in in that project: the backend creates guests itself.
- Set `JWT_SIGNING_KEYS` to `kid:secret` pairs, comma-separated, each secret at least 32
  characters (`openssl rand -base64 32`). It is a secret: anyone holding it can sign in as any
  user. Production refuses a `dev-only-` secret. To rotate, put a new pair first and keep the old
  one after it for at least 15 minutes, the access tokens' life, then remove it. Removing a key
  early only makes its holders refresh; it signs no one out.

## Wrapper, Local Development

Install and run the wrapper:

```bash
npm ci
cd career-ops-wrapper
npm run dev -- --workspace /path/to/career-ops
```

Check health:

```bash
curl http://127.0.0.1:3000/api/v1/health
```

Open API docs:

```text
http://127.0.0.1:3000/docs
http://127.0.0.1:3000/openapi.json
```

Run Android checks:

```bash
cd android
./gradlew testDevDebugUnitTest
./gradlew assembleDevDebug
```

## Wrapper Runtime Config

Configuration order is CLI flags, `.env`, then defaults.

```env
CAREER_OPS_HOST=127.0.0.1
CAREER_OPS_PORT=3000
CAREER_OPS_PAIRING_TOKEN=
CAREER_OPS_EVALUATION_PROVIDER=
```

Use localhost mode for emulator development. Use LAN/private mode only with a
pairing token.

AI offer evaluation is off until `CAREER_OPS_EVALUATION_PROVIDER=claude` is
set. Before enabling it, log in the desktop CLI once in a normal terminal
(`claude auth login`; `claude auth status` should show `"loggedIn": true`).
Each evaluation uses the desktop's Claude subscription quota. It works in
localhost and LAN mode; in LAN mode the pairing token guards it like every
other protected route, and health shows whether it is ready.

## Android Build Variants

| Variant | Purpose |
| --- | --- |
| `devDebug` | Default local development and emulator testing |
| `prodDebug` | Prod resources with debug signing |
| `prodRelease` | Release signing path, not yet a public deployment target |

`dev` allows cleartext traffic to `10.0.2.2` and `localhost` through
`app/src/dev/res/xml/network_security_config.xml`.

## Release Signing

Release signing reads:

```text
KEYSTORE_PATH
STORE_PASSWORD
KEY_PASSWORD
```

Do not commit release keystores or passwords. `android/debug.keystore` is for
debug builds only.

## Production Caveats

- The wrapper is currently local/private, not a hosted multi-user backend.
- Prod Android base URL is still a placeholder and must not be treated as a
  real production backend.
- Firebase/App Check/cloud auth are not part of the current MVP.
- Scan and AI evaluation run only on the desktop that hosts the wrapper.
