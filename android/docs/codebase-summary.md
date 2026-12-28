# Codebase summary

Paths below are relative to the app's package root (`namespace` in `app/build.gradle.kts`), so they survive a rename
done with `mobile-app-config`.

## Package map

| Package                     | Holds                                                                   | Never holds                            |
|-----------------------------|-------------------------------------------------------------------------|----------------------------------------|
| `core/common`               | `Either`, `DataSourceError`, `UiError`, `ApiErrorCode`, `unexpected`, `DispatcherProvider` | Android UI imports        |
| `core/mvi`                  | `MviViewModel`                                                          | feature logic                          |
| `domain/model`              | plain data classes and enums (`Health`, `HealthSnapshot`, `Job`, `FeedItem`)               | annotations from Room or serialization |
| `domain/repository`         | interfaces (ports): `HealthRepository`                                  | implementations                        |
| `domain/auth`               | `AuthenticationService`, `Session`, `SignInMethod`, `AuthError`, `UserDataStore` | Firebase or Android types              |
| `data/auth`                 | Session source and store, sign-in strategies, token refresh, bearer token; Firebase only in `firebase/` | anything outside auth and `core/common` |
| `core/network`              | `ApiJson`, the API error body, `ApiErrorMapper` | UI or feature types        |
| `data/remote`               | `JobFlowApi`, `healthOrThrow`, `normalizeBaseUrl` | UI types              |
| `data/remote/dto`           | `@Serializable` API DTOs and their `toDomain()` mappers             | domain rules                           |
| `data/local`                | Room 3: `JobFlowDatabase`, `StringListConverter`         | UI types and domain rules |
| `data/local/dao`            | `FeedDao`, `TrackerDao`, `CvDraftDao`                                                  | UI types and domain rules |
| `data/local/entity`         | tables `jobs` (public job rows), `feed_matches` (per user: a job's match in the feed), `feed_overview`, `tracker_entries` (per user: the mark and when it was set, plus a pending flag until sent) and `cv_drafts` (per user: CV text the server does not have yet; the row goes on save): `JobEntity`, `FeedMatchEntity`, `FeedOverviewEntity`, `TrackerEntryEntity`, `CvDraftEntity` and their `toEntity()`/`toDomain()` mappers | UI types and domain rules |
| `data/repository/impl`      | port implementations (`HealthRepositoryImpl`, `FeedRepositoryImpl`: cached feed, sync) | UI types                               |
| `data/sync`                 | `FeedSyncWorker`: one expedited WorkManager sync of the feed cache per server push (unique, `REPLACE`). `TrackerSyncWorker` (unique `tracker-sync`, `APPEND_OR_REPLACE`, network constraint, backoff): sends pending tracker marks, newest change kept, and pulls `GET /tracker`; `TrackerSyncSetup` and `WorkManagerTrackerSyncScheduler` enqueue it | UI types                               |
| `data/push`                 | `PushMessage` parser, `RegisterDeviceWorker` (`PUT /me/devices`), `PushNotifications` (channels, "N new jobs"), `PushSetup` (app start), alerts-offer DataStore; `data/push/firebase` is the FCM adapter | UI types                               |
| `di`                        | Hilt modules: `NetworkModule`, `DatabaseModule`, `RepositoryModule`, `AuthModule`, `AuthFirebaseModule`, `CoroutinesModule`, `TimeModule` | business logic             |
| `navigation`                | `NavGraph.kt` (the only file that knows every feature), `TopLevelTab`, bottom bar | feature logic            |
| `ui/<feature>`              | Screen, ViewModel, Route, Contract                                      | imports from `data/` or other features |
| `ui/theme`, `ui/components` (soft components, `JobFlowFloatingSheet`, `TrackerStatusLabels`), `ui/health`, `ui/auth` | shared UI: `AppTheme`, `Spacing`, soft components, `toUiError`, health cards, `AuthViewModel`, Google's sheet | feature-specific state  |

Root files: `MainApplication` (Hilt entry, WorkManager's Hilt worker factory, schedules the feed sync) and `MainActivity` (applies the light `AppTheme`, hosts `AppNavigation`).
There is no theme choice yet: the soft palette is light-only until a dark palette exists.

## Features

| Feature       | Pattern              | Structure level                                    | Notes                                              |
|---------------|----------------------|----------------------------------------------------|----------------------------------------------------|
| `ui/tracker`  | MVVM-lite            | 0: ViewModel over `TrackerRepository`              | Tracker tab: cards for open jobs and rows for closed ones (`TrackerOverview`), and a full list with status chips and sort sheet; a job opens the job detail, where the status sheet marks it |
| `ui/settings` | MVVM-lite            | 0: ViewModel talks to the repositories directly    | health checked only on tap (debugging aid), Check   |
| `ui/inputs`   | MVVM-lite            | 0: `CvViewModel` and `CvReviewViewModel` over `CvRepository` (`GET`/`PUT /me/cv`, `POST /me/cv/import`, Room `cv_drafts`) | CV card: pick a PDF with the system picker, read its text on the server. `CvReviewRoute`: check, edit and save the text; every edit is kept as the draft, which only Discard drops. Profile and portal editors are placeholders (Story 3.3) |
| `ui/welcome`  | stateless screen + state holder | shared `AuthViewModel`; `WelcomeState` keeps sheet, slide and animations | first screen when signed out; `navigation/` picks it from the session |
| `ui/getstarted` | MVI | `OnboardingViewModel` over `PreferencesRepository` (`GET`/`PUT /me/preferences`); the sentence is read by `domain/preferences` | `OnboardingGate` shows Get Started to a signed-in user whose preferences are empty, otherwise the tabs. `EditPreferencesViewModel` (MVI) reuses the composer, filled with the saved sentence (`aim`), from the Job tab's empty state and Settings; a save syncs the feed; the server pushes `feed_ready` when matched, and the Job tab follows the cache |

## Lifetimes

| Object                                                   | Scope                                 | Created by                                     |
|----------------------------------------------------------|---------------------------------------|------------------------------------------------|
| `SettingsViewModel`                                      | back stack entry; cleared when popped | `hiltViewModel()` in `NavGraph.kt`             |
| `HealthRepositoryImpl`                                   | app singleton                         | `@Singleton`                                   |
| `OkHttpClient`, `Retrofit`, `JobFlowApi`                 | app singleton                         | `NetworkModule`                                |
| `Clock`, `DispatcherProvider`                            | per injection / app singleton         | `TimeModule`, `CoroutinesModule`               |

## Generated and local files

`build/` and `.gradle/` are generated; hooks block hand edits. Room's schema folder (`app/schemas`) is
generated too and must be committed. `local.properties`, `.idea/`, `debug.keystore` and signing files stay out of git;
see `.gitignore` (the shared debug key is checked in only as `debug.keystore.base64`).
