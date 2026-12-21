---
paths:
  - "app/src/test/**"
  - "app/src/androidTest/**"
---

# Tests

- Test ViewModels and use cases on the JVM with fakes of domain interfaces; shared fakes and fixtures live in the
  test `testing` package (`FakeHealthRepository`, `healthFixture`, `contractFixture`); no mocking library.
- Use `Dispatchers.setMain` with a test dispatcher for code that touches `Dispatchers.Main`.
- Assert on `state.value`, not on internal calls. Navigation that starts in the UI is tested on `XContent`.
- One behaviour per test; name tests after the behaviour (`sending blank message does nothing`).
- Cover the failure path: a fake that returns `Either.Left(DataSourceError...)` and the UI state it produces.
- Wire contracts: parse the hosted contract's examples; never copy fixture JSON into Android.
- UI tests must not import `data/`; build domain objects through `testing` helpers.
- Add Compose tests against `XContent` (Robolectric, `createComposeRule`) when a screen has non-trivial rendering or
  navigation logic.
- Screenshots: add a case to `screenshots/ScreenshotTest.kt` for each new screen. After an intended UI change run
  `./gradlew recordRoborazziDevDebug`, look at the new images and commit them; `verifyRoborazziDevDebug` fails on a diff.
- Window sizes: `WindowSizesScreenshotTest` draws every tab with its tab bar at the sizes of the adaptive UI design
  (small phone, font 200%, phone, phone landscape, foldable, tablet); a new tab joins it. `WindowChangeStateTest`
  checks that a window change keeps scroll position and typed text; a screen with either joins it.
- Instrumented tests use `HiltTestRunner`; mark Hilt tests `@HiltAndroidTest`.
