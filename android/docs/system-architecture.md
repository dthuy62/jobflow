# System architecture

## Layers

```mermaid
flowchart LR
    UI["ui/feature<br/>Screen + ViewModel"] --> UC["domain/usecase<br/>only for real or shared logic"]
    UI --> PORTS
    UC --> PORTS["domain/repository<br/>interfaces (ports)"]
    DATA["data/<br/>Retrofit"] -. implements .-> PORTS
    DI["di/<br/>Hilt @Binds / @Provides"] -. wires .-> DATA
    DATA -- HTTPS --> API["Hosted API<br/>(contract in ../contracts)"]
```

- `ui/` depends on `domain/`. `domain/` depends on Kotlin only. `data/` depends on `domain/`.
- The domain defines ports (`HealthRepository`); `data/` implements them; `di/RepositoryModule`
  binds them. Replacing Retrofit or adding a cache touches `data/` plus one binding.
- Product data comes only from the hosted API; the backend owns authorization, user data and job sources
  (`../../docs/system-architecture.md`). Firebase Auth is the one other service: it says who the user is
  ([Authentication](#authentication)).
- It is one Gradle module on purpose ([ADR 1](decisions/0001-use-a-single-app-module.md)). The compiler cannot stop
  `ui/` from importing `data/`, so Konsist tests do (see [code standards](code-standards.md#automated-checks)).
- How many layers a feature really needs is a per-feature decision
  ([ADR 5](decisions/0005-scale-structure-with-feature-complexity.md)); the direction above is the only fixed part.

## Presentation patterns: which, when

Both share one idea: **unidirectional data flow with a single immutable state**.

|                 | MVVM-lite (default)                   | MVI                                                                                               |
|-----------------|---------------------------------------|---------------------------------------------------------------------------------------------------|
| State           | one `UiState` in a `StateFlow`        | one `State` in a `StateFlow`                                                                      |
| Input           | public functions on the ViewModel     | one `onIntent(Intent)` entry point                                                                |
| One-shot events | in state, cleared by a "shown" call   | in state, cleared by a "shown" intent; UI-started navigation never passes through the ViewModel   |
| Pick it when    | simple screens, settings, small forms | interdependent state, async work with ordering, you want inputs logged                            |
| Example         | `ui/settings`                         | `ui/home`                                                                                         |

Start with MVVM-lite. Move a screen to MVI when you would add a third boolean flag, a `SharedFlow` for events, or you
hit ordering bugs between async calls. Never mix both in one screen. Why this split and not MVC, MVP or many flows per
screen: [ADR 2](decisions/0002-default-to-mvvm-lite-and-use-mvi-when-needed.md).

```mermaid
flowchart LR
    V["View<br/>XScreen / XContent"] -- "onIntent(intent)" --> VM["MviViewModel"]
    VM -- "setState { copy(...) }" --> S["StateFlow&lt;State&gt;"]
    S --> V
```

Events are state too ([ADR 18](decisions/0018-model-ui-events-as-state.md)): a tap that only navigates calls the
screen's navigation callback directly, and something the ViewModel must show once is a state field the screen clears
with a "shown" intent.

## Checking API health

Home is the reference for async work, caching and a show-once dialog.

```mermaid
sequenceDiagram
    participant U as User
    participant S as HomeScreen
    participant V as HomeViewModel
    participant R as HealthRepositoryImpl
    participant A as JobFlowApi
    S->>V: created (init)
    V->>R: refresh(force = false)
    alt fresh READY answer cached (< 3 h)
        R-->>V: cached HealthSnapshot
    else stale, failed, not ready or forced
        R->>A: GET api/v1/health
        A-->>R: HealthDto or exception
        R->>R: Either.catch(ApiErrorMapper::map), toDomain(), checkedAt = clock
        R-->>V: HealthSnapshot (also published on latest)
    end
    V-->>S: state.health, showUnhealthyDialog (once)
    U->>S: tap Details in the dialog
    S->>V: onIntent(DismissDialog)
    S->>S: onOpenSettings()
```

`HealthRepositoryImpl` is an app singleton, so Home and Settings share one cache and one `latest` stream. Only a
OK answer is reused: failures and degraded answers are checked again, so tapping Check again (or reopening the app)
recovers at once.

## Network

- `data/remote/JobFlowApi.kt` declares the endpoints under `api/v1/`. Calls are `suspend` and throw on failure. Health
  returns a `Response`, because `healthOrThrow` treats its 503 with a health body as an answer.
- `di/NetworkModule.kt` builds one `OkHttpClient` with the bearer token interceptor and authenticator (health needs no
  token) and one `Retrofit` using `ApiJson` (`ignoreUnknownKeys = true`).
- The base URL comes from the flavor: `BuildConfig.API_BASE_URL`. Only `dev` allows cleartext, and only to
  `10.0.2.2` and `localhost` (`app/src/dev/res/xml/network_security_config.xml`).
- DTOs in `data/remote/dto` mirror the hosted contract. Wire enums map unknown values to `UNKNOWN` instead of
  failing. `ApiContractCompatibilityTest` parses every example in `../contracts/examples`.

## Authentication

Firebase only proves who signed in; the backend issues the session and decides what the user may do. The app only
displays whether the user is a guest, it never authorizes with it. The reasons are in
[ADR 15](decisions/0015-sign-in-through-the-backend-and-keep-only-its-session.md), which replaces the guest and session parts of
[ADR 13](decisions/0013-keep-auth-self-contained-with-one-session-source.md).

| Piece | Job | Never |
|---|---|---|
| `ui/auth/AuthViewModel.kt` | MVI. One per screen, holding only that screen's error and sign-in in progress | Knows Firebase or the API |
| `ui/auth/GoogleCredentials.kt` | Shows Google's sheet, which needs an Activity, and returns an ID token | Holds session logic |
| `domain/auth/AuthenticationService.kt` | `AuthenticationService`, `Session`, `SignInMethod`, `AuthError`, `UserDataStore` | Knows Firebase or Android |
| `data/auth/AuthenticationServiceImpl.kt` | The one source of the session and `isBusy`; runs commands one at a time on the app's scope; gets a session from the backend for each method, then keeps it in one write; clears the previous user's data before it publishes a session of someone else (ADR 20); the best-effort logout call. Also `IdentityProvider` and `InstallationIdSource`, the boundary with the identity vendor: Google's token in, the vendor's ID token out | Calls an SDK or mentions Firebase |
| `data/auth/SessionStore.kt` | The backend's token pair, user id and expiry, and whether this install had its guest, in the auth DataStore | |
| `data/auth/SessionTokens.kt` | Refreshes the access token before it ends and after a 401, one refresh at a time; a 401 from refresh ends the session. `BearerTokenInterceptor` adds the access token, and `TokenAuthenticator` retries a 401 once with a refreshed one | Signs out for a network failure or a 5xx |
| `data/auth/firebase/` | The only code that imports Firebase; it signs out of Firebase right after every sign-in | Holds product rules or a session |
| `data/auth/AuthApi.kt` | `POST /auth/guest`, `/auth/sso`, `/auth/refresh`, `/auth/logout`, and what a failed call means for signing in | |

```mermaid
sequenceDiagram
    participant VM as AuthViewModel
    participant S as AuthenticationService
    participant I as IdentityProvider
    participant A as AuthApi
    VM->>S: signIn(Google)
    S->>I: signInWithGoogle
    alt provider fails
        I-->>S: error
        S-->>VM: error, nothing changed
    else provider succeeds
        I-->>S: the vendor's ID token, signed out of the vendor again
        S->>A: POST /auth/sso, with a guest's refresh token if the user is a guest
        alt API succeeds
            A-->>S: tokens and account
            S->>S: keep the pair in one write, clear another user's data, publish session
            S-->>VM: done
        else API fails
            S-->>VM: error, nothing written, a guest is still the guest
        end
    end
```

- `Session` is `Unknown` (not read from the device yet), `SignedOut`, `Guest` or `Member`. It is known offline, so
  navigation reads it.
- A guest starts once per install (`SessionStore.isGuestUsed`), through `POST /auth/guest`. After the install's guest only Google is left.
  Uninstalling resets it. This is a product rule, not abuse protection: the API's limits and Play Integrity stop scripts.
- A guest has no sign-out, because it would lose their data. Before a guest signs in with Google, the screen says their data
  moves to the account they pick.
- **A sign-in is all or nothing.** A new session replaces the old one in one write, only after the backend answered. If
  anything fails, nothing is written. `/auth/sso` is safe to repeat, also after a merge whose answer was lost.
- The access token is refreshed before a request when less than 60 seconds are left, counted from when it arrived, and once
  after a 401. Only a 401 from `/auth/refresh` ends a session. A network failure or a 5xx keeps it.
- The user pressing sign out calls `/auth/logout` as best effort, then forgets the session on the device. It works offline.

| Change | User id | Session | Observers run |
|---|---|---|---|
| A guest starts | New | `Guest` | Yes |
| A guest signs in with Google | The member's | `Member`, and the backend merges | Yes |
| Sign-out, or the backend ends the session | None | `SignedOut` | Yes |

## Errors

Expected failures are values (`Either`, Left is the error). They change shape at three boundaries, and each layer keeps
only what it decides something with ([ADR 16](decisions/0016-translate-errors-at-three-boundaries.md),
[ADR 19](decisions/0019-classify-data-source-errors-by-meaning.md)):

```mermaid
flowchart LR
    X["Exception from a source"] --> M["mapper chain<br/>ApiErrorMapper → CoreErrorMapper"]
    M --> D["DataSourceError, by meaning<br/>NetworkUnavailable, SessionExpired, ApiRejected, …"]
    D --> F["feature translation, if it has its own failures<br/>DataSourceError.toAuthError()"]
    O["SDK only one feature uses<br/>Firebase, Credential Manager"] --> F2["Throwable.toAuthError()"]
    F --> E["AuthError"]
    F2 --> E
    D --> U["toUiError()<br/>string resource + action"]
    E --> U
```

- Errors are named by **meaning**, not source. A source mapper handles only what it knows (`ApiErrorMapper`: HTTP
  statuses and the API's error codes) and hands the rest to `CoreErrorMapper`, which recognises a full disk, no host or
  a storage failure whoever threw it. Unknown exceptions go to `unexpected()`: rethrown in debug, logged, reported and
  mapped to `DataSourceError.Unexpected` in release.
- A new source adds a mapper, not a case. An SDK only one feature uses maps straight to that feature's error.
- A feature translation is a pure exhaustive `when`; it never sees an exception. A feature without failures of its own
  passes `DataSourceError` through.
- Every `toUiError()` is exhaustive with no `else`: errors that show the same thing share a branch, and "show nothing"
  is a branch.
- No error holds a `Throwable`, so states compare equal and exception text never reaches the UI.
- A failure whose message cannot say where it failed carries an `ErrorCode`, a five-digit number the UI shows after the
  message ("… (20002)") so users can quote it. The first digit is the area: 1 connection, 2 Google and Firebase, 4 API
  refused, 5 API failed, 6 storage, 9 app bug ([ADR 22](decisions/0022-number-errors-the-message-cannot-explain.md)).
- An API error code (`ApiErrorCode`, mirrored from `contracts/error-codes.json` and checked by `ApiErrorCodeContractTest`) that
  is a normal branch of a flow becomes part of the success type.
- `CancellationException` is always rethrown. Konsist fails the build if `ui/` or `domain/` catches exceptions.

## Dependency injection and lifetimes

Hilt wires everything. Interfaces live in `domain/`, implementations in `data/`, bindings in `di/RepositoryModule`;
`NetworkModule`, `TimeModule` and `CoroutinesModule` provide Retrofit, `Clock` and `DispatcherProvider`. Lifetimes are
listed in the [codebase summary](codebase-summary.md#lifetimes).

## Navigation

Navigation 3 with four top-level tabs (`navigation/TopLevelTab.kt`): Jobs, Home, Inputs and Settings. Selecting a tab
replaces the back stack with `topLevelStack(tab)`, which always keeps `FeedRoute` at the bottom, so back from any tab
returns to Jobs and `FeedViewModel` is never cleared while the app runs. Each feature exposes `XRoute : NavKey` and
`XScreen`; `navigation/NavGraph.kt` is the only place that knows every feature and passes navigation to screens as
callbacks. Two entry decorators (saved-state holder, then ViewModel store) scope `hiltViewModel()` to the back stack
entry. The bottom bar draws a blurred copy of the page behind it (kyant backdrop), so pages receive the scaffold's
`contentPadding` and scroll under it. It hides under full-screen tasks such as the preferences editor
([ADR 21](decisions/0021-hide-the-tab-bar-under-full-screen-tasks.md)).

## Working with AI agents

Agents start from `AGENTS.md` and load skills (`.claude/skills/`) and path-scoped rules (`.claude/rules/`) on demand.
Decisions and their reasons live in `decisions/`, one file per decision.
