# 19. Classify data source errors by meaning, through a chain of mappers

Status: Accepted (2026-12-15)

Supersedes the first boundary of [ADR 16](0016-translate-errors-at-three-boundaries.md). Its second and third
boundaries (a feature's own error through a pure `when`, one exhaustive `toUiError()` per error type) stay, and so do
`Either` and no `Throwable` in errors.

## Context

`DataSourceError` was grouped by source: `Remote.*` for the API, `Local.*` for Room. Each SDK had its own extension
mapper, and each call site picked one. The source leaked into every `when` above it: adding `Local.StorageFull` forced
changes in auth's and health's translations, though neither touches Room. The next sources (DataStore, CV files,
Billing, push) would each add a group and break every translation again, for failures that mean the same thing to the
user: a full disk is a full disk whoever wrote.

The upgraded android-agentic-starter classifies by meaning with a chain of `ErrorMapper`s, but behind an open
interface, so translations need an `else` and the compiler no longer checks them. ADR 14 and 16 chose exhaustive
translations on purpose, so JobFlow takes the idea and keeps the sealed type (owner, 2026-12-15).

## Decision

- **`DataSourceError` is sealed and named by meaning:** `NetworkUnavailable`, `SessionExpired`, `ApiRejected(code)`,
  `ServerUnavailable`, `Incompatible`, `StorageFull`, `StorageUnavailable`, `Unexpected`. A new source adds a mapper,
  not a case. A new case is a new meaning, and every translation must decide what it shows.
- **Mappers chain.** `fun interface ErrorMapper<in From, out To>` in `core/common`. `CoreErrorMapper` ends every chain:
  it recognises failures by type, whatever the source (a full disk, no host, a SQLite or IO failure) and sends the rest
  to `unexpected()`. A source mapper handles what only it knows and delegates the rest: `ApiErrorMapper` in
  `core/network` reads HTTP statuses and the API's stable error code, treats any IO failure as the connection, and
  hands everything else to `CoreErrorMapper`. Local sources use `CoreErrorMapper` directly.
- **One call style:** `Either.catch(onError = ApiErrorMapper::map) { api.call() }.mapLeft(DataSourceError::toAuthError)`,
  and `catchToEither(onError = CoreErrorMapper::map)` for streams.
- **API error codes stay their own family** in `ApiRejected(code: ApiErrorCode)`, mirrored from the contract and
  checked by `ApiErrorCodeContractTest`.
- An SDK only one feature uses (Firebase Auth, Credential Manager) still maps straight to that feature's error in its
  adapter (ADR 16).

Rejected:
- The starter's open `DataSourceError` interface with feature families: translations lose exhaustiveness and fall
  back to a generic message when a family is forgotten.
- Keeping the HTTP status in `ServerUnavailable`: nothing decides anything with it; it is logged where it is mapped.
- A support code on `Unexpected`: worth it once crash reports can be matched against it (Crashlytics).

## Consequences

Adding DataStore, a file or Billing as a source changes no translation unless it brings a new meaning. Auth, health and
`toUiError()` lost their source groups. Retrofit's exception types are still known only in `ApiErrorMapper`, and
platform exception types only in `CoreErrorMapper`. The user sees the same messages as before.
