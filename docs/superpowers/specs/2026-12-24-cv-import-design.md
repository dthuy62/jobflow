# CV: import a file, review the text, store it encrypted

Status: draft, waiting for the owner (2026-12-24). Builds "CV import and encrypted
storage" of phase 2 in the hosted product design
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

- The user picks a PDF or DOCX of at most 5 MiB and gets its text to review and edit.
- The reviewed text is stored per account, encrypted so that a database dump, a
  backup or a log shows no CV text.
- A hostile file can cost one failed request and nothing else: no secrets, no other
  user's data, no network, no long outage.
- The app keeps a copy for offline reading, and an edit is not lost when a save
  fails or the app is killed.
- A guest's CV follows them when they sign in, and goes when the guest is removed.

## Non-goals

- Scanned CVs (images). The user gets "use a text PDF".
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
   (`importId`). See "Approaches considered". Recommended. The Security baseline
   row "Stored files" then has nothing to apply to; no row is weakened.
2. **No background upload or save** (owner, 2026-12-24: a CV is small, so it is not
   worth it). This changes one line of the hosted design, which lists "CV upload"
   among the actions WorkManager retries. The app still never loses an edit: see
   Android, "Saving".

### Builder's

- Upload goes through the API in one request. Chunked, resumable and
  direct-to-storage uploads are for files of tens of megabytes. A typical CV is
  100 to 500 KB; resending it costs seconds.
- DOCX stays, because the contract already promises it and many CVs are DOCX.
- `PUT /me/cv`: the last write to reach the server wins. One person edits one
  document, so the tracker's "newest change by the user" rule is not needed yet.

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
- `POST /me/cv/import` summary: nothing is stored. 429 means too many imports by
  this user. New: 503 when the extractor is busy or down (retryable).
- Unchanged: the 5 MiB cap, 413, 415, 422 `CV_UNREADABLE`, `GET /me/cv` with 404,
  the optional Play Integrity header (required from phase 3).

No app with these routes has shipped, so nothing has to stay compatible.

## Backend

### Extractor: a container that only reads files

```
API ──unix socket──► extractor (no network, no secrets, read-only)
                        └─ one child process per file: pdftotext, or unzip
```

- **Where:** `backend/extractor/`: a Node server with no npm dependencies and its
  own Dockerfile (Debian slim with `poppler-utils` and `unzip`, security updates
  applied at build as the backend image does).
- **Container limits** (Compose): `network_mode: none`, `read_only`, a small tmpfs,
  `cap_drop: ALL`, `no-new-privileges`, not root, memory 256 MB, `pids_limit`, one
  CPU, open-file and process limits, the default seccomp profile, no environment
  secrets, no Docker socket. Its only volume holds the socket, shared with `api`.
- **Why a socket:** with no network the container cannot be reached, or reach
  anything, by IP. A host that cannot share a volume would use a private network
  with no route out; that is weaker and needs the owner.
- **Per file:** the server writes the bytes to tmpfs under a random name, starts a
  child (`pdftotext -enc UTF-8`, or `unzip -p <file> word/document.xml`), reads at
  most 2 MB of output, kills the child after 10 s, deletes the file. The server
  itself never parses the file, so a parser exploit dies with its child and does
  not sit in a process that sees the next user's CV.
- **DOCX text:** the `<w:t>` runs of `word/document.xml`, one line per `<w:p>`,
  with the five XML entities decoded. No XML parser, so no entity expansion. A zip
  bomb hits the output cap or the timeout.
- **Load:** two files at a time. More get 503 at once; the API does not queue.

The API side is a port, `CvExtractor.extract(bytes, kind)`, so API tests use a
fake and the extractor's own tests run in its container.

### `POST /me/cv/import`

1. Multipart body, counted while it streams: over 5 MiB stops the read with 413.
   `Content-Length` is not trusted. This needs `@fastify/multipart` (a new
   dependency, to review) or a small parser of our own; builder's call.
2. Kind from the first bytes, not the name or the declared type: `%PDF-` or a zip
   that holds `word/document.xml`. Anything else gets 415.
3. Extract. A timeout, a crash or an over-long output is 422, the same as a scan:
   the user cannot do anything different.
4. Clean the text: valid UTF-8, no control characters but newline and tab, runs of
   blank lines collapsed. Under 200 characters that are not spaces gets 422. Over
   the 200,000 limit gets 413.
5. Answer `{ markdown }`. Nothing is written anywhere.

Limits: 10 imports per user per hour, on top of the global limits. Guests may
import, as the hosted design says, because it costs CPU only and no AI. Guests are
free to create, so the bound on total cost is the extractor's two files at a time,
not the per-user limit.

### Encryption

```
KEK (KeyManager) ──wraps──► data key, new on every write ──AES-256-GCM──► CV text
```

- **Port** `KeyManager`: `wrap(key, userId)` gives `{ kekId, wrapped }`;
  `unwrap(kekId, wrapped, userId)` gives the key back.
- **Development adapter:** keys from `CV_KEYS` (`kid:base64` pairs like
  `JWT_SIGNING_KEYS`: the first wraps, all unwrap, so the KEK rotates without
  re-encrypting any CV). The config refuses a development key in production.
- **Production adapter:** a cloud KMS, written when the host is chosen ("Before
  public release"). Until then production cannot store a CV, on purpose.
- **Table** (migration `0010_cv.sql`), `ON DELETE CASCADE` from `users`:
  `cvs (user_id PK, kek_id, wrapped_key, nonce, ciphertext, updated_at)`.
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
- `CV_KEYS` in the environment is for development only. OWASP's guidance is to
  keep keys out of environment variables and config, in a key service.

### `GET` and `PUT /me/cv`

`PUT` validates, encrypts and upserts, and returns `{ markdown, updatedAt }`. `GET` decrypts, or 404.
Both use only the authenticated user id, and have the "user A cannot read or
change user B's CV" test the Security baseline asks for.

### Guest merge and guest clean-up

- **Merge:** a new step in `GUEST_MERGE_STEPS`. If the member has no CV, decrypt
  the guest's and encrypt it again for the member, with a new key bound to the
  member's id; otherwise the guest's is dropped. The key calls happen before the
  transaction opens, so a slow KMS never holds database locks.
- **Clean-up:** `cvs` is one row per user and cascades with the `users` row. It
  does not join `PURGED_FIRST`.

### Logging

Routes log the outcome, sizes and timings, never text. The extractor's stderr can
quote the file, so only the exit reason (ok, timeout, crashed, too long) leaves it.

## Android

### Picking and uploading

- `ActivityResultContracts.OpenDocument` with the PDF and DOCX types: the system
  picker, no storage permission.
- Before sending, read the size (`OpenableColumns.SIZE`). Over 5 MB shows the
  message without using the network.
- The request body streams from `ContentResolver.openInputStream` with a fixed
  buffer; the file is never held in memory whole.
- The upload runs in the ViewModel's scope, so it survives rotation. If the app is
  killed, the user picks the file again: the next step needs them at the screen.
- The shared client has a call timeout sized for JSON; the import call gets its own,
  long enough for 5 MB on a slow network.
- Errors use the existing codes: 413 and 415 "PDF or DOCX, at most 5 MB", 422 "use
  a text PDF", 429 and 503 "try again shortly" with Retry, no network with Retry.
- Importing is safe to repeat: it stores nothing, so no idempotency key is needed.

### Review and saving

- A review screen shows the extracted text in an editable field, with Save. It also
  opens from Hồ sơ to read or edit the stored CV.
- Room table `cv` (one row for the signed-in user): `markdown`, `updatedAt`,
  `pendingSave`. Every edit is written here first (debounced), so a kill or a
  failed save loses nothing.
- Save sends `PUT /me/cv` and clears `pendingSave` on success. On failure the row
  stays pending, the screen offers Retry, and the app tries once more the next time
  it opens with a network.
- shortcut: no WorkManager retry for the save. Upgrade to the `TrackerSyncWorker`
  pattern if users report saves that never arrive.
- The table is cleared with the user's other data on sign-out and user switch
  (`clearAllTables`).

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

- **Extractor, in its container:** a text PDF and a DOCX (synthetic), a scan, a
  truncated file, a zip bomb, a PDF that makes `pdftotext` run past the timeout, an
  output over the cap, three files at once (the third gets 503). And that the
  container cannot open a socket to anything.
- **Import route:** 413 at the byte the limit is passed, kind by content with a
  lying name and type, each extractor outcome, the rate limit.
- **Encryption:** the stored bytes do not contain the text; a row moved to another
  user fails; a tampered byte fails; two saves of the same text differ; KEK
  rotation still reads old rows; the production config refuses a development key.
- **CV routes:** user A and user B; 404 before the first save.
- **Merge and clean-up:** member without a CV gets the guest's, readable as the
  member; member with a CV keeps theirs; a removed guest leaves no row in `cvs`
  (the existing "every table with a `user_id`" test covers it).
- **Android:** size check, error mapping, edit survives process death, pending save
  retried on next open, data cleared on sign-out. Roborazzi for the review screen.

## Delivery

Three PRs, each reviewed with `review-change`:

1. Contract change, `KeyManager`, `cvs`, `GET`/`PUT /me/cv`, merge.
2. Extractor container and `POST /me/cv/import`.
3. Android: picker, upload, review, Room copy.

Docs to update along the way: the hosted design (data table, CV handling,
WorkManager line), `docs/system-architecture.md`, `docs/deployment-guide.md`
(`CV_KEYS`, the extractor service), `AGENTS.md` (the new folder).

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

- `@fastify/multipart` or a small parser.
- `pdftotext` flags (layout, page limit) and the exact resource numbers.
- How CI runs the extractor's tests (in the built image).
- The review screen's layout, within the UX design.
