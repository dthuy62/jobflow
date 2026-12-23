# Development roadmap

Product stories and their status live in `../../_bmad-output/implementation-artifacts/sprint-status.yaml`. This file
tracks the Android engineering baseline only.

## Complete

- [x] Rebuilt on android-agentic-starter: Hilt, Navigation 3, Konsist, detekt, ktlint, docs checks
      ([ADR 8](decisions/0008-rebuild-jobflow-android-from-starter.md))
- [x] Retrofit + kotlinx.serialization network layer with contract tests
      ([ADR 9](decisions/0009-retrofit-kotlinx-serialization-network-layer.md))
- [x] `Either` error model with one mapper per SDK, feature translations, UI mappers and a mirrored `ApiErrorCode` (ADR 16)
      ([ADR 10](decisions/0010-use-either-and-two-boundary-error-mapping.md))
- [x] Health in Settings, checked only on a tap (a debugging aid; no cache, not on Home)
- [x] Root CI workflows for Android and the wrapper

## Next

- [ ] Story 2.5: CV and profile editing (a feature error type, e.g. validation)
- [x] Room 3 feed cache (`JobEntity`, `FeedItemEntity`, `FeedDao`) and a `toLocalError()` mapper
- [x] Stale-while-error state on the first screen that reads the cache (the Job tab)
- [x] Tracker: Room `tracker_entries`, `TrackerSyncWorker` (`tracker-sync`), Tracker tab with job cards and a full list with status chips and sort sheet, marking a job from its detail
- [x] Push: FCM token registration (`RegisterDeviceWorker`), feed sync on each push (`FeedSyncWorker`, expedited), "N new jobs" notification and a one-time permission card
- [ ] Stories 3.3 and 3.5: portal editing and scan readiness
- [ ] Install and smoke-test a minified release build (R8 is on, `proguard-rules.pro` is empty)
- [ ] Production endpoint, and the auth layer (issue #35)
- [ ] More Konsist rules: `domain/` must not import `ui/` or `data/`, `data/` must not import `ui/`

## Dependency note

detekt is on 1.23.8 while the project uses a much newer Kotlin; it works today. Check it again whenever Kotlin is
upgraded.
