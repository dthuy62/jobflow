# CV: import a file, review the text, store it encrypted

Status: the backend is built (2026-12-25) and so is Android (2026-12-28). Builds
"CV import and encrypted storage" of phase 2 in the hosted product design
(`2026-11-02-jobflow-hosted-product-design.md`, "CV handling") and the CV parts of
the UX design (`2026-10-30-jobflow-ux-design.md`).

## Intent

The app has an "Upload your CV" button that does nothing, and the contract describes
CV routes the backend does not have. The AI evaluation of phase 3 scores a job
against the CV, so it cannot start before the CV exists.

A CV is the most sensitive data the product holds, and a CV file is the first input
from strangers that the server has to parse. So this work is mostly about two
things: reading a hostile file safely, and keeping the text unreadable to anyone
who gets the database.

## Goals

- The user picks a PDF of at most 5 MiB and gets its text to review and edit.
- The reviewed text is stored per account, encrypted so that a database dump, a
  backup or a log shows no CV text.
- A hostile file can cost one failed request and nothing else: no secrets, no other
  user's data, no network, no long outage.
- An edit is not lost when a save fails or the app is killed. The saved CV is
  read from the server each time: the app keeps no copy of it (decision 4).
- A guest's CV follows them when they sign in, and goes when the guest is removed.
  An unsaved draft follows them on the device (decision 5).

## Non-goals

- Scanned CVs (images). The user gets "use a text PDF".
- DOCX. The first release takes PDF only (owner, 2026-12-24): a second parser and
  its zip handling are not worth it yet, and Word exports to PDF.
- LLM restructuring of the text, personal-data removal before AI, the CV profile and
  its vector. Those belong to phases 3 and 4 and need nothing from this work but
  the stored text.
- Uploading in the background, or resuming an upload. See Decisions.
- Removing a CV on its own. Account deletion (phase 3) removes it.

## Anti-goals

- CV text in a log line, an error body, a metric label or a test fixture. Fixtures
  are synthetic CVs only.
- The parser running where it can reach the database, a key or the internet.
- A second copy of personal data kept "in case it is useful later".

## Decisions

### Needs the owner

1. **Keep only the text, not the original file.** This changes the hosted design
   (its data table lists the original file in object storage) and the contract
   (`importId`). See "Approaches considered". Built this way: the owner was told
   and asked for the backend to be built (2026-12-24). The Security baseline
   row "Stored files" then has nothing to apply to; this weakens no row.
2. **No background upload or save** (owner, 2026-12-24: a CV is small, so it is not
   worth it). This changes one line of the hosted design, which lists "CV upload"
   among the actions WorkManager retries. The app still never loses an edit: see
   Android, "Saving".

3. **The extractor's server runs as root, with the capabilities SETUID and SETGID
   and no other. Accepted by the owner (2026-12-25), for this container only.** The
   baseline's "Supply chain" row says "the container does not run as root", so
   this is an exception to it, for this one container. What it buys: each file's
   parser runs as a user of its own (see "Users"), which only a process with
   those two rights can arrange. The alternative keeps the row as written: one
   user that is not root for the server and every parser. Review reproduced what
   that allows (2026-12-25): a parser taken over by one file leaves a process
   behind that replaces the socket and receives every later user's PDF until
   the container restarts. Both need a PDF that can run code in `pdftotext`
   first. The exception is the safer of the two for users' files. A host that
   refuses a root container brings the question back to the owner.

4. **The app keeps no copy of the saved CV** (owner, 2026-12-28). This changes the
   hosted design, which said the app keeps a local copy for offline viewing. The
   device then holds CV text only while there is an unsaved draft. The cost: with
   no network the card shows an error with Retry, and the saved text cannot be
   opened. Review found the gap between the goal and the code; the owner chose
   the code.
5. **A guest's unsaved draft moves to the account when they sign in** (owner,
   2026-12-28; built the same day as a change of its own). Review had reproduced the
   loss: signing in from a guest session cleared `cv_drafts` with the rest of the
   local data, and the server never had that text. The owner asked for the fix at
   its root, not for the draft alone: when the backend says it merged the guest, the
   guest's local data changes owner instead of being cleared (Android ADR 23), which
   also keeps tracker marks not sent yet. A guest the backend did not merge is still
   cleared.

### Builder's

- Upload goes through the API in one request. Chunked, resumable and
  direct-to-storage uploads are for files of tens of megabytes. A typical CV is
  100 to 500 KB; resending it costs seconds.
- `PUT /me/cv`: the last write to reach the server wins. One person edits one
  document, so the tracker's "newest change by the user" rule is not needed yet.
- Cut as more than this needs (2026-12-24): a list of keys with rotation in the
  development adapter, a multipart upload, key calls moved outside the merge's
  transaction, a streamed request body and its own timeout on Android, and a save
  retried when the app next opens.
- A limit on imports was cut with those and came back in review (2026-12-25): one
  guest sending slow files kept both of the extractor's places, so no one else
  could import. See the limits under `POST /me/cv/import`.

## Approaches considered (what the server stores)

| | A. Text only (recommended) | B. Text and the original file (hosted design) |
| --- | --- | --- |
| Stores | PostgreSQL | PostgreSQL and object storage |
| Import | stateless: file in, text out, nothing kept | a pending import held 24 h under `importId` |
| New parts | none | `BlobStore`, MinIO, an S3 client, an expiry job, caps on pending imports per address and in total |
| Failure cases | one transaction covers every write | the two stores disagree after any failure between them; guest removal, merge and expiry each need a file clean-up that can itself fail |
| Personal data held | the text the user reviewed | also the file: photo, address, signatures, document metadata |

No planned feature reads the original. The tailored CV PDF ("later, paid") is made
from the text. A better extractor later can ask the user to upload again. So B
adds the hardest part of the design and the largest breach exposure for nothing
the product uses.

B becomes right if a feature needs the file itself, for example "send my CV as it
is to the employer". It can be added then without changing A's tables.

The rest of this document describes A.

## Contract

Changes in `packages/contract` (then `npm run gen`, and the Android DTOs):

- `CvImportDto`: `{ markdown }`. `importId` goes.
- `CvUpdateRequest`: `{ markdown }`. `importId` goes, and `PUT /me/cv` loses 409.
- `POST /me/cv/import`: the body is the file itself, not a multipart form. Nothing
  is stored. 429 is the general rate limit and the import's own limits (see
  `POST /me/cv/import`), one code and shape for all. New: 503 when the extractor
  is busy or down (retryable).
- PDF only: DOCX leaves the import's summary and its 415 text.
- Unchanged: the 5 MiB cap, 413, 415, 422 `CV_UNREADABLE`, `GET /me/cv` with 404,
  the optional Play Integrity header (required from phase 3).

No app with these routes has shipped, so nothing has to stay compatible.

## Backend

### Extractor: a container that only reads files

```
API ──unix socket──► extractor (no network, no secrets, read-only)
                        └─ one child process per file: pdftotext
```

- **Where:** `backend/extractor/`: a Node server with no npm dependencies and its
  own Dockerfile (Debian 13 slim with `poppler-utils`, a release ahead of the
  backend image because Debian 12 holds a poppler from 2022; security updates applied at
  build as the backend image does).
- **Container limits** (Compose): `network_mode: none`, `read_only` with nowhere
  to write and nothing to leave in the kernel (`ipc: none` takes `/dev/shm` away,
  a message-queue limit of 0 the POSIX queues, and three `sysctls` set to 0 the
  System V shared memory, queues and semaphores), `cap_drop: ALL` but for SETUID and SETGID,
  `no-new-privileges`, memory 256 MB, `pids_limit`, one CPU, an open-file limit,
  the default seccomp profile, no environment secrets, no Docker socket,
  `restart: unless-stopped`. Its only volume holds the socket, shared with `api`.
- **Users:** the server is root with those two capabilities only, and does not
  start with any other set, so a host that forgot to drop the rest gets no root
  server with all of them. It uses them for one thing: each file's parser runs
  as a user of its own with no capability, a different id for each of 40,000
  files in a row (ids 20,000 to 59,999, inside what a host with a user namespace
  maps). That user owns nothing. It cannot signal the server, remove or replace
  the socket (root owns its directory), connect to the socket (only the API's
  group may, so a parser cannot send the server a file of its own), or reach
  another file's parser. Review showed why this is needed (2026-12-25): with one
  user for everything, a parser taken over by a file could leave a process
  behind that replaced the socket and received every later user's file. Root is
  an exception to a Security baseline row: see "Needs the owner", 3.
- **Why a socket:** with no network the container cannot be reached, or reach
  anything, by IP. A host that cannot share a volume would use a private network
  with no route out; that is weaker and needs the owner.
- **Per file:** the server starts a child (`pdftotext -enc UTF-8`) and sends it
  the bytes on stdin, so no file is ever on disk. It reads at most 2 MB of output
  and waits at most 3 s (a CV takes well under one). Then, whatever happened,
  every process of that file's user is killed, by a process of that same user,
  since the server has no right to signal one. That process, the guard, is
  started before the parser and waits: started afterwards, a parser taken over
  by its file could stop it half way and hang the server (review, 2026-12-25).
  The server itself never parses the file. So a parser taken over by a file sees
  that one file and ends with it.
  A hostile parser can still kill or stop its guard, or rewrite its memory so that
  it ends as if all went well (review, 2026-12-25), since the two are one user. So
  the server does not take the guard's word: it reads the process list for that
  user's id. If a process is still there after 1 s, it answers, logs `leftover`
  and stops; Compose starts a new container, which has no processes. Imports answer 503 for the second or so that takes. So the
  most one hostile file costs is its own request and a short pause for others.
- **Load:** two files at a time. More get 503 at once; the API does not queue. A
  child that cannot start is 503 too: that is not the file's fault.

The API side is a port, `CvExtractor.extract(bytes)`, so API tests use a
fake and the extractor's own tests run in its container.

### `POST /me/cv/import`

1. The raw body, with the route's `bodyLimit` at 5 MiB: Fastify counts the bytes as
   they arrive and answers 413 past the limit, whatever `Content-Length` says. No
   multipart, so no new dependency.
2. The request must declare `application/pdf`, as the contract says, and the first
   bytes must be `%PDF-`. Either one missing gets 415: the declared type and the
   file's name are the client's claim, the bytes are checked.
3. Extract. A timeout, a crash or an over-long output is 422, the same as a scan:
   the user cannot do anything different.
4. Clean the text: valid UTF-8, no control characters but newline and tab, runs of
   blank lines collapsed. Under 200 characters that are not spaces gets 422. Over
   the 200,000 limit gets 413.
5. Answer `{ markdown }`. Nothing is written anywhere.

Limits: the general rate limits; one import at a time from a user (until the
extractor is done with the file, also when the client has hung up) and 10 a minute
from an address, with 429 for more (by address because a guest account is free and
an address is not); the extractor's two files at a time, which bounds the total
cost however many guests there are; and at most 8 users' files held by the API at
once (each is in memory while it arrives), with 503 for more. The API waits 8 s
for the extractor's whole answer. Guests may import, as the hosted design says,
because it costs CPU only and no AI. What is left: someone with several addresses
can still crowd out imports for a while. Imports then answer 503, and nothing
else is affected.

### Encryption

```
KEK (KeyManager) ──wraps──► data key, new on every write ──AES-256-GCM──► CV text
```

- **Port** `KeyManager`: `wrap(key, userId)` gives opaque bytes; `unwrap(bytes,
  userId)` gives the key back. Which key wrapped it is the adapter's business,
  inside those bytes.
- **Development adapter:** one key from `CV_KEY`, a value that must start with
  `dev-only-` so a real secret cannot be put there. The config refuses any
  `CV_KEY` in production.
- **Production adapter:** a cloud KMS, written when the host is chosen ("Before
  public release"). Until then production cannot store a CV, on purpose.
- **Table** (migration `0010_cv.sql`), `ON DELETE CASCADE` from `users`:
  `cvs (user_id PK, wrapped_key, nonce, ciphertext, updated_at)`.
- **Each write** makes a new 256-bit data key and nonce, and binds the user id as
  authenticated data, so a row copied to another user does not decrypt. The wrapped
  key sits beside the data it protects. A key that encrypts once has no nonce or
  usage limit to track, no key is shared by two users, and no separate key table
  is needed (Google's envelope-encryption guidance; the hosted design's "per-user
  data key" becomes per CV, which is still one per user).
- **What this protects:** a dump, a backup, a SQL injection that reads `cvs`, and a
  log all show ciphertext. Deleting a user's key row makes every older copy of
  their CV unreadable, as far as the row itself is gone from backups.
- **What it does not:** an attacker who runs code in the API holds both the
  database and the KEK.
- shortcut: the data key is unwrapped on every read, with no cache. Upgrade when
  phase 3 reads the CV for each evaluation.
- `CV_KEY` in the environment is for development only. OWASP's guidance is to
  keep keys out of environment variables and config, in a key service.

### `GET` and `PUT /me/cv`

`PUT` validates, encrypts and upserts, and returns `{ markdown, updatedAt }`. `GET` decrypts, or 404.
A row that does not open (changed, copied from another user, or wrapped by another
key) answers 503 and is logged; saving again replaces it.
Both use only the authenticated user id, and have the "user A cannot read or
change user B's CV" test the Security baseline asks for.

### Guest merge and guest clean-up

- **Merge:** a new step in `GUEST_MERGE_STEPS`. If the member has no CV, decrypt
  the guest's and encrypt it again for the member, with a new key bound to the
  member's id; otherwise the guest's is dropped. A guest's CV that cannot be
  opened fails the merge, which then changes nothing: dropping it instead would
  lose a CV whenever the key service is down for a moment.
- **Clean-up:** `cvs` is one row per user and cascades with the `users` row. It
  does not join `PURGED_FIRST`.

### Logging

Routes log the outcome, sizes and timings, never text. The extractor's stderr can
quote the file, so only the exit reason (ok, timeout, crashed, too long) leaves it.
The API logs an extractor failure by its type and code, not its message.

## Android

### Picking and uploading

- `ActivityResultContracts.OpenDocument` with the PDF type: the system picker, no
  storage permission.
- The file is read into memory, and the read stops one byte past 5 MB: a longer
  file shows the message without being sent. The size a document provider reports
  (`OpenableColumns.SIZE`) is its own claim and may be missing, so it is not used.
- The upload runs in the ViewModel's scope, so it survives rotation. If the app is
  killed, the user picks the file again: the next step needs them at the screen.
- shortcut: leaving the tab while the file is being read also ends the read, with
  no message; the user picks again. Move the read to the application's scope if
  users report it.
- A picked file that cannot be opened or read (deleted, access withdrawn, a
  provider that fails) says so with Retry. What the provider throws carries the
  file's address, so it is not logged or reported.
- shortcut: the import uses the shared 30 s call timeout. A large file on a slow
  network fails with Retry. Give the call its own timeout if that shows up.
- Errors use the existing codes: 413 and 415 "PDF, at most 5 MB", 422 "use a text
  PDF", 429 and 503 "try again shortly" with Retry, no network with Retry.
- Importing is safe to repeat: it stores nothing, so no idempotency key is needed.

### Review and saving

- A review screen shows the extracted text in an editable field, with Save. It also
  opens from Hồ sơ to read or edit the stored CV.
- Room table `cv_drafts` (one row per user: `ownerUserId`, `markdown`) holds only
  text the server does not have yet: read from a PDF, or edited. Every edit is
  written there at once (while one write runs, only the newest text waits), so a
  kill or a failed save loses nothing.
- Save writes the draft, sends `PUT /me/cv`, and deletes the row on success, so the
  saved CV itself is never kept on the device: reading it again needs the network.
  On failure the row stays, the screen says why, and Save sends it again. A draft
  left unsaved is shown as unsaved on the card and the next time the screen opens.
- The draft wins over the saved CV, so it must be possible to drop it: the review
  screen has "Discard changes", which asks first. Text edited down to nothing is no
  draft either: the row is deleted, since it could not be saved and would hide the
  saved CV.
- Picking another PDF replaces the draft. The card offers it only when there is no
  unsaved draft to lose: with no CV, over a saved CV ("Replace"), or when the saved
  CV cannot be loaded (so a stored CV that no longer opens can still be replaced).
  A failed pick's Retry goes once a draft appears, for the same reason. On the card
  for a CV that cannot be loaded, a failed pick shows its reason only: that card's
  Retry reloads the CV, and the user picks the file again.
- The field takes at most the contract's 200,000 characters: `PUT /me/cv` refuses
  more, and a row of a few megabytes cannot be read back from the table.
- shortcut: nothing retries a save in the background. Upgrade to the
  `TrackerSyncWorker` pattern if users report saves that never arrive.
- The table is cleared with the user's other data on sign-out and user switch
  (`clearAllTables`). A guest the backend merged into the account is not a user
  switch: the row changes owner (decision 5).

### Protecting the local copy

- It lives in the Room database, in internal storage: other apps cannot read it,
  and Android 10 and later encrypt that storage.
- `data_extraction_rules.xml` already keeps the whole database out of cloud backup
  and device transfer (checked), which `allowBackup="false"` alone does not on some
  manufacturers' devices.
- No extra encryption with an Android Keystore key. Android's guidance treats
  internal storage as enough for private data, and the extra layer only helps when
  the database file leaves the device, which the backup rules prevent. If that
  changes, use the Keystore with AES-GCM directly: Jetpack Security
  (`EncryptedFile`, `EncryptedSharedPreferences`) was deprecated in 1.1.0.
- No CV text in logs. The app has no HTTP body logging, and release builds report
  errors only (checked).
- The file name and type the picker reports are not trusted and not used; the
  server decides the kind from the bytes.
- No `FLAG_SECURE` on the review screen: users have good reasons to screenshot
  their own CV.

### Strings

In the one `strings.xml` per locale.

## Testing

- **Extractor, in its container:** a text PDF (synthetic), a scan, a truncated
  file, a child that runs past the timeout, an output over the cap, three files at
  once (the third gets 503). And that the container cannot open a socket to
  anything.
- **Import route:** 413 at the byte the limit is passed, kind by content with a
  lying name and type, each extractor outcome, the rate limit.
- **Encryption:** the stored bytes do not contain the text; a row moved to another
  user fails; a tampered byte fails; two saves of the same text differ; the
  production config refuses a development key.
- **CV routes:** user A and user B; 404 before the first save.
- **Merge and clean-up:** member without a CV gets the guest's, readable as the
  member; member with a CV keeps theirs; a removed guest leaves no row in `cvs`
  (the existing "every table with a `user_id`" test covers it).
- **Android:** size check, error mapping, edit survives process death, an unsaved
  draft is shown as unsaved, data cleared on sign-out. Roborazzi for the review
  screen.

## Delivery

Two PRs, each reviewed with `review-change`:

1. Backend, in one PR so Android can integrate against all of it: the contract
   change, `KeyManager`, `cvs`, `GET`/`PUT /me/cv`, merge, the extractor container
   and `POST /me/cv/import`.
2. Android: picker, upload, review, Room copy.

Docs to update along the way: the hosted design (data table, CV handling,
WorkManager line), `docs/system-architecture.md`, `docs/deployment-guide.md`
(`CV_KEY`, the extractor service), `AGENTS.md` (the new folder).

## Sources

Read on 2026-12-24. The owner's study note, with what each says, is kept outside
the repo.

- Android: [security best practices](https://developer.android.com/privacy-and-security/security-best-practices),
  [app-specific storage](https://developer.android.com/training/data-storage/app-specific),
  [Auto Backup](https://developer.android.com/identity/data/autobackup),
  [Keystore](https://developer.android.com/privacy-and-security/keystore),
  [Jetpack Security releases](https://developer.android.com/jetpack/androidx/releases/security),
  [documents and files](https://developer.android.com/training/data-storage/shared/documents-files),
  [log info disclosure](https://developer.android.com/privacy-and-security/risks/log-info-disclosure).
- OWASP: [API Security Top 10 2023](https://api-security.owasp.org/editions/2023/en/0x11-t10),
  cheat sheets for [file upload](https://cheatsheetseries.owasp.org/cheatsheets/File_Upload_Cheat_Sheet.html),
  [cryptographic storage](https://cheatsheetseries.owasp.org/cheatsheets/Cryptographic_Storage_Cheat_Sheet.html),
  [key management](https://cheatsheetseries.owasp.org/cheatsheets/Key_Management_Cheat_Sheet.html),
  [logging](https://cheatsheetseries.owasp.org/cheatsheets/Logging_Cheat_Sheet.html) and
  [Docker](https://cheatsheetseries.owasp.org/cheatsheets/Docker_Security_Cheat_Sheet.html).
- Google Cloud: [envelope encryption](https://docs.cloud.google.com/kms/docs/envelope-encryption).

## Left to the builder

- Settled in the backend PR: `pdftotext` reads in reading order (`-layout` keeps
  columns side by side, which makes a CV unreadable as text), with no page limit,
  since the output cap bounds it. CI builds the extractor image and runs its tests
  inside it with no network.
- Open: the review screen's layout, within the UX design.
