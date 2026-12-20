# Code standards

## Conventions

- **Screens:** `XScreen` (stateful) + `XContent` (stateless, previewable, testable without Hilt).
- **State:** immutable data class; sealed interface when states are exclusive; `ImmutableList` for lists. Never
  parallel booleans such as `isLoading` + `hasError`.
- **Errors:** repositories return `Either<DataSourceError, T>`, or a feature's own error. `DataSourceError` is named by
  meaning, not source. Exceptions go through a mapper chain used with `Either.catch(onError = ...)`: `ApiErrorMapper`
  for the API, `CoreErrorMapper` for local sources and as the end of every chain, which sends unknown types to
  `unexpected()`. A feature with failures of its own translates with a pure
  `when` (`DataSourceError.toAuthError()`). The UI maps each error type once with an exhaustive `toUiError()`. No
  `Throwable` in errors or UI state ([ADR 16](decisions/0016-translate-errors-at-three-boundaries.md),
  [ADR 19](decisions/0019-classify-data-source-errors-by-meaning.md)). A stream from
  Room or DataStore goes through `catchToEither(onError = ...)`, so a failure reaches the UI as one `Left` instead of a
  crash. Release builds send what `unexpected()` logs to `ErrorReporter` (`di/ErrorReportingModule.kt`). Show an error with `UiError.text()`, never
  `stringResource(error.message)`: it adds the error's number when it has one
  ([ADR 22](decisions/0022-number-errors-the-message-cannot-explain.md)).
- **UI events:** state only, no effect channel. A tap that only navigates calls the navigation callback in the UI;
  something the ViewModel must show once is a state field cleared by a "shown" intent
  ([ADR 18](decisions/0018-model-ui-events-as-state.md)).
- **Layout:** a screen's content goes through `Modifier.adaptiveContentWidth()` (`JobFlowScaffold` does it), so it stays
  at most 720 dp wide and centred on tablets and foldables.
- **Coroutines:** inject `DispatcherProvider`, never reference `Dispatchers.IO` directly; never swallow
  `CancellationException`.
- **Use cases:** only for real logic or reuse. No pass-through wrappers; JobFlow has none yet.
- **DI:** Hilt; interfaces in `domain/`, implementations in `data/`, all `@Binds` in `di/RepositoryModule`, network
  objects in `di/NetworkModule`.
- **Navigation:** Navigation 3; each feature exposes `XRoute : NavKey` and `XScreen`; `NavGraph.kt` owns the graph.
- **Strings and spacing:** text from `res/values/strings.xml`, spacing from `ui/theme/Spacing`, colors from the JobFlow
  tokens in `ui/theme/Color.kt` and type from `MaterialTheme`. API-sent text is
  shown as it arrives.
- **Dependencies:** versions only in `gradle/libs.versions.toml`.
- **File size:** split a ViewModel or screen that passes ~400 lines. Large ViewModels are the usual way a clean
  structure rots.
- **Files:** closely related small types share one file named after the main type; a class with one caller and no
  second implementation is private functions of that caller ([ADR 17](decisions/0017-group-closely-related-small-types-in-one-file.md)).

## How much structure per feature

The dependency direction is fixed. The number of layers is the developer's call
([ADR 5](decisions/0005-scale-structure-with-feature-complexity.md)). Start at the lowest level that fits and move up
when a concrete pain appears:

| Level | Shape                                                                                                    | Example       |
|-------|----------------------------------------------------------------------------------------------------------|---------------|
| 0     | screen, ViewModel, repository interface; one model shared by `ui/` and `domain/`; no use case, no mapper | `ui/settings` |
| 1     | add a use case for real or shared logic; split entity/DTO from the domain model when shapes differ       | `ui/feed`     |
| 2     | value objects and invariants in `domain/` when business rules need guarding                              | none yet      |
| 3     | Gradle modules, only when build time, ownership or compiler-enforced boundaries justify it               | none yet      |

Logic or a repository used by several features goes in `domain/`, never inside one feature.

## Testing

- ViewModels and use cases: plain JVM tests with fakes of domain interfaces and `Dispatchers.setMain`; no mocking
  library. Shared fakes and fixtures live in the test `testing` package (`FakeHealthRepository`, `healthFixture`).
- Assert on `state.value` and collected effects, not on internal calls. One behaviour per test, named after the
  behaviour. Cover the failure path with a fake that returns `Either.Left(DataSourceError...)`.
- Wire contracts: parse the hosted contract's examples with the production `ApiJson`; never copy fixture JSON.
- Add Compose tests against `XContent` only when a screen has non-trivial rendering.

## Automated checks

- **Konsist** (`app/src/test/.../architecture/ArchitectureTest.kt`) fails the unit tests when `ui/` imports `data/`,
  `domain/` imports Android, Room or DataStore, one `ui/<feature>` imports another, or code outside `core/common`,
  `data/remote` and `data/local` catches exceptions. Features are discovered from the package layout, so new screens
  are covered without editing the test.
- **Contract tests** (`app/src/test/.../data/remote/`) fail when the contract's examples or error codes change and the
  DTOs or `ApiErrorCode` do not follow.
- **detekt** (`config/detekt/detekt.yml`, defaults plus a few relaxations) flags code smells. **ktlint** checks
  formatting with `.editorconfig` (`./gradlew ktlintFormat` fixes it).
- **`DocsTest`** (`app/src/test/.../docs/DocsTest.kt`, part of the unit tests) fails when docs link to or name files
  that no longer exist, when the package map misses a top-level package, or when a doc repeats a verify command that
  differs from `AGENTS.md`.
- **Where they run:** agent hooks while an agent edits, the workspace pre-commit hook (`../.githooks/pre-commit`, enable
  with `git config core.hooksPath .githooks` at the workspace root) running ktlint and detekt, and CI
  (`../.github/workflows/android.yml`) running the full verify command from `AGENTS.md`. CI is the authoritative gate; the others give earlier feedback and can be
  skipped.
- A check that blocks a legitimate case is a conversation, not a wall: change the rule in a reviewed commit and record
  why in an ADR.

## Definition of done

The verify command in `AGENTS.md` passes, new ViewModel or use case logic has a unit test with fakes, and anything that
changed structure, commands or conventions is reflected in `docs/` or a new ADR.
